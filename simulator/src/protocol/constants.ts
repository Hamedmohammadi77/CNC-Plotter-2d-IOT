export const PROTO = {
  VERSION: 2,
  MAGIC_DOWN: 0xaa55,
  MAGIC_UP: 0xbb55,
  HEADER_SIZE: 4,
  CRC_SIZE: 1,
  OVERHEAD: 5,
  MAX_PAYLOAD: 240,
  MAX_WS_RX: 2048,
  RING_CAP: 32,
  MIN_STEP_DELAY_US: 700,
  KEEPALIVE_MS: 1000,
  COMM_TIMEOUT_MS: 3000,
  DEBUG_TELEM_INTERVAL_MS: 200,
  DEFAULT_PORT: 8080,
  WS_CLOSE_BUSY: 4001,
  AUTH_SECRET_SIZE: 16,
  AUTH_NONCE_WINDOW: 64,
  AUTH_MAX_FAIL_STREAK: 5,
  FILE_META_MAX_BYTES: 1024,
  COORD_UNCHANGED: -32768,
  Z_USE_DEFAULT: 32767,
  DEFAULT_STEPS_PER_MM_X100: 6519,
  DEFAULT_BACKLASH_STEPS: 22,
  DEFAULT_MAX_TRAVEL_X: 10000,
  DEFAULT_MAX_TRAVEL_Y: 10000,
  DEFAULT_Z_UP_POS: 500,
  DEFAULT_Z_DOWN_POS: 0,
  DEFAULT_Z_MIN_POS: -200,
  DEFAULT_Z_MAX_POS: 1000,
  DEFAULT_DRAW_DELAY_US: 1500,
  DEFAULT_RAPID_DELAY_US: 1000,
  DEFAULT_Z_DELAY_US: 2000,
  DEFAULT_PEN_SETTLE_MS: 85,
  DEFAULT_COIL_TIMEOUT_MS: 500,
  SSID_BYTES: 33,
  PASSWORD_BYTES: 65,
  FILE_HEADER_SIZE: 16
} as const;

export const MsgType = {
  MOTION: 0x01,
  ARC: 0x02,
  JOG: 0x03,
  SYSTEM: 0x04,
  CONFIG_GET: 0x05,
  CONFIG_SET: 0x06,
  PING: 0x07,
  AUTH_HANDSHAKE: 0x08,
  WIFI_CONFIG: 0x09,
  PAIR_REQUEST: 0x0a,
  TELEMETRY: 0x81,
  CMD_ACK: 0x82,
  CONFIG_REPORT: 0x83,
  PONG: 0x84,
  AUTH_RESULT: 0x85,
  AUTH_CHALLENGE: 0x86,
  DEBUG_TELEM: 0x87,
  PAIR_RESULT: 0x88
} as const;

export const MotionCmd = {
  LINEAR_MOVE: 1,
  RAPID_MOVE: 2,
  PEN_UP: 3,
  PEN_DOWN: 4,
  DWELL: 5
} as const;

export const SystemAction = {
  SET_ZERO: 0x01,
  HOME: 0x02,
  PAUSE: 0x03,
  RESUME: 0x04,
  EMERGENCY_STOP: 0x05,
  CLEAR_ERROR: 0x06,
  FLUSH_QUEUE: 0x07,
  DEENERGIZE: 0x08,
  PLAY_JINGLE: 0x09,
  REQUEST_TELEMETRY: 0x0a,
  BEGIN_JOB: 0x0b,
  PEN_UP: 0x0c,
  PEN_DOWN: 0x0d,
  RESET_PAIRING: 0x0e,
  SET_DEBUG_TELEM: 0x0f,
  CAL_BEGIN: 0x10,
  CAL_ABORT: 0x11,
  CAL_STEP_DONE: 0x12
} as const;

export const CalProbeMode = {
  POS_X: 0,
  NEG_X: 1,
  POS_Y: 2,
  NEG_Y: 3,
  BACKLASH_X: 4,
  BACKLASH_Y: 5,
  MANUAL: 6
} as const;

export const PlotterAxis = { X: 0, Y: 1, Z: 2 } as const;

export const SystemState = {
  BOOTING: 0,
  IDLE: 1,
  STREAMING: 2,
  HOLD_PAUSED: 3,
  HOMING: 4,
  ERROR: 5,
  ESTOP_LATCH: 6,
  CALIBRATING: 7
} as const;

export const STATE_NAMES: Record<number, string> = {
  0: 'BOOTING',
  1: 'IDLE',
  2: 'STREAMING',
  3: 'HOLD_PAUSED',
  4: 'HOMING',
  5: 'ERROR',
  6: 'ESTOP_LATCH',
  7: 'CALIBRATING'
};

export const ErrorCode = {
  NONE: 0,
  SOFT_LIMIT_EXCEEDED: 1,
  BUFFER_OVERRUN: 2,
  INVALID_CHECKSUM: 3,
  INVALID_FRAME: 4,
  UNSUPPORTED_MSG: 5,
  INVALID_STATE: 6,
  AUTH_REQUIRED: 7,
  COMM_TIMEOUT: 8,
  THERMAL_SHUTDOWN: 9,
  MOTOR_STALL: 10,
  CLIENT_BUSY: 11,
  VERSION_MISMATCH: 12,
  RATE_LIMITED: 13,
  UNPAIRED: 14
} as const;

export const ERROR_NAMES: Record<number, string> = {
  0: 'NONE',
  1: 'SOFT_LIMIT_EXCEEDED',
  2: 'BUFFER_OVERRUN',
  3: 'INVALID_CHECKSUM',
  4: 'INVALID_FRAME',
  5: 'UNSUPPORTED_MSG',
  6: 'INVALID_STATE',
  7: 'AUTH_REQUIRED',
  8: 'COMM_TIMEOUT',
  9: 'THERMAL_SHUTDOWN',
  10: 'MOTOR_STALL',
  11: 'CLIENT_BUSY',
  12: 'VERSION_MISMATCH',
  13: 'RATE_LIMITED',
  14: 'UNPAIRED'
};

export const BacklashMode = { DISABLED: 0, FIRMWARE: 1 } as const;
export const AuthMode = { NONE: 0, HMAC_SHA256: 1, TOFU_UNPAIRED: 2 } as const;
export const AuthStatus = {
  OK: 0,
  INVALID_SIG: 1,
  EXPIRED: 2,
  REPLAYED_NONCE: 3,
  RATE_LIMITED: 4,
  VERSION_MISMATCH: 5,
  UNPAIRED: 6
} as const;
export const PairStatus = {
  OK: 0,
  ALREADY_PAIRED: 1,
  VERSION_MISMATCH: 2,
  DISABLED: 3,
  RATE_LIMITED: 4
} as const;
export const WifiMode = { AUTO_FALLBACK: 0, AP_ONLY: 1, STA_ONLY: 2, AP_STA: 3 } as const;

export const MotionFlags = { Z_FIRST: 1, END_CONTOUR: 2, END_JOB: 4 } as const;
export const JogFlags = { BYPASS_LIMITS: 1 } as const;
export const ZeroMask = { X: 1, Y: 2, Z: 4, XY: 3, ALL: 7 } as const;
export const ConfigFlags = { PERSIST_NVS: 1, APPLY_NOW: 2 } as const;
export const WifiFlags = { PERSIST_NVS: 1, RECONNECT_NOW: 2 } as const;
export const StatusFlags = {
  COIL_X: 1,
  COIL_Y: 2,
  COIL_Z: 4,
  PEN_DOWN: 8,
  ZEROED: 16,
  AUTH_OK: 32,
  OFFLINE_JOB: 64,
  DRY_RUN: 128
} as const;
export const ReportFlags = { PAIRED: 1, CALIBRATING: 2 } as const;
export const DebugFlags = { PAIRED: 1, CAL_ACTIVE: 2, CAL_STEP_READY: 4 } as const;
export const ButtonMask = {
  ESTOP: 1,
  PAUSE_RESUME: 2,
  HOME: 4,
  PEN_TOGGLE: 8,
  JOY_SW: 16
} as const;
export const FeatureFlags = {
  AUTH_REQUIRED: 1,
  TFT_HUD: 2,
  KEYPAD: 4,
  LITTLEFS: 8,
  BI_ARC: 16,
  CHIPTUNE: 32,
  FW_BACKLASH: 64,
  WIFI_PROV: 128,
  TOFU_PAIRING: 256,
  DEBUG_TELEM: 512,
  CAL_PROBE: 1024,
  STATUS_LED: 2048
} as const;