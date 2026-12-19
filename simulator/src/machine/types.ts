export type FirmwareProfile = 'CORE' | 'FULL';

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

export interface SimulatorSettings {
  profile: FirmwareProfile;
  deviceName: string;
  fwVersion: number;
  ipAddress: string;
  port: number;
  secretHex: string;
  fsCapacityBytes: number;
  freeHeapBytes: number;
  initialBootId: number;
  enableBiArc: boolean;
  strictUploadValidation: boolean;
}

export interface HttpResponse {
  status: number;
  body: string;
}

export type MachineEvent =
  | { kind: 'frame'; raw: Uint8Array }
  | { kind: 'close'; code: number; reason: string };

export type WireTapFn = (dir: 'TX' | 'RX', msgType: number | null, summary: string, raw: Uint8Array, crcValid: boolean) => void;