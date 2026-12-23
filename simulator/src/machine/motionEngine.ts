import {
  CalProbeMode,
  DebugFlags,
  ErrorCode,
  JogFlags,
  MotionCmd,
  MotionFlags,
  PROTO,
  PlotterAxis,
  StatusFlags,
  SystemAction,
  SystemState
} from '../protocol/constants.ts';
import { decodeDownstreamFrame } from '../protocol/messageCodec.ts';
import type { DebugTelemPayload, JogPayload, MotionPayload, PltFile, TelemetryPayload } from '../protocol/types.ts';
import { VirtualMechanics } from './mechanics.ts';
import type { BacklashMarker, StrokeRecord } from './types.ts';

type Phase =
  | { kind: 'move'; tx: number; ty: number; tz: number; delayUs: number; seqId: number; ink: boolean; remUs: number; applyBacklash?: boolean }
  | { kind: 'dwell'; remUs: number };

interface ActiveExec {
  phases: Phase[];
  src?: MotionPayload;
  deenergize: boolean;
  onComplete: (ms: number) => void;
}

type ImmediateTask =
  | { kind: 'pen_up' }
  | { kind: 'pen_down' }
  | { kind: 'home'; includeZ: boolean }
  | { kind: 'goto'; tx: number; ty: number }
  | { kind: 'jingle'; id: number };

const MAX_STROKES = 20_000;
const MAX_BACKLASH_MARKERS = 1_000;
const UNSET = -2147483648;
const CAL_PROBE_STEP_DELTA = 32;
const CAL_BACKLASH_STEP_DELTA = 64;
const CAL_PROBE_DELAY_US = 2200;
const CAL_MAX_ABS_STEPS = 13000;

export class VirtualMotionEngine {
  state: number = SystemState.IDLE;
  activeError: number = ErrorCode.NONE;
  lastAckSeq = 0;
  activeDelayUs = 0;
  isOfflineJobActive = false;
  isDryRunActive = false;
  offlineTotal = 0;
  offlineQueued = 0;
  queueHighWater = 0;
  buttonMask = 0;
  calActive = false;
  calMode: number = CalProbeMode.POS_X;
  calStepPending = false;
  calStepReady = false;
  calStepSeq = 0;
  private calBacklashForward = true;
  strokes: StrokeRecord[] = [];
  backlashMarkers: BacklashMarker[] = [];
  chiptunes: Array<{ id: number; ts: number }> = [];
  private strokeRevision = 0;
  private ring: MotionPayload[] = [];
  private offlineQueue: MotionPayload[] = [];
  private activeExec: ActiveExec | null = null;
  private interrupted: MotionPayload | null = null;
  private savedPauseZ: number | null = null;
  private pendingJog: JogPayload | null = null;
  private pendingImm: ImmediateTask | null = null;

  constructor(public mechanics: VirtualMechanics = new VirtualMechanics()) {}

  get freeSlots(): number { return PROTO.RING_CAP - this.ring.length; }
  get currentStrokeRevision(): number { return this.strokeRevision; }

  clearPaper(): void {
    this.strokes = [];
    this.backlashMarkers = [];
    this.strokeRevision++;
  }

  recordChiptune(id: number, ts: number): void {
    this.chiptunes.push({ id, ts });
    if (this.chiptunes.length > 20) this.chiptunes.shift();
  }

  statusFlags(authOk: boolean): number {
    let f = this.mechanics.coilMask;
    if (this.mechanics.isPenDown) f |= StatusFlags.PEN_DOWN;
    if (this.mechanics.isZeroed) f |= StatusFlags.ZEROED;
    if (authOk) f |= StatusFlags.AUTH_OK;
    if (this.isOfflineJobActive) f |= StatusFlags.OFFLINE_JOB;
    if (this.isDryRunActive) f |= StatusFlags.DRY_RUN;
    return f;
  }

  telemetry(authOk: boolean): TelemetryPayload {
    return {
      lastAckSeq: this.lastAckSeq,
      currentX: this.mechanics.currentXFixed,
      currentY: this.mechanics.currentYFixed,
      currentZ: this.mechanics.currentZFixed,
      freeSlots: this.freeSlots,
      state: this.state,
      errorCode: this.activeError,
      statusFlags: this.statusFlags(authOk),
      activeDelayUs: this.activeDelayUs
    };
  }

  debugTelemetry(freeHeap: number, paired: boolean, rssiDbm: number): DebugTelemPayload {
    const [px, py, pz] = this.mechanics.coilPhase;
    let dflags = 0;
    if (paired) dflags |= DebugFlags.PAIRED;
    if (this.calActive) dflags |= DebugFlags.CAL_ACTIVE;
    if (this.calStepReady) dflags |= DebugFlags.CAL_STEP_READY;
    const energizedAxes = (this.mechanics.coilMask & 1 ? 1 : 0) + (this.mechanics.coilMask & 2 ? 1 : 0) + (this.mechanics.coilMask & 4 ? 1 : 0);
    return {
      freeHeap,
      maxStepJitterUs: this.activeExec ? 14 : 2,
      chipTempX10C: 365 + energizedAxes * 18,
      coilPhaseXy: (px & 0x0f) | ((py & 0x0f) << 4),
      coilPhaseZ: pz & 0x0f,
      queueHighWater: this.queueHighWater,
      rssiDbm,
      buttonMask: this.buttonMask,
      debugFlags: dflags,
      calStepSeq: this.calStepSeq
    };
  }

  enqueueMotion(m: MotionPayload): number {
    if (m.cmd < MotionCmd.LINEAR_MOVE || m.cmd > MotionCmd.DWELL) return ErrorCode.INVALID_FRAME;
    if (this.state !== SystemState.STREAMING || this.isOfflineJobActive) return ErrorCode.INVALID_STATE;
    if (this.ring.length >= PROTO.RING_CAP) {
      this.activeError = ErrorCode.BUFFER_OVERRUN;
      return ErrorCode.BUFFER_OVERRUN;
    }
    this.ring.push(m);
    if (this.ring.length > this.queueHighWater) this.queueHighWater = this.ring.length;
    return ErrorCode.NONE;
  }

  enqueueJog(j: JogPayload): number {
    if (this.state !== SystemState.IDLE) return ErrorCode.INVALID_STATE;
    if (j.stepDelta === 0) return ErrorCode.NONE;
    if (this.pendingJog || this.activeExec) return ErrorCode.INVALID_STATE;
    this.pendingJog = j;
    return ErrorCode.NONE;
  }

  manualJogXY(dxMm: number, dyMm: number, nowMs: number): boolean {
    if (this.state !== SystemState.IDLE || this.activeExec) return false;
    const fx = Math.round(Math.min(327.66, Math.max(-327.67, dxMm)) * 100);
    const fy = Math.round(Math.min(327.66, Math.max(-327.67, dyMm)) * 100);
    const rawX = this.mechanics.stepsX + this.mechanics.axisMmToSteps(PlotterAxis.X, fx);
    const rawY = this.mechanics.stepsY + this.mechanics.axisMmToSteps(PlotterAxis.Y, fy);
    const tx = this.clamp(PlotterAxis.X, rawX, false);
    const ty = this.clamp(PlotterAxis.Y, rawY, false);
    const sx = tx - this.mechanics.stepsX;
    const sy = ty - this.mechanics.stepsY;
    if (sx === 0 && sy === 0) return false;
    const px = this.mechanics.physicalXMm;
    const py = this.mechanics.physicalYMm;
    const fired = this.mechanics.moveSteps(sx, sy, 0, nowMs);
    for (const ev of fired) {
      this.backlashMarkers.push({ xMm: px, yMm: py, axis: ev.axis, steps: ev.steps });
      if (this.backlashMarkers.length > MAX_BACKLASH_MARKERS) this.backlashMarkers.shift();
    }
    const nx = this.mechanics.physicalXMm;
    const ny = this.mechanics.physicalYMm;
    if (Math.abs(nx - px) > 1e-4 || Math.abs(ny - py) > 1e-4) {
      this.strokes.push({
        x1Mm: px,
        y1Mm: py,
        x2Mm: nx,
        y2Mm: ny,
        zMm: this.mechanics.currentZFixed / 100,
        penDown: this.mechanics.isPenDown && !this.isDryRunActive,
        seqId: this.lastAckSeq
      });
      if (this.strokes.length > MAX_STROKES) this.strokes.shift();
      this.strokeRevision++;
    }
    return true;
  }

  requestGotoMm(xMm: number, yMm: number): boolean {
    if (this.state !== SystemState.IDLE || this.pendingImm || this.activeExec) return false;
    const fx = Math.round(Math.min(327.66, Math.max(-327.67, xMm)) * 100);
    const fy = Math.round(Math.min(327.66, Math.max(-327.67, yMm)) * 100);
    const tx = this.clamp(PlotterAxis.X, this.mechanics.axisMmToSteps(PlotterAxis.X, fx), false);
    const ty = this.clamp(PlotterAxis.Y, this.mechanics.axisMmToSteps(PlotterAxis.Y, fy), false);
    this.pendingImm = { kind: 'goto', tx, ty };
    return true;
  }

  handleSystem(action: number, param: number, nowMs: number): number {
    switch (action) {
      case SystemAction.SET_ZERO:
        if (this.state !== SystemState.IDLE) return ErrorCode.INVALID_STATE;
        this.mechanics.setZero(param);
        return ErrorCode.NONE;
      case SystemAction.HOME:
        if (this.state !== SystemState.IDLE || this.pendingImm || this.activeExec) return ErrorCode.INVALID_STATE;
        this.pendingImm = { kind: 'home', includeZ: param === 1 };
        return ErrorCode.NONE;
      case SystemAction.PAUSE:
        if (this.state !== SystemState.STREAMING) return ErrorCode.INVALID_STATE;
        this.pauseNow(nowMs);
        return ErrorCode.NONE;
      case SystemAction.RESUME:
        if (this.state !== SystemState.HOLD_PAUSED) return ErrorCode.INVALID_STATE;
        this.resumeNow();
        return ErrorCode.NONE;
      case SystemAction.EMERGENCY_STOP:
        this.estopNow();
        return ErrorCode.NONE;
      case SystemAction.CLEAR_ERROR:
        this.activeError = ErrorCode.NONE;
        if (this.state === SystemState.ERROR || this.state === SystemState.ESTOP_LATCH) this.state = SystemState.IDLE;
        return ErrorCode.NONE;
      case SystemAction.FLUSH_QUEUE:
        if (this.state !== SystemState.IDLE && this.state !== SystemState.HOLD_PAUSED) return ErrorCode.INVALID_STATE;
        this.ring = [];
        this.interrupted = null;
        return ErrorCode.NONE;
      case SystemAction.DEENERGIZE:
        if (this.state !== SystemState.IDLE && this.state !== SystemState.HOLD_PAUSED) return ErrorCode.INVALID_STATE;
        this.mechanics.deenergizeAll();
        return ErrorCode.NONE;
      case SystemAction.PLAY_JINGLE:
        if (this.state !== SystemState.IDLE || this.pendingImm || this.activeExec) return ErrorCode.INVALID_STATE;
        this.pendingImm = { kind: 'jingle', id: param };
        return ErrorCode.NONE;
      case SystemAction.REQUEST_TELEMETRY:
        return ErrorCode.NONE;
      case SystemAction.BEGIN_JOB:
        if (this.state !== SystemState.IDLE || this.activeExec) return ErrorCode.INVALID_STATE;
        this.ring = [];
        this.offlineQueue = [];
        this.interrupted = null;
        this.savedPauseZ = null;
        this.lastAckSeq = 0;
        this.activeError = ErrorCode.NONE;
        this.isOfflineJobActive = false;
        this.isDryRunActive = param === 1;
        this.state = SystemState.STREAMING;
        return ErrorCode.NONE;
      case SystemAction.PEN_UP:
        if (this.state !== SystemState.IDLE || this.pendingImm || this.activeExec) return ErrorCode.INVALID_STATE;
        this.pendingImm = { kind: 'pen_up' };
        return ErrorCode.NONE;
      case SystemAction.PEN_DOWN:
        if (this.state !== SystemState.IDLE || this.pendingImm || this.activeExec) return ErrorCode.INVALID_STATE;
        this.pendingImm = { kind: 'pen_down' };
        return ErrorCode.NONE;
      case SystemAction.CAL_BEGIN:
        if (this.state !== SystemState.IDLE || this.pendingImm || this.activeExec) return ErrorCode.INVALID_STATE;
        if (param > CalProbeMode.MANUAL) return ErrorCode.INVALID_FRAME;
        this.calMode = param;
        this.calStepSeq = 0;
        this.calStepPending = false;
        this.calStepReady = false;
        this.calBacklashForward = true;
        this.calActive = true;
        this.activeError = ErrorCode.NONE;
        this.state = SystemState.CALIBRATING;
        return ErrorCode.NONE;
      case SystemAction.CAL_ABORT:
        if (this.state !== SystemState.CALIBRATING) return ErrorCode.INVALID_STATE;
        this.abortCalNow();
        return ErrorCode.NONE;
      case SystemAction.CAL_STEP_DONE:
        if (this.state !== SystemState.CALIBRATING) return ErrorCode.INVALID_STATE;
        if (param === 0) {
          this.calStepReady = false;
          this.calStepPending = true;
          return ErrorCode.NONE;
        }
        if (param === 1) {
          this.calStepPending = false;
          return ErrorCode.NONE;
        }
        return ErrorCode.INVALID_FRAME;
      default:
        return ErrorCode.UNSUPPORTED_MSG;
    }
  }

  startOfflineJob(file: PltFile): boolean {
    if (this.state !== SystemState.IDLE || this.activeExec) return false;
    const motions: MotionPayload[] = [];
    for (const f of file.frames) {
      const dec = decodeDownstreamFrame(f);
      if (!dec.ok) return false;
      if (dec.msg.kind === 'motion') motions.push(dec.msg.payload);
    }
    this.ring = [];
    this.offlineQueue = motions;
    this.offlineTotal = motions.length;
    this.offlineQueued = 0;
    this.interrupted = null;
    this.savedPauseZ = null;
    this.lastAckSeq = 0;
    this.activeError = ErrorCode.NONE;
    this.isDryRunActive = false;
    this.isOfflineJobActive = true;
    this.state = SystemState.STREAMING;
    this.feedOffline();
    return true;
  }

  triggerCommTimeoutPause(nowMs: number): void {
    if (this.state === SystemState.STREAMING && !this.isOfflineJobActive) {
      this.activeError = ErrorCode.COMM_TIMEOUT;
      this.pauseNow(nowMs);
    } else if (this.state === SystemState.CALIBRATING) {
      this.activeError = ErrorCode.COMM_TIMEOUT;
      this.abortCalNow();
    }
  }

  abortCalNow(): void {
    const hadSteps = this.calStepSeq > 0;
    this.calActive = false;
    this.calStepPending = false;
    this.calStepReady = false;
    this.calBacklashForward = true;
    this.mechanics.resetDirectionHistory(true, true);
    if (hadSteps) this.mechanics.isZeroed = false;
    this.activeExec = null;
    this.activeDelayUs = 0;
    this.mechanics.deenergizeAll();
    if (this.state === SystemState.CALIBRATING) this.state = SystemState.IDLE;
  }

  latchSoftLimitError(): void { this.activeError = ErrorCode.SOFT_LIMIT_EXCEEDED; }

  resetAfterReboot(nowMs: number): void {
    this.ring = [];
    this.offlineQueue = [];
    this.offlineTotal = 0;
    this.offlineQueued = 0;
    this.queueHighWater = 0;
    this.activeExec = null;
    this.interrupted = null;
    this.savedPauseZ = null;
    this.pendingJog = null;
    this.pendingImm = null;
    this.calActive = false;
    this.calStepPending = false;
    this.calStepReady = false;
    this.calStepSeq = 0;
    this.lastAckSeq = 0;
    this.activeDelayUs = 0;
    this.activeError = ErrorCode.NONE;
    this.isOfflineJobActive = false;
    this.isDryRunActive = false;
    this.state = SystemState.IDLE;
    this.recordChiptune(0, nowMs);
  }

  tick(elapsedMs: number, nowMs: number): void {
    let budgetUs = elapsedMs * 1000;
    let simUs = Math.max(0, nowMs - elapsedMs) * 1000;
    while (true) {
      this.feedOffline();
      if (!this.activeExec) this.startNext(Math.floor(simUs / 1000));
      const exec = this.activeExec;
      if (!exec) {
        this.activeDelayUs = 0;
        break;
      }
      if (exec.phases.length === 0) {
        this.finishExec(exec, Math.floor(simUs / 1000));
        continue;
      }
      if (budgetUs <= 0) break;
      const head = exec.phases[0];
      const consumed = this.advancePhase(head, budgetUs, Math.floor(simUs / 1000));
      budgetUs -= consumed;
      simUs += consumed;
      if (head.remUs <= 0) {
        exec.phases.shift();
        if (exec.phases.length === 0) this.finishExec(exec, Math.floor(simUs / 1000));
      }
    }
    if (!this.activeExec) this.mechanics.checkThermalWatchdog(nowMs);
  }

  private pauseNow(nowMs: number): void {
    if (this.activeExec?.src) this.interrupted = this.activeExec.src;
    this.savedPauseZ = this.mechanics.stepsZ;
    const zUp = this.mechanics.axisMmToSteps(PlotterAxis.Z, this.mechanics.config.zUpPos);
    if (zUp !== this.mechanics.stepsZ) this.mechanics.moveSteps(0, 0, zUp - this.mechanics.stepsZ, nowMs);
    this.mechanics.deenergizeAll();
    this.activeExec = null;
    this.activeDelayUs = 0;
    this.state = SystemState.HOLD_PAUSED;
  }

  private resumeNow(): void {
    this.activeError = ErrorCode.NONE;
    this.state = SystemState.STREAMING;
    const rz = this.savedPauseZ;
    this.savedPauseZ = null;
    if (!this.isDryRunActive && rz !== null && rz !== this.mechanics.stepsZ) {
      const cfg = this.mechanics.config;
      const phases: Phase[] = [
        { kind: 'move', tx: this.mechanics.stepsX, ty: this.mechanics.stepsY, tz: rz, delayUs: cfg.defaultZDelayUs, seqId: 0, ink: false, remUs: -1 }
      ];
      if (cfg.penSettleMs > 0) phases.push({ kind: 'dwell', remUs: cfg.penSettleMs * 1000 });
      this.activeExec = { phases, deenergize: false, onComplete: () => {} };
    }
  }

  private estopNow(): void {
    this.mechanics.deenergizeAll();
    this.mechanics.resetDirectionHistory(true, true);
    this.ring = [];
    this.offlineQueue = [];
    this.activeExec = null;
    this.interrupted = null;
    this.savedPauseZ = null;
    this.pendingJog = null;
    this.pendingImm = null;
    this.calActive = false;
    this.calStepPending = false;
    this.calStepReady = false;
    this.isOfflineJobActive = false;
    this.isDryRunActive = false;
    this.activeDelayUs = 0;
    this.state = SystemState.ESTOP_LATCH;
  }

  private feedOffline(): void {
    if (!this.isOfflineJobActive || this.state !== SystemState.STREAMING) return;
    while (this.freeSlots > 4 && this.offlineQueue.length > 0) {
      this.ring.push(this.offlineQueue.shift()!);
      this.offlineQueued++;
      if (this.ring.length > this.queueHighWater) this.queueHighWater = this.ring.length;
    }
    if (this.offlineQueue.length === 0 && this.ring.length === 0 && !this.activeExec) {
      this.isOfflineJobActive = false;
      this.mechanics.deenergizeAll();
      this.state = SystemState.IDLE;
    }
  }

  private startNext(nowMs: number): void {
    if (this.state === SystemState.IDLE) {
      if (this.pendingJog) {
        const j = this.pendingJog;
        this.pendingJog = null;
        this.activeExec = this.buildJog(j);
        return;
      }
      if (this.pendingImm) {
        const imm = this.pendingImm;
        this.pendingImm = null;
        this.activeExec = this.buildImm(imm, nowMs);
      }
    } else if (this.state === SystemState.CALIBRATING) {
      if (this.calStepPending) {
        this.calStepPending = false;
        this.activeExec = this.buildCalStep();
      }
    } else if (this.state === SystemState.STREAMING) {
      const m = this.interrupted ?? this.ring.shift() ?? null;
      this.interrupted = null;
      if (m) this.activeExec = this.buildMotion(m);
    }
  }

  private buildCalStep(): ActiveExec | null {
    const curX = this.mechanics.stepsX;
    const curY = this.mechanics.stepsY;
    let tx = curX;
    let ty = curY;
    if (this.calMode === CalProbeMode.POS_X) tx = Math.min(CAL_MAX_ABS_STEPS, curX + CAL_PROBE_STEP_DELTA);
    else if (this.calMode === CalProbeMode.NEG_X) tx = Math.max(-CAL_MAX_ABS_STEPS, curX - CAL_PROBE_STEP_DELTA);
    else if (this.calMode === CalProbeMode.POS_Y) ty = Math.min(CAL_MAX_ABS_STEPS, curY + CAL_PROBE_STEP_DELTA);
    else if (this.calMode === CalProbeMode.NEG_Y) ty = Math.max(-CAL_MAX_ABS_STEPS, curY - CAL_PROBE_STEP_DELTA);
    else if (this.calMode === CalProbeMode.BACKLASH_X) {
      const d = this.calBacklashForward ? CAL_BACKLASH_STEP_DELTA : -CAL_BACKLASH_STEP_DELTA;
      this.calBacklashForward = !this.calBacklashForward;
      tx = Math.max(-CAL_MAX_ABS_STEPS, Math.min(CAL_MAX_ABS_STEPS, curX + d));
    } else if (this.calMode === CalProbeMode.BACKLASH_Y) {
      const d = this.calBacklashForward ? CAL_BACKLASH_STEP_DELTA : -CAL_BACKLASH_STEP_DELTA;
      this.calBacklashForward = !this.calBacklashForward;
      ty = Math.max(-CAL_MAX_ABS_STEPS, Math.min(CAL_MAX_ABS_STEPS, curY + d));
    }
    return {
      phases: [{ kind: 'move', tx, ty, tz: this.mechanics.stepsZ, delayUs: CAL_PROBE_DELAY_US, seqId: 0, ink: false, remUs: -1, applyBacklash: false }],
      deenergize: true,
      onComplete: () => {
        if (this.state === SystemState.CALIBRATING && this.calActive) {
          this.calStepSeq = (this.calStepSeq + 1) & 0xffff;
          this.calStepReady = true;
        }
      }
    };
  }

  private buildJog(j: JogPayload): ActiveExec {
    const cfg = this.mechanics.config;
    const bypass = (j.flags & JogFlags.BYPASS_LIMITS) !== 0;
    const tx = this.clamp(PlotterAxis.X, this.mechanics.stepsX + (j.axis === PlotterAxis.X ? j.stepDelta : 0), bypass);
    const ty = this.clamp(PlotterAxis.Y, this.mechanics.stepsY + (j.axis === PlotterAxis.Y ? j.stepDelta : 0), bypass);
    const tz = this.clamp(PlotterAxis.Z, this.mechanics.stepsZ + (j.axis === PlotterAxis.Z ? j.stepDelta : 0), bypass);
    const fb = j.axis === PlotterAxis.Z ? cfg.defaultZDelayUs : cfg.defaultRapidDelayUs;
    const delayUs = Math.max(PROTO.MIN_STEP_DELAY_US, j.stepDelayUs === 0 ? fb : j.stepDelayUs);
    return {
      phases: [{ kind: 'move', tx, ty, tz, delayUs, seqId: 0, ink: false, remUs: -1 }],
      deenergize: true,
      onComplete: () => {}
    };
  }

  private buildImm(task: ImmediateTask, nowMs: number): ActiveExec | null {
    const cfg = this.mechanics.config;
    const zUp = this.mechanics.axisMmToSteps(PlotterAxis.Z, cfg.zUpPos);
    const zDown = this.mechanics.axisMmToSteps(PlotterAxis.Z, cfg.zDownPos);
    const settleUs = cfg.penSettleMs * 1000;
    if (task.kind === 'jingle') {
      this.recordChiptune(task.id, nowMs);
      this.mechanics.deenergizeAll();
      return null;
    }
    if (task.kind === 'pen_up' || task.kind === 'pen_down') {
      const tz = task.kind === 'pen_up' ? zUp : zDown;
      const phases: Phase[] = [{ kind: 'move', tx: this.mechanics.stepsX, ty: this.mechanics.stepsY, tz, delayUs: cfg.defaultZDelayUs, seqId: 0, ink: false, remUs: -1 }];
      if (settleUs > 0) phases.push({ kind: 'dwell', remUs: settleUs });
      return { phases, deenergize: true, onComplete: () => {} };
    }
    this.state = SystemState.HOMING;
    const tx = task.kind === 'goto' ? task.tx : 0;
    const ty = task.kind === 'goto' ? task.ty : 0;
    const phases: Phase[] = [{ kind: 'move', tx: UNSET, ty: UNSET, tz: zUp, delayUs: cfg.defaultZDelayUs, seqId: 0, ink: false, remUs: -1 }];
    if (settleUs > 0) phases.push({ kind: 'dwell', remUs: settleUs });
    phases.push({ kind: 'move', tx, ty: UNSET, tz: zUp, delayUs: cfg.defaultRapidDelayUs, seqId: 0, ink: false, remUs: -1 });
    phases.push({ kind: 'move', tx: UNSET, ty, tz: zUp, delayUs: cfg.defaultRapidDelayUs, seqId: 0, ink: false, remUs: -1 });
    if (task.kind === 'home' && task.includeZ) {
      phases.push({ kind: 'move', tx: UNSET, ty: UNSET, tz: 0, delayUs: cfg.defaultZDelayUs, seqId: 0, ink: false, remUs: -1 });
    }
    return {
      phases,
      deenergize: true,
      onComplete: () => {
        if (this.state === SystemState.HOMING) this.state = SystemState.IDLE;
      }
    };
  }

  private buildMotion(m: MotionPayload): ActiveExec {
    const cfg = this.mechanics.config;
    const phases: Phase[] = [];
    const zUp = this.mechanics.axisMmToSteps(PlotterAxis.Z, cfg.zUpPos);
    const zDown = this.mechanics.axisMmToSteps(PlotterAxis.Z, cfg.zDownPos);
    const settleUs = cfg.penSettleMs * 1000;
    const dUs = (req: number, fb: number) => Math.max(PROTO.MIN_STEP_DELAY_US, req === 0 ? fb : req);

    if (m.cmd === MotionCmd.DWELL) {
      phases.push({ kind: 'dwell', remUs: m.stepDelayUs * 1000 });
    } else if (m.cmd === MotionCmd.PEN_UP) {
      const tz = this.resolveZ(m.targetZ, zUp);
      phases.push({ kind: 'move', tx: this.mechanics.stepsX, ty: this.mechanics.stepsY, tz, delayUs: dUs(m.stepDelayUs, cfg.defaultZDelayUs), seqId: m.seqId, ink: false, remUs: -1 });
      if (settleUs > 0) phases.push({ kind: 'dwell', remUs: settleUs });
    } else if (m.cmd === MotionCmd.PEN_DOWN) {
      const tz = this.isDryRunActive ? zUp : this.resolveZ(m.targetZ, zDown);
      phases.push({ kind: 'move', tx: this.mechanics.stepsX, ty: this.mechanics.stepsY, tz, delayUs: dUs(m.stepDelayUs, cfg.defaultZDelayUs), seqId: m.seqId, ink: false, remUs: -1 });
      if (settleUs > 0) phases.push({ kind: 'dwell', remUs: settleUs });
    } else {
      const tx = m.targetX === PROTO.COORD_UNCHANGED ? this.mechanics.stepsX : this.clamp(PlotterAxis.X, this.mechanics.axisMmToSteps(PlotterAxis.X, m.targetX), false);
      const ty = m.targetY === PROTO.COORD_UNCHANGED ? this.mechanics.stepsY : this.clamp(PlotterAxis.Y, this.mechanics.axisMmToSteps(PlotterAxis.Y, m.targetY), false);
      const defZ = m.cmd === MotionCmd.RAPID_MOVE ? zUp : zDown;
      const tz = this.isDryRunActive ? zUp : this.resolveZ(m.targetZ, defZ);
      const delayUs = dUs(m.stepDelayUs, m.cmd === MotionCmd.RAPID_MOVE ? cfg.defaultRapidDelayUs : cfg.defaultDrawDelayUs);
      if ((m.flags & MotionFlags.Z_FIRST) !== 0 && tz !== this.mechanics.stepsZ) {
        phases.push({ kind: 'move', tx: this.mechanics.stepsX, ty: this.mechanics.stepsY, tz, delayUs: cfg.defaultZDelayUs, seqId: m.seqId, ink: false, remUs: -1 });
      }
      phases.push({ kind: 'move', tx, ty, tz, delayUs, seqId: m.seqId, ink: true, remUs: -1 });
    }

    const endJob = (m.flags & MotionFlags.END_JOB) !== 0;
    if (endJob) {
      phases.push({ kind: 'move', tx: UNSET, ty: UNSET, tz: zUp, delayUs: cfg.defaultZDelayUs, seqId: m.seqId, ink: false, remUs: -1 });
      if (settleUs > 0) phases.push({ kind: 'dwell', remUs: settleUs });
      phases.push({ kind: 'move', tx: 0, ty: UNSET, tz: zUp, delayUs: cfg.defaultRapidDelayUs, seqId: m.seqId, ink: false, remUs: -1 });
      phases.push({ kind: 'move', tx: UNSET, ty: 0, tz: zUp, delayUs: cfg.defaultRapidDelayUs, seqId: m.seqId, ink: false, remUs: -1 });
    }

    return {
      phases,
      src: m,
      deenergize: endJob,
      onComplete: (ms) => {
        this.lastAckSeq = m.seqId;
        if (endJob) {
          this.isOfflineJobActive = false;
          this.isDryRunActive = false;
          this.recordChiptune(1, ms);
          this.state = SystemState.IDLE;
        }
      }
    };
  }

  private advancePhase(p: Phase, budgetUs: number, nowMs: number): number {
    if (p.kind === 'dwell') {
      this.activeDelayUs = 0;
      const c = Math.min(budgetUs, p.remUs);
      p.remUs -= c;
      return c;
    }
    const rtx = p.tx === UNSET ? this.mechanics.stepsX : p.tx;
    const rty = p.ty === UNSET ? this.mechanics.stepsY : p.ty;
    const dx = rtx - this.mechanics.stepsX;
    const dy = rty - this.mechanics.stepsY;
    const dz = p.tz - this.mechanics.stepsZ;
    const rem = Math.max(Math.abs(dx), Math.abs(dy), Math.abs(dz));
    if (rem === 0) {
      p.remUs = 0;
      return 0;
    }
    const needUs = p.remUs < 0 ? rem * p.delayUs : p.remUs;
    this.activeDelayUs = p.delayUs;
    const px = this.mechanics.physicalXMm;
    const py = this.mechanics.physicalYMm;
    const full = budgetUs >= needUs;
    const sx = full ? dx : Math.round(dx * (budgetUs / needUs));
    const sy = full ? dy : Math.round(dy * (budgetUs / needUs));
    const sz = full ? dz : Math.round(dz * (budgetUs / needUs));
    if (sx !== 0 || sy !== 0 || sz !== 0) {
      const fired = this.mechanics.moveSteps(sx, sy, sz, nowMs, p.applyBacklash ?? true);
      for (const ev of fired) {
        this.backlashMarkers.push({ xMm: px, yMm: py, axis: ev.axis, steps: ev.steps });
        if (this.backlashMarkers.length > MAX_BACKLASH_MARKERS) this.backlashMarkers.shift();
      }
      const nx = this.mechanics.physicalXMm;
      const ny = this.mechanics.physicalYMm;
      if (p.ink && (Math.abs(nx - px) > 1e-4 || Math.abs(ny - py) > 1e-4)) {
        this.strokes.push({
          x1Mm: px,
          y1Mm: py,
          x2Mm: nx,
          y2Mm: ny,
          zMm: this.mechanics.currentZFixed / 100,
          penDown: this.mechanics.isPenDown && !this.isDryRunActive,
          seqId: p.seqId
        });
        if (this.strokes.length > MAX_STROKES) this.strokes.shift();
        this.strokeRevision++;
      }
    }
    p.remUs = full ? 0 : needUs - budgetUs;
    return full ? needUs : budgetUs;
  }

  private finishExec(exec: ActiveExec, nowMs: number): void {
    this.activeExec = null;
    this.activeDelayUs = 0;
    if (exec.deenergize) this.mechanics.deenergizeAll();
    exec.onComplete(nowMs);
  }

  private clamp(axis: number, desired: number, bypass: boolean): number {
    if (bypass) return desired;
    const { clamped, exceeded } = this.mechanics.clampTargetSteps(axis, desired);
    if (exceeded) this.activeError = ErrorCode.SOFT_LIMIT_EXCEEDED;
    return clamped;
  }

  private resolveZ(targetFixed: number, fallbackSteps: number): number {
    const desired =
      targetFixed === PROTO.COORD_UNCHANGED
        ? this.mechanics.stepsZ
        : targetFixed === PROTO.Z_USE_DEFAULT
          ? fallbackSteps
          : this.mechanics.axisMmToSteps(PlotterAxis.Z, targetFixed);
    return this.clamp(PlotterAxis.Z, desired, false);
  }
}