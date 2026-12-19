import { BacklashMode, PROTO, PlotterAxis, StatusFlags, ZeroMask } from '../protocol/constants.ts';
import { defaultConfig } from '../protocol/messageCodec.ts';
import type { ConfigPayload } from '../protocol/types.ts';

export function sanitizeConfig(raw: ConfigPayload): ConfigPayload {
  const def = defaultConfig();
  const rawMin = Math.max(-32767, raw.zMinPos);
  const rawMax = Math.min(32766, raw.zMaxPos);
  const [zMin, zMax] = rawMin > rawMax ? [def.zMinPos, def.zMaxPos] : [rawMin, rawMax];
  return {
    ...raw,
    backlashMode: raw.backlashMode === BacklashMode.DISABLED ? BacklashMode.DISABLED : BacklashMode.FIRMWARE,
    axisInvertMask: raw.axisInvertMask & 0x0f,
    reserved: 0,
    defaultDrawDelayUs: Math.max(PROTO.MIN_STEP_DELAY_US, raw.defaultDrawDelayUs),
    defaultRapidDelayUs: Math.max(PROTO.MIN_STEP_DELAY_US, raw.defaultRapidDelayUs),
    defaultZDelayUs: Math.max(PROTO.MIN_STEP_DELAY_US, raw.defaultZDelayUs),
    zUpPos: Math.min(zMax, Math.max(zMin, raw.zUpPos)),
    zDownPos: Math.min(zMax, Math.max(zMin, raw.zDownPos)),
    zMinPos: zMin,
    zMaxPos: zMax,
    maxTravelX: Math.min(32766, raw.maxTravelX),
    maxTravelY: Math.min(32766, raw.maxTravelY),
    stepsPerMmXX100: raw.stepsPerMmXX100 === 0 ? PROTO.DEFAULT_STEPS_PER_MM_X100 : raw.stepsPerMmXX100,
    stepsPerMmYX100: raw.stepsPerMmYX100 === 0 ? PROTO.DEFAULT_STEPS_PER_MM_X100 : raw.stepsPerMmYX100,
    stepsPerMmZX100: raw.stepsPerMmZX100 === 0 ? PROTO.DEFAULT_STEPS_PER_MM_X100 : raw.stepsPerMmZX100,
    coilIdleTimeoutMs: Math.min(2000, Math.max(100, raw.coilIdleTimeoutMs))
  };
}

export function fixedMmToSteps(fixedMm: number, stepsPerMmX100: number): number {
  const s = stepsPerMmX100 <= 0 ? PROTO.DEFAULT_STEPS_PER_MM_X100 : stepsPerMmX100;
  const num = fixedMm * s;
  return Math.trunc((num >= 0 ? num + 5000 : num - 5000) / 10000);
}

export function stepsToFixedMm(steps: number, stepsPerMmX100: number): number {
  const s = stepsPerMmX100 <= 0 ? PROTO.DEFAULT_STEPS_PER_MM_X100 : stepsPerMmX100;
  const num = steps * 10000;
  const half = Math.trunc(s / 2);
  const val = Math.trunc((num >= 0 ? num + half : num - half) / s);
  return Math.min(32766, Math.max(-32767, val));
}

export class VirtualMechanics {
  config: ConfigPayload;
  stepsX = 0;
  stepsY = 0;
  stepsZ: number;
  isZeroed = false;
  coilMask = 0;
  backlashInjectionsX = 0;
  backlashInjectionsY = 0;
  private lastDirX = 0;
  private lastDirY = 0;
  private lastStepMs = 0;

  constructor(initial: ConfigPayload = defaultConfig()) {
    this.config = sanitizeConfig(initial);
    this.stepsZ = fixedMmToSteps(this.config.zUpPos, this.config.stepsPerMmZX100);
  }

  get currentXFixed(): number { return stepsToFixedMm(this.stepsX, this.config.stepsPerMmXX100); }
  get currentYFixed(): number { return stepsToFixedMm(this.stepsY, this.config.stepsPerMmYX100); }
  get currentZFixed(): number { return stepsToFixedMm(this.stepsZ, this.config.stepsPerMmZX100); }
  get isPenDown(): boolean { return this.currentZFixed <= this.config.zDownPos; }

  applyConfig(cfg: ConfigPayload): void {
    this.config = sanitizeConfig(cfg);
  }

  axisMmToSteps(axis: number, fixedMm: number): number {
    if (axis === PlotterAxis.X) return fixedMmToSteps(fixedMm, this.config.stepsPerMmXX100);
    if (axis === PlotterAxis.Y) return fixedMmToSteps(fixedMm, this.config.stepsPerMmYX100);
    return fixedMmToSteps(fixedMm, this.config.stepsPerMmZX100);
  }

  clampTargetSteps(axis: number, desired: number): { clamped: number; exceeded: boolean } {
    const minS = axis === PlotterAxis.Z ? this.axisMmToSteps(axis, this.config.zMinPos) : 0;
    const maxS =
      axis === PlotterAxis.X
        ? this.axisMmToSteps(axis, this.config.maxTravelX)
        : axis === PlotterAxis.Y
          ? this.axisMmToSteps(axis, this.config.maxTravelY)
          : this.axisMmToSteps(axis, this.config.zMaxPos);
    const clamped = Math.min(maxS, Math.max(minS, desired));
    return { clamped, exceeded: clamped !== desired };
  }

  setZero(mask: number): void {
    const eff = mask === 0 ? ZeroMask.ALL : mask;
    if (eff & ZeroMask.X) this.stepsX = 0;
    if (eff & ZeroMask.Y) this.stepsY = 0;
    if (eff & ZeroMask.Z) this.stepsZ = 0;
    if ((eff & ZeroMask.XY) === ZeroMask.XY) this.isZeroed = true;
  }

  moveSteps(dx: number, dy: number, dz: number, nowMs: number): Array<{ axis: 'X' | 'Y'; steps: number }> {
    const fired: Array<{ axis: 'X' | 'Y'; steps: number }> = [];
    if (dx !== 0) {
      const dir = dx > 0 ? 1 : -1;
      if (this.lastDirX !== 0 && dir !== this.lastDirX && this.config.backlashMode === BacklashMode.FIRMWARE) {
        this.backlashInjectionsX++;
        fired.push({ axis: 'X', steps: this.config.backlashStepsX });
      }
      this.lastDirX = dir;
      this.stepsX += dx;
      this.coilMask |= StatusFlags.COIL_X;
    }
    if (dy !== 0) {
      const dir = dy > 0 ? 1 : -1;
      if (this.lastDirY !== 0 && dir !== this.lastDirY && this.config.backlashMode === BacklashMode.FIRMWARE) {
        this.backlashInjectionsY++;
        fired.push({ axis: 'Y', steps: this.config.backlashStepsY });
      }
      this.lastDirY = dir;
      this.stepsY += dy;
      this.coilMask |= StatusFlags.COIL_Y;
    }
    if (dz !== 0) {
      this.stepsZ += dz;
      this.coilMask |= StatusFlags.COIL_Z;
    }
    if (dx !== 0 || dy !== 0 || dz !== 0) this.lastStepMs = nowMs;
    return fired;
  }

  deenergizeAll(): void { this.coilMask = 0; }

  checkThermalWatchdog(nowMs: number): void {
    if (this.coilMask !== 0 && nowMs - this.lastStepMs >= this.config.coilIdleTimeoutMs) {
      this.coilMask = 0;
    }
  }

  resetAfterReboot(persisted: ConfigPayload): void {
    this.config = sanitizeConfig(persisted);
    this.stepsX = 0;
    this.stepsY = 0;
    this.stepsZ = fixedMmToSteps(this.config.zUpPos, this.config.stepsPerMmZX100);
    this.isZeroed = false;
    this.coilMask = 0;
    this.lastDirX = 0;
    this.lastDirY = 0;
    this.backlashInjectionsX = 0;
    this.backlashInjectionsY = 0;
    this.lastStepMs = 0;
  }
}