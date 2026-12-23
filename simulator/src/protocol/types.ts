export interface PlotterFrame {
  magic: number;
  msgType: number;
  payload: Uint8Array;
}

export interface MotionPayload {
  seqId: number;
  cmd: number;
  flags: number;
  targetX: number;
  targetY: number;
  targetZ: number;
  stepDelayUs: number;
}

export interface ArcPayload {
  seqId: number;
  flags: number;
  reserved: number;
  endX: number;
  endY: number;
  endZ: number;
  centerDx: number;
  centerDy: number;
  stepDelayUs: number;
  maxChordErr: number;
}

export interface JogPayload {
  stepDelta: number;
  stepDelayUs: number;
  axis: number;
  flags: number;
}

export interface SystemPayload {
  action: number;
  param: number;
}

export interface ConfigPayload {
  flags: number;
  backlashMode: number;
  axisInvertMask: number;
  reserved: number;
  backlashStepsX: number;
  backlashStepsY: number;
  defaultDrawDelayUs: number;
  defaultRapidDelayUs: number;
  defaultZDelayUs: number;
  penSettleMs: number;
  zUpPos: number;
  zDownPos: number;
  zMinPos: number;
  zMaxPos: number;
  maxTravelX: number;
  maxTravelY: number;
  stepsPerMmXX100: number;
  stepsPerMmYX100: number;
  stepsPerMmZX100: number;
  coilIdleTimeoutMs: number;
}

export interface PingPayload {
  pingId: number;
  clientTimeMs: bigint;
}

export interface AuthHandshakePayload {
  clientNonce: number;
  hmacSha256: Uint8Array;
}

export interface WifiConfigPayload {
  wifiMode: number;
  flags: number;
  ssid: string;
  password: string;
}

export interface PairRequestPayload {
  protocolVersion: number;
  flags: number;
  reserved: number;
}

export interface TelemetryPayload {
  lastAckSeq: number;
  currentX: number;
  currentY: number;
  currentZ: number;
  freeSlots: number;
  state: number;
  errorCode: number;
  statusFlags: number;
  activeDelayUs: number;
}

export interface CmdAckPayload {
  refSeqId: number;
  ackedMsgType: number;
  errorCode: number;
  freeSlots: number;
  state: number;
}

export interface ConfigReportPayload {
  protocolVersion: number;
  ringBufferCapacity: number;
  featureFlags: number;
  fwVersion: number;
  bootId: number;
  config: ConfigPayload;
  reportFlags: number;
}

export interface PongPayload {
  pingId: number;
  clientTimeMs: bigint;
  serverUptimeMs: bigint;
}

export interface AuthResultPayload {
  status: number;
  protocolVersion: number;
  reserved: number;
  sessionTtlS: number;
}

export interface AuthChallengePayload {
  serverChallenge: bigint;
  sessionTtlS: number;
  protocolVersion: number;
  authMode: number;
  reserved: number;
}

export interface DebugTelemPayload {
  freeHeap: number;
  maxStepJitterUs: number;
  chipTempX10C: number;
  coilPhaseXy: number;
  coilPhaseZ: number;
  queueHighWater: number;
  rssiDbm: number;
  buttonMask: number;
  debugFlags: number;
  calStepSeq: number;
}

export interface PairResultPayload {
  status: number;
  protocolVersion: number;
  reserved: number;
  sessionTtlS: number;
  ownerSecret: Uint8Array;
}

export type DownstreamMessage =
  | { kind: 'motion'; payload: MotionPayload }
  | { kind: 'arc'; payload: ArcPayload }
  | { kind: 'jog'; payload: JogPayload }
  | { kind: 'system'; payload: SystemPayload }
  | { kind: 'config_get' }
  | { kind: 'config_set'; payload: ConfigPayload }
  | { kind: 'ping'; payload: PingPayload }
  | { kind: 'auth_handshake'; payload: AuthHandshakePayload }
  | { kind: 'wifi_config'; payload: WifiConfigPayload }
  | { kind: 'pair_request'; payload: PairRequestPayload };

export type UpstreamMessage =
  | { kind: 'telemetry'; payload: TelemetryPayload }
  | { kind: 'cmd_ack'; payload: CmdAckPayload }
  | { kind: 'config_report'; payload: ConfigReportPayload }
  | { kind: 'pong'; payload: PongPayload }
  | { kind: 'auth_result'; payload: AuthResultPayload }
  | { kind: 'auth_challenge'; payload: AuthChallengePayload }
  | { kind: 'debug_telem'; payload: DebugTelemPayload }
  | { kind: 'pair_result'; payload: PairResultPayload };

export interface PltFileHeader {
  protocolVersion: number;
  flags: number;
  reserved: number;
  packetCount: number;
  boundsX: number;
  boundsY: number;
}

export interface PltFile {
  header: PltFileHeader;
  frames: PlotterFrame[];
}

export interface PltFileMeta {
  title?: string;
  tags?: string[];
  engine_id?: string;
  score?: number;
}