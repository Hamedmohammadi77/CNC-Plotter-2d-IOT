#ifndef PLOTTER_PROTOCOL_H
#define PLOTTER_PROTOCOL_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <string.h>

#ifdef __cplusplus
extern "C" {
#endif

/* ============================================================================
 * Protocol Constants & Safety Defaults (v1.1 -- Frozen)
 * ============================================================================ */

#define PLOTTER_PROTOCOL_VERSION          1U
#define PLOTTER_MAGIC_DOWNSTREAM          0xAA55U /* Android -> ESP32 (wire: 55 AA) */
#define PLOTTER_MAGIC_UPSTREAM            0xBB55U /* ESP32 -> Android (wire: 55 BB) */

#define PLOTTER_FRAME_HEADER_SIZE         4U
#define PLOTTER_FRAME_CRC_SIZE            1U
#define PLOTTER_FRAME_OVERHEAD            (PLOTTER_FRAME_HEADER_SIZE + PLOTTER_FRAME_CRC_SIZE)
#define PLOTTER_MAX_PAYLOAD_SIZE          240U
#define PLOTTER_MAX_FRAME_SIZE            (PLOTTER_FRAME_OVERHEAD + PLOTTER_MAX_PAYLOAD_SIZE)

#define PLOTTER_RING_BUFFER_CAPACITY      32U
#define PLOTTER_MIN_STEP_DELAY_US         700U    /* 28BYJ-48 5V pull-out torque floor */
#define PLOTTER_KEEPALIVE_INTERVAL_MS     1000U
#define PLOTTER_COMM_TIMEOUT_MS           3000U
#define PLOTTER_WS_DEFAULT_PORT           8080U
#define PLOTTER_WS_CLOSE_CLIENT_BUSY      4001U

/* Special coordinate sentinels */
#define PLOTTER_COORD_UNCHANGED           ((int16_t)-32768) /* 0x8000: keep axis as-is */
#define PLOTTER_Z_USE_DEFAULT             ((int16_t)32767)  /* 0x7FFF: use z_up/z_down */

/* Mechanical & timing defaults */
#define PLOTTER_DEFAULT_STEPS_PER_MM_X100 6519U   /* 65.19 half-steps/mm (20T M1 pinion) */
#define PLOTTER_DEFAULT_BACKLASH_STEPS    22U     /* ~0.34 mm gear deadband */
#define PLOTTER_DEFAULT_MAX_TRAVEL_X      10000U  /* 100.00 mm */
#define PLOTTER_DEFAULT_MAX_TRAVEL_Y      10000U  /* 100.00 mm */
#define PLOTTER_DEFAULT_Z_UP_POS          500     /*  +5.00 mm */
#define PLOTTER_DEFAULT_Z_DOWN_POS        0       /*   0.00 mm */
#define PLOTTER_DEFAULT_Z_MIN_POS         (-200)  /*  -2.00 mm (desk-crash guard) */
#define PLOTTER_DEFAULT_Z_MAX_POS         1000    /* +10.00 mm (top-stop guard) */
#define PLOTTER_DEFAULT_DRAW_DELAY_US     1500U
#define PLOTTER_DEFAULT_RAPID_DELAY_US    1000U
#define PLOTTER_DEFAULT_Z_DELAY_US        2000U
#define PLOTTER_DEFAULT_PEN_SETTLE_MS     85U     /* Proven settling dwell from v1 board */
#define PLOTTER_DEFAULT_COIL_TIMEOUT_MS   500U

/* ============================================================================
 * Compiler Packing & Static-Assert Portability
 * ============================================================================ */

#if defined(__cplusplus)
  #define PLOTTER_STATIC_ASSERT(cond, msg) static_assert((cond), msg)
#elif defined(__STDC_VERSION__) && (__STDC_VERSION__ >= 201112L)
  #define PLOTTER_STATIC_ASSERT(cond, msg) _Static_assert((cond), msg)
#else
  #define PLOTTER_STATIC_ASSERT(cond, msg)
#endif

#if defined(_MSC_VER)
  #define PLOTTER_PACK_BEGIN __pragma(pack(push, 1))
  #define PLOTTER_PACK_END   __pragma(pack(pop))
  #define PLOTTER_PACKED
#else
  #define PLOTTER_PACK_BEGIN
  #define PLOTTER_PACK_END
  #define PLOTTER_PACKED __attribute__((packed))
#endif

/* ============================================================================
 * Enumerations & Bitmasks
 * ============================================================================ */

typedef enum {
    /* Downstream: Client -> ESP32 */
    PLOTTER_MSG_MOTION         = 0x01,
    PLOTTER_MSG_ARC            = 0x02,
    PLOTTER_MSG_JOG            = 0x03,
    PLOTTER_MSG_SYSTEM         = 0x04,
    PLOTTER_MSG_CONFIG_GET     = 0x05,
    PLOTTER_MSG_CONFIG_SET     = 0x06,
    PLOTTER_MSG_PING           = 0x07,
    PLOTTER_MSG_AUTH_HANDSHAKE = 0x08,
    PLOTTER_MSG_WIFI_CONFIG    = 0x09,

    /* Upstream: ESP32 -> Client */
    PLOTTER_MSG_TELEMETRY      = 0x81,
    PLOTTER_MSG_CMD_ACK        = 0x82,
    PLOTTER_MSG_CONFIG_REPORT  = 0x83,
    PLOTTER_MSG_PONG           = 0x84,
    PLOTTER_MSG_AUTH_RESULT    = 0x85,
    PLOTTER_MSG_AUTH_CHALLENGE = 0x86
} PlotterMsgType;

typedef enum {
    PLOTTER_MOTION_LINEAR_MOVE = 0x01,
    PLOTTER_MOTION_RAPID_MOVE  = 0x02,
    PLOTTER_MOTION_PEN_UP      = 0x03,
    PLOTTER_MOTION_PEN_DOWN    = 0x04,
    PLOTTER_MOTION_DWELL       = 0x05
} PlotterMotionCmd;

typedef enum {
    PLOTTER_SYS_SET_ZERO          = 0x01, /* param: axis mask (0x00/0x07=XYZ, 0x03=XY, 0x04=Z) */
    PLOTTER_SYS_HOME              = 0x02, /* param: 0=XY safe lift, 1=XYZ */
    PLOTTER_SYS_PAUSE             = 0x03,
    PLOTTER_SYS_RESUME            = 0x04,
    PLOTTER_SYS_EMERGENCY_STOP    = 0x05,
    PLOTTER_SYS_CLEAR_ERROR       = 0x06,
    PLOTTER_SYS_FLUSH_QUEUE       = 0x07,
    PLOTTER_SYS_DEENERGIZE        = 0x08,
    PLOTTER_SYS_PLAY_JINGLE       = 0x09, /* param: melody ID */
    PLOTTER_SYS_REQUEST_TELEMETRY = 0x0A,
    PLOTTER_SYS_BEGIN_JOB         = 0x0B, /* param: 0=normal, 1=dry_run (pen stays up) */
    PLOTTER_SYS_PEN_UP            = 0x0C, /* immediate calibration pen-up in IDLE */
    PLOTTER_SYS_PEN_DOWN          = 0x0D  /* immediate calibration pen-down in IDLE */
} PlotterSystemAction;

typedef enum {
    PLOTTER_AXIS_X = 0,
    PLOTTER_AXIS_Y = 1,
    PLOTTER_AXIS_Z = 2
} PlotterAxis;

typedef enum {
    PLOTTER_STATE_BOOTING     = 0,
    PLOTTER_STATE_IDLE        = 1,
    PLOTTER_STATE_STREAMING   = 2,
    PLOTTER_STATE_HOLD_PAUSED = 3,
    PLOTTER_STATE_HOMING      = 4,
    PLOTTER_STATE_ERROR       = 5,
    PLOTTER_STATE_ESTOP_LATCH = 6
} PlotterSystemState;

typedef enum {
    PLOTTER_ERR_NONE                = 0,
    PLOTTER_ERR_SOFT_LIMIT_EXCEEDED = 1,
    PLOTTER_ERR_BUFFER_OVERRUN      = 2,
    PLOTTER_ERR_INVALID_CHECKSUM    = 3,
    PLOTTER_ERR_INVALID_FRAME       = 4,
    PLOTTER_ERR_UNSUPPORTED_MSG     = 5,
    PLOTTER_ERR_INVALID_STATE       = 6,
    PLOTTER_ERR_AUTH_REQUIRED       = 7,
    PLOTTER_ERR_COMM_TIMEOUT        = 8,
    PLOTTER_ERR_THERMAL_SHUTDOWN    = 9,
    PLOTTER_ERR_MOTOR_STALL         = 10,
    PLOTTER_ERR_CLIENT_BUSY         = 11
} PlotterErrorCode;

typedef enum {
    PLOTTER_BACKLASH_DISABLED = 0,
    PLOTTER_BACKLASH_FIRMWARE = 1
} PlotterBacklashMode;

typedef enum {
    PLOTTER_AUTH_MODE_NONE        = 0,
    PLOTTER_AUTH_MODE_HMAC_SHA256 = 1
} PlotterAuthMode;

typedef enum {
    PLOTTER_AUTH_OK             = 0,
    PLOTTER_AUTH_INVALID_SIG    = 1,
    PLOTTER_AUTH_EXPIRED        = 2,
    PLOTTER_AUTH_REPLAYED_NONCE = 3
} PlotterAuthStatus;

typedef enum {
    PLOTTER_WIFI_AUTO_FALLBACK = 0, /* Try STA 8s -> fallback to SoftAP (192.168.4.1) */
    PLOTTER_WIFI_AP_ONLY       = 1, /* Pure offline SoftAP */
    PLOTTER_WIFI_STA_ONLY      = 2, /* Router LAN only */
    PLOTTER_WIFI_AP_STA        = 3  /* Concurrent SoftAP + STA */
} PlotterWifiMode;

/* Motion flags */
#define PLOTTER_MFLAG_Z_FIRST       (1U << 0)
#define PLOTTER_MFLAG_END_CONTOUR   (1U << 1)
#define PLOTTER_MFLAG_END_JOB       (1U << 2)

/* Arc flags */
#define PLOTTER_AFLAG_CLOCKWISE     (1U << 0)
#define PLOTTER_AFLAG_END_CONTOUR   (1U << 1)
#define PLOTTER_AFLAG_END_JOB       (1U << 2)

/* Jog flags */
#define PLOTTER_JFLAG_BYPASS_LIMITS (1U << 0)

/* SET_ZERO axis bitmask */
#define PLOTTER_ZERO_X              (1U << 0)
#define PLOTTER_ZERO_Y              (1U << 1)
#define PLOTTER_ZERO_Z              (1U << 2)
#define PLOTTER_ZERO_XY             (PLOTTER_ZERO_X | PLOTTER_ZERO_Y)
#define PLOTTER_ZERO_ALL            (PLOTTER_ZERO_X | PLOTTER_ZERO_Y | PLOTTER_ZERO_Z)

/* Config flags */
#define PLOTTER_CFLAG_PERSIST_NVS   (1U << 0)
#define PLOTTER_CFLAG_APPLY_NOW     (1U << 1)

/* Axis inversion & swap mask */
#define PLOTTER_AXIS_INVERT_X       (1U << 0)
#define PLOTTER_AXIS_INVERT_Y       (1U << 1)
#define PLOTTER_AXIS_INVERT_Z       (1U << 2)
#define PLOTTER_AXIS_SWAP_XY        (1U << 3)

/* Wi-Fi config flags */
#define PLOTTER_WFLAG_PERSIST_NVS   (1U << 0)
#define PLOTTER_WFLAG_RECONNECT_NOW (1U << 1)

/* Telemetry status flags */
#define PLOTTER_SFLAG_COIL_X        (1U << 0)
#define PLOTTER_SFLAG_COIL_Y        (1U << 1)
#define PLOTTER_SFLAG_COIL_Z        (1U << 2)
#define PLOTTER_SFLAG_PEN_DOWN      (1U << 3)
#define PLOTTER_SFLAG_ZEROED        (1U << 4)
#define PLOTTER_SFLAG_AUTH_OK       (1U << 5)
#define PLOTTER_SFLAG_OFFLINE_JOB   (1U << 6)
#define PLOTTER_SFLAG_DRY_RUN       (1U << 7)

/* Firmware capability feature flags */
#define PLOTTER_FEAT_AUTH_REQUIRED  (1U << 0)
#define PLOTTER_FEAT_TFT_HUD        (1U << 1)
#define PLOTTER_FEAT_KEYPAD         (1U << 2)
#define PLOTTER_FEAT_LITTLEFS       (1U << 3)
#define PLOTTER_FEAT_BI_ARC         (1U << 4)
#define PLOTTER_FEAT_CHIPTUNE       (1U << 5)
#define PLOTTER_FEAT_FW_BACKLASH    (1U << 6)
#define PLOTTER_FEAT_WIFI_PROV      (1U << 7)

/* ============================================================================
 * Packed Wire Structs (Little-Endian)
 * ============================================================================ */

PLOTTER_PACK_BEGIN

typedef struct PLOTTER_PACKED {
    uint16_t magic;
    uint8_t  msg_type;
    uint8_t  payload_len;
} PlotterFrameHeader;

typedef struct PLOTTER_PACKED {
    uint32_t seq_id;
    uint8_t  cmd;
    uint8_t  flags;
    int16_t  target_x;
    int16_t  target_y;
    int16_t  target_z;
    uint16_t step_delay_us;
} PlotterMotionPayload;

typedef struct PLOTTER_PACKED {
    uint32_t seq_id;
    uint8_t  flags;
    uint8_t  reserved;
    int16_t  end_x;
    int16_t  end_y;
    int16_t  end_z;
    int16_t  center_dx;
    int16_t  center_dy;
    uint16_t step_delay_us;
    uint16_t max_chord_err;
} PlotterArcPayload;

typedef struct PLOTTER_PACKED {
    int32_t  step_delta;
    uint16_t step_delay_us;
    uint8_t  axis;
    uint8_t  flags;
} PlotterJogPayload;

typedef struct PLOTTER_PACKED {
    uint8_t action;
    uint8_t param;
} PlotterSystemPayload;

typedef struct PLOTTER_PACKED {
    uint8_t  flags;
    uint8_t  backlash_mode;
    uint8_t  axis_invert_mask;
    uint8_t  reserved;
    uint16_t backlash_steps_x;
    uint16_t backlash_steps_y;
    uint16_t default_draw_delay_us;
    uint16_t default_rapid_delay_us;
    uint16_t default_z_delay_us;
    uint16_t pen_settle_ms;
    int16_t  z_up_pos;
    int16_t  z_down_pos;
    int16_t  z_min_pos;
    int16_t  z_max_pos;
    uint16_t max_travel_x;
    uint16_t max_travel_y;
    uint16_t steps_per_mm_x_x100;
    uint16_t steps_per_mm_y_x100;
    uint16_t steps_per_mm_z_x100;
    uint16_t coil_idle_timeout_ms;
} PlotterConfigPayload;

typedef struct PLOTTER_PACKED {
    uint32_t ping_id;
    uint64_t client_time_ms;
} PlotterPingPayload;

typedef struct PLOTTER_PACKED {
    uint32_t client_nonce;
    uint8_t  hmac_sha256[32];
} PlotterAuthHandshakePayload;

typedef struct PLOTTER_PACKED {
    uint8_t wifi_mode;
    uint8_t flags;
    char    ssid[33];
    char    password[65];
} PlotterWifiConfigPayload;

typedef struct PLOTTER_PACKED {
    uint32_t last_ack_seq;
    int16_t  current_x;
    int16_t  current_y;
    int16_t  current_z;
    uint8_t  free_slots;
    uint8_t  state;
    uint8_t  error_code;
    uint8_t  status_flags;
    uint16_t active_delay_us;
} PlotterTelemetryPayload;

typedef struct PLOTTER_PACKED {
    uint32_t ref_seq_id;
    uint8_t  acked_msg_type;
    uint8_t  error_code;
    uint8_t  free_slots;
    uint8_t  state;
} PlotterCmdAckPayload;

typedef struct PLOTTER_PACKED {
    uint8_t              protocol_version;
    uint8_t              ring_buffer_capacity;
    uint16_t             feature_flags;
    uint32_t             fw_version;
    uint32_t             boot_id;
    PlotterConfigPayload config;
} PlotterConfigReportPayload;

typedef struct PLOTTER_PACKED {
    uint32_t ping_id;
    uint64_t client_time_ms;
    uint64_t server_uptime_ms;
} PlotterPongPayload;

typedef struct PLOTTER_PACKED {
    uint8_t  status;
    uint8_t  protocol_version;
    uint16_t reserved;
    uint32_t session_ttl_s;
} PlotterAuthResultPayload;

typedef struct PLOTTER_PACKED {
    uint64_t server_challenge;
    uint32_t session_ttl_s;
    uint8_t  protocol_version;
    uint8_t  auth_mode;
    uint16_t reserved;
} PlotterAuthChallengePayload;

/* LittleFS .plt offline vector file header */
typedef struct PLOTTER_PACKED {
    uint8_t  magic[4];         /* 'P', 'L', 'T', '1' */
    uint8_t  protocol_version; /* 1 */
    uint8_t  flags;            /* 0 */
    uint16_t reserved;         /* 0 */
    uint32_t packet_count;
    uint16_t bounds_x;         /* 0.01 mm */
    uint16_t bounds_y;         /* 0.01 mm */
} PlotterFileHeader;

PLOTTER_PACK_END

/* Compile-time wire size guarantees */
PLOTTER_STATIC_ASSERT(sizeof(PlotterFrameHeader)          == 4,   "Header must be 4 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterMotionPayload)        == 14,  "Motion payload must be 14 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterArcPayload)           == 20,  "Arc payload must be 20 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterJogPayload)           == 8,   "Jog payload must be 8 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterSystemPayload)        == 2,   "System payload must be 2 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterConfigPayload)        == 36,  "Config payload must be 36 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterPingPayload)          == 12,  "Ping payload must be 12 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterAuthHandshakePayload) == 36,  "AuthHandshake payload must be 36 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterWifiConfigPayload)    == 100, "WifiConfig payload must be 100 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterTelemetryPayload)     == 16,  "Telemetry payload must be 16 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterCmdAckPayload)        == 8,   "CmdAck payload must be 8 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterConfigReportPayload)  == 48,  "ConfigReport payload must be 48 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterPongPayload)          == 20,  "Pong payload must be 20 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterAuthResultPayload)    == 8,   "AuthResult payload must be 8 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterAuthChallengePayload) == 16,  "AuthChallenge payload must be 16 bytes");
PLOTTER_STATIC_ASSERT(sizeof(PlotterFileHeader)           == 16,  "FileHeader must be 16 bytes");

/* ============================================================================
 * Non-Owning Parsed Frame View & Helpers
 * ============================================================================ */

typedef struct {
    uint16_t       magic;
    uint8_t        msg_type;
    uint8_t        payload_len;
    const uint8_t* payload;
    size_t         frame_len;
} PlotterFrameView;

/* CRC-8/SMBUS: poly=0x07, init=0x00, no reflection, xorout=0x00 */
static inline uint8_t plotter_crc8(const uint8_t* data, size_t len) {
    uint8_t crc = 0x00U;
    for (size_t i = 0; i < len; ++i) {
        crc ^= data[i];
        for (uint8_t bit = 0; bit < 8U; ++bit) {
            if ((crc & 0x80U) != 0U) {
                crc = (uint8_t)((crc << 1U) ^ 0x07U);
            } else {
                crc = (uint8_t)(crc << 1U);
            }
        }
    }
    return crc;
}

/* Encode a complete frame into out_buf. Returns total bytes written, or 0 on error. */
static inline size_t plotter_encode_frame(
    uint16_t    magic,
    uint8_t     msg_type,
    const void* payload,
    uint8_t     payload_len,
    uint8_t*    out_buf,
    size_t      out_cap
) {
    const size_t total_len = (size_t)PLOTTER_FRAME_OVERHEAD + (size_t)payload_len;
    if (out_buf == NULL || payload_len > PLOTTER_MAX_PAYLOAD_SIZE || out_cap < total_len) {
        return 0U;
    }
    if (payload_len > 0U && payload == NULL) {
        return 0U;
    }

    out_buf[0] = (uint8_t)(magic & 0xFFU);
    out_buf[1] = (uint8_t)((magic >> 8U) & 0xFFU);
    out_buf[2] = msg_type;
    out_buf[3] = payload_len;

    if (payload_len > 0U) {
        memcpy(out_buf + PLOTTER_FRAME_HEADER_SIZE, payload, payload_len);
    }

    out_buf[PLOTTER_FRAME_HEADER_SIZE + payload_len] =
        plotter_crc8(out_buf, (size_t)PLOTTER_FRAME_HEADER_SIZE + (size_t)payload_len);
    return total_len;
}

/* Validate the next frame at buf[0..len-1]. Safe for batched WS frames & .plt files. */
static inline PlotterErrorCode plotter_validate_frame(
    const uint8_t*    buf,
    size_t            len,
    uint16_t          expected_magic,
    PlotterFrameView* out_view
) {
    if (buf == NULL || out_view == NULL || len < PLOTTER_FRAME_OVERHEAD) {
        return PLOTTER_ERR_INVALID_FRAME;
    }

    const uint16_t magic = (uint16_t)buf[0] | ((uint16_t)buf[1] << 8U);
    if (magic != expected_magic) {
        return PLOTTER_ERR_INVALID_FRAME;
    }

    const uint8_t msg_type    = buf[2];
    const uint8_t payload_len = buf[3];
    const size_t  frame_len   = (size_t)PLOTTER_FRAME_OVERHEAD + (size_t)payload_len;

    if (payload_len > PLOTTER_MAX_PAYLOAD_SIZE || len < frame_len) {
        return PLOTTER_ERR_INVALID_FRAME;
    }

    const uint8_t expected_crc =
        plotter_crc8(buf, (size_t)PLOTTER_FRAME_HEADER_SIZE + (size_t)payload_len);
    const uint8_t actual_crc = buf[PLOTTER_FRAME_HEADER_SIZE + payload_len];
    if (expected_crc != actual_crc) {
        return PLOTTER_ERR_INVALID_CHECKSUM;
    }

    out_view->magic       = magic;
    out_view->msg_type    = msg_type;
    out_view->payload_len = payload_len;
    out_view->payload     = (payload_len > 0U) ? (buf + PLOTTER_FRAME_HEADER_SIZE) : NULL;
    out_view->frame_len   = frame_len;
    return PLOTTER_ERR_NONE;
}

/* Safe, alignment-clean payload reader that enforces exact payload size. */
static inline bool plotter_read_payload(
    const PlotterFrameView* view,
    void*                   dst,
    size_t                  expected_size
) {
    if (view == NULL || dst == NULL || view->payload == NULL || view->payload_len != expected_size) {
        return false;
    }
    memcpy(dst, view->payload, expected_size);
    return true;
}

/* Populate a PlotterConfigPayload with v1.1 hardware defaults. */
static inline PlotterConfigPayload plotter_default_config(void) {
    PlotterConfigPayload cfg;
    cfg.flags                  = PLOTTER_CFLAG_PERSIST_NVS | PLOTTER_CFLAG_APPLY_NOW;
    cfg.backlash_mode          = PLOTTER_BACKLASH_FIRMWARE;
    cfg.axis_invert_mask       = 0x00U;
    cfg.reserved               = 0x00U;
    cfg.backlash_steps_x       = PLOTTER_DEFAULT_BACKLASH_STEPS;
    cfg.backlash_steps_y       = PLOTTER_DEFAULT_BACKLASH_STEPS;
    cfg.default_draw_delay_us  = PLOTTER_DEFAULT_DRAW_DELAY_US;
    cfg.default_rapid_delay_us = PLOTTER_DEFAULT_RAPID_DELAY_US;
    cfg.default_z_delay_us     = PLOTTER_DEFAULT_Z_DELAY_US;
    cfg.pen_settle_ms          = PLOTTER_DEFAULT_PEN_SETTLE_MS;
    cfg.z_up_pos               = PLOTTER_DEFAULT_Z_UP_POS;
    cfg.z_down_pos             = PLOTTER_DEFAULT_Z_DOWN_POS;
    cfg.z_min_pos              = PLOTTER_DEFAULT_Z_MIN_POS;
    cfg.z_max_pos              = PLOTTER_DEFAULT_Z_MAX_POS;
    cfg.max_travel_x           = PLOTTER_DEFAULT_MAX_TRAVEL_X;
    cfg.max_travel_y           = PLOTTER_DEFAULT_MAX_TRAVEL_Y;
    cfg.steps_per_mm_x_x100    = PLOTTER_DEFAULT_STEPS_PER_MM_X100;
    cfg.steps_per_mm_y_x100    = PLOTTER_DEFAULT_STEPS_PER_MM_X100;
    cfg.steps_per_mm_z_x100    = PLOTTER_DEFAULT_STEPS_PER_MM_X100;
    cfg.coil_idle_timeout_ms   = PLOTTER_DEFAULT_COIL_TIMEOUT_MS;
    return cfg;
}

#ifdef __cplusplus
}
#endif

#endif /* PLOTTER_PROTOCOL_H */