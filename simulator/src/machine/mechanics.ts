import { BacklashMode, PROTO, PlotterAxis, StatusFlags, ZeroMask } from '../protocol/constants.ts';
import { defaultConfig } from '../protocol/messageCodec.ts';
import type { ConfigPayload } from '../protocol/types.ts';

export const HALF_STEP_SEQUENCE = [0b0001, 0b0011, 0b0010, 0b0110, 0b0100, 0b1100, 0b1000, 0b1001] as const;

export interface CalibrationFaultConfig {
  stepsScaleX: number;
  stepsScaleY: number;
  fakeBacklashX: number;
  fakeBacklashY: number;
  fakeMaxTravelXMm: number | null;
  fakeMaxTravelYMm: number | null;
}

export function defaultCalibrationFaults(): CalibrationFaultConfig {
  return {
    stepsScaleX: 1.0,
    stepsScaleY: 1.0,
    fakeBacklashX: 0,
    fakeBacklashY: 0,
    fakeMaxTravelXMm: null,
    fakeMaxTravelYMm: null
  };
}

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
  calFaults: CalibrationFaultConfig = defaultCalibrationFaults();
  stepsX = 0;
  stepsY = 0;
  stepsZ: number;
  physicalXMm = 0;
  physicalYMm = 0;
  isZeroed = false;
  coilMask = 0;
  phaseIndex: [number, number, number] = [0, 0, 0];
  coilPhase: [number, number, number] = [0, 0, 0];
  backlashInjectionsX = 0;
  backlashInjectionsY = 0;
  private lastDirX = 0;
  private lastDirY = 0;
  private physDirX = 0;
  private physDirY = 0;
  private physSlopRemX = 0;
  private physSlopRemY = 0;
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

  resetDirectionHistory(resetX = true, resetY = true): void {
    if (resetX) {
      this.lastDirX = 0;
      this.physDirX = 0;
      this.physSlopRemX = 0;
    }
    if (resetY) {
      this.lastDirY = 0;
      this.physDirY = 0;
      this.physSlopRemY = 0;
    }
  }

  setZero(mask: number): void {
    const eff = mask === 0 ? ZeroMask.ALL : mask;
    if (eff & ZeroMask.X) { this.stepsX = 0; this.physicalXMm = 0; this.resetDirectionHistory(true, false); }
    if (eff & ZeroMask.Y) { this.stepsY = 0; this.physicalYMm = 0; this.resetDirectionHistory(false, true); }
    if (eff & ZeroMask.Z) this.stepsZ = 0;
    if ((eff & ZeroMask.XY) === ZeroMask.XY) this.isZeroed = true;
  }

  moveSteps(dx: number, dy: number, dz: number, nowMs: number, applyBacklash = true): Array<{ axis: 'X' | 'Y'; steps: number }> {
    const fired: Array<{ axis: 'X' | 'Y'; steps: number }> = [];
    if (dx !== 0) {
      const dir = dx > 0 ? 1 : -1;
      let totalMotorStepsX = Math.abs(dx);
      if (applyBacklash && this.lastDirX !== 0 && dir !== this.lastDirX && this.config.backlashMode === BacklashMode.FIRMWARE) {
        this.backlashInjectionsX++;
        totalMotorStepsX += this.config.backlashStepsX;
        fired.push({ axis: 'X', steps: this.config.backlashStepsX });
      }
      this.lastDirX = dir;
      this.stepsX += dx;
      this.phaseIndex[0] = (this.phaseIndex[0] + dir * Math.abs(dx) + 800000) & 7;
      this.coilPhase[0] = HALF_STEP_SEQUENCE[this.phaseIndex[0]];
      this.coilMask |= StatusFlags.COIL_X;

      if (this.physDirX !== 0 && dir !== this.physDirX && this.calFaults.fakeBacklashX > 0) {
        this.physSlopRemX = this.calFaults.fakeBacklashX;
      }
      this.physDirX = dir;
      const absorbedX = Math.min(this.physSlopRemX, totalMotorStepsX);
      this.physSlopRemX -= absorbedX;
      const effectivePhysX = Math.max(0, totalMotorStepsX - absorbedX);
      const stepDeltaX = (dir * Math.min(Math.abs(dx), effectivePhysX)) / (this.config.stepsPerMmXX100 / 100);
      const nextPhysX = this.physicalXMm + stepDeltaX * this.calFaults.stepsScaleX;
      this.physicalXMm = this.calFaults.fakeMaxTravelXMm !== null ? Math.min(this.calFaults.fakeMaxTravelXMm, Math.max(0, nextPhysX)) : nextPhysX;
    }
    if (dy !== 0) {
      const dir = dy > 0 ? 1 : -1;
      let totalMotorStepsY = Math.abs(dy);
      if (applyBacklash && this.lastDirY !== 0 && dir !== this.lastDirY && this.config.backlashMode === BacklashMode.FIRMWARE) {
        this.backlashInjectionsY++;
        totalMotorStepsY += this.config.backlashStepsY;
        fired.push({ axis: 'Y', steps: this.config.backlashStepsY });
      }
      this.lastDirY = dir;
      this.stepsY += dy;
      this.phaseIndex[1] = (this.phaseIndex[1] + dir * Math.abs(dy) + 800000) & 7;
      this.coilPhase[1] = HALF_STEP_SEQUENCE[this.phaseIndex[1]];
      this.coilMask |= StatusFlags.COIL_Y;

      if (this.physDirY !== 0 && dir !== this.physDirY && this.calFaults.fakeBacklashY > 0) {
        this.physSlopRemY = this.calFaults.fakeBacklashY;
      }
      this.physDirY = dir;
      const absorbedY = Math.min(this.physSlopRemY, totalMotorStepsY);
      this.physSlopRemY -= absorbedY;
      const effectivePhysY = Math.max(0, totalMotorStepsY - absorbedY);
      const stepDeltaY = (dir * Math.min(Math.abs(dy), effectivePhysY)) / (this.config.stepsPerMmYX100 / 100);
      const nextPhysY = this.physicalYMm + stepDeltaY * this.calFaults.stepsScaleY;
      this.physicalYMm = this.calFaults.fakeMaxTravelYMm !== null ? Math.min(this.calFaults.fakeMaxTravelYMm, Math.max(0, nextPhysY)) : nextPhysY;
    }
    if (dz !== 0) {
      const dirZ = dz > 0 ? 1 : -1;
      this.stepsZ += dz;
      this.phaseIndex[2] = (this.phaseIndex[2] + dirZ * Math.abs(dz) + 800000) & 7;
      this.coilPhase[2] = HALF_STEP_SEQUENCE[this.phaseIndex[2]];
      this.coilMask |= StatusFlags.COIL_Z;
    }
    if (dx !== 0 || dy !== 0 || dz !== 0) this.lastStepMs = nowMs;
    return fired;
  }

  deenergizeAll(): void {
    this.coilMask = 0;
    this.coilPhase = [0, 0, 0];
  }

  checkThermalWatchdog(nowMs: number): void {
    if (this.coilMask !== 0 && nowMs - this.lastStepMs >= this.config.coilIdleTimeoutMs) {
      this.deenergizeAll();
    }
  }

  resetAfterReboot(persisted: ConfigPayload): void {
    this.config = sanitizeConfig(persisted);
    this.stepsX = 0;
    this.stepsY = 0;
    this.physicalXMm = 0;
    this.physicalYMm = 0;
    this.stepsZ = fixedMmToSteps(this.config.zUpPos, this.config.stepsPerMmZX100);
    this.isZeroed = false;
    this.deenergizeAll();
    this.lastDirX = 0;
    this.lastDirY = 0;
    this.physDirX = 0;
    this.physDirY = 0;
    this.physSlopRemX = 0;
    this.physSlopRemY = 0;
    this.backlashInjectionsX = 0;
    this.backlashInjectionsY = 0;
    this.lastStepMs = 0;
  }
}