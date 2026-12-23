import type { CalibrationFaultConfig } from '../machine/mechanics';
import type { DebugTelemPayload, PltFileMeta } from '../protocol/types';

export interface StoredPltEntry {
  name: string;
  size: number;
  packets: number;
  bounds_x: number;
  bounds_y: number;
  meta?: PltFileMeta | null;
}

export interface StrokeRecord {
  x1Mm: number;
  y1Mm: number;
  x2Mm: number;
  y2Mm: number;
  zMm: number;
  penDown: boolean;
  seqId: number;
}

export interface BacklashMarker {
  xMm: number;
  yMm: number;
  axis: 'X' | 'Y';
  steps: number;
}

export interface WireLogEntry {
  id: number;
  ts: number;
  dir: 'TX' | 'RX';
  msgType: number | null;
  summary: string;
  hex: string;
  crcValid: boolean;
  bytes: number;
}

export interface MonitorSnapshot {
  profile: 'CORE' | 'FULL';
  speed: 1 | 10 | 200;
  forceBusy: boolean;
  strictUpload: boolean;
  biArc: boolean;
  ip: string;
  hostChoices: string[];
  port: number;
  bootIdHex: string;
  connected: boolean;
  authRequired: boolean;
  paired: boolean;
  authorized: boolean;
  configSent: boolean;
  secretHex: string;
  qrPayload: string;
  qrDataUrl: string;
  stage: string;
  stateName: string;
  stateCode: number;
  errorName: string;
  xMm: number;
  yMm: number;
  zMm: number;
  physicalXMm: number;
  physicalYMm: number;
  bedMaxXMm: number;
  bedMaxYMm: number;
  freeSlots: number;
  lastAckSeq: number;
  coilMask: number;
  penDown: boolean;
  zeroed: boolean;
  offlineActive: boolean;
  offlineQueued: number;
  offlineTotal: number;
  dryRun: boolean;
  backlashCountX: number;
  backlashCountY: number;
  fsFreeBytes: number;
  files: StoredPltEntry[];
  lastChiptune: { id: number; ts: number } | null;
  debugTelem: DebugTelemPayload;
  debugStreamOn: boolean;
  calFaults: CalibrationFaultConfig;
  cswshVulnerable: boolean;
}

export type MonitorCommand =
  | { cmd: 'setSpeed'; speed: 1 | 10 | 200 }
  | { cmd: 'setProfile'; profile: 'CORE' | 'FULL' }
  | { cmd: 'setForceBusy'; enabled: boolean }
  | { cmd: 'setStrictUpload'; enabled: boolean }
  | { cmd: 'setBiArc'; enabled: boolean }
  | { cmd: 'setQrHost'; host: string }
  | { cmd: 'disconnect' }
  | { cmd: 'brownout' }
  | { cmd: 'corruptCrc' }
  | { cmd: 'clearPaper' }
  | { cmd: 'keypad'; key: string }
  | { cmd: 'clearLog' }
  | { cmd: 'deleteFile'; name: string }
  | { cmd: 'runFile'; name: string }
  | { cmd: 'jogXY'; dxMm: number; dyMm: number }
  | { cmd: 'penToggle' }
  | { cmd: 'resetPairing' }
  | { cmd: 'setDebugTelem'; enabled: boolean }
  | { cmd: 'setCalFaults'; patch: Partial<CalibrationFaultConfig> }
  | { cmd: 'resetCalFaults' }
  | { cmd: 'pressButton'; btn: 'ESTOP' | 'PAUSE_RESUME' | 'HOME' | 'PEN_TOGGLE' }
  | { cmd: 'setCswshVulnerable'; enabled: boolean };