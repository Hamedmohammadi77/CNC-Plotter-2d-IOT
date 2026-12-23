import { ConfigFlags, ERROR_NAMES, ErrorCode, MsgType, PROTO, STATE_NAMES } from './constants.ts';
import { encodeFrame } from './frameCodec.ts';
import type { ConfigPayload, DownstreamMessage, PlotterFrame, UpstreamMessage } from './types.ts';

const encoder = new TextEncoder();
const decoder = new TextDecoder();

export function defaultConfig(): ConfigPayload {
  return {
    flags: ConfigFlags.PERSIST_NVS | ConfigFlags.APPLY_NOW,
    backlashMode: 1,
    axisInvertMask: 0,
    reserved: 0,
    backlashStepsX: PROTO.DEFAULT_BACKLASH_STEPS,
    backlashStepsY: PROTO.DEFAULT_BACKLASH_STEPS,
    defaultDrawDelayUs: PROTO.DEFAULT_DRAW_DELAY_US,
    defaultRapidDelayUs: PROTO.DEFAULT_RAPID_DELAY_US,
    defaultZDelayUs: PROTO.DEFAULT_Z_DELAY_US,
    penSettleMs: PROTO.DEFAULT_PEN_SETTLE_MS,
    zUpPos: PROTO.DEFAULT_Z_UP_POS,
    zDownPos: PROTO.DEFAULT_Z_DOWN_POS,
    zMinPos: PROTO.DEFAULT_Z_MIN_POS,
    zMaxPos: PROTO.DEFAULT_Z_MAX_POS,
    maxTravelX: PROTO.DEFAULT_MAX_TRAVEL_X,
    maxTravelY: PROTO.DEFAULT_MAX_TRAVEL_Y,
    stepsPerMmXX100: PROTO.DEFAULT_STEPS_PER_MM_X100,
    stepsPerMmYX100: PROTO.DEFAULT_STEPS_PER_MM_X100,
    stepsPerMmZX100: PROTO.DEFAULT_STEPS_PER_MM_X100,
    coilIdleTimeoutMs: PROTO.DEFAULT_COIL_TIMEOUT_MS
  };
}

function writeConfig(dv: DataView, off: number, c: ConfigPayload): void {
  dv.setUint8(off, c.flags);
  dv.setUint8(off + 1, c.backlashMode);
  dv.setUint8(off + 2, c.axisInvertMask);
  dv.setUint8(off + 3, c.reserved);
  dv.setUint16(off + 4, c.backlashStepsX, true);
  dv.setUint16(off + 6, c.backlashStepsY, true);
  dv.setUint16(off + 8, c.defaultDrawDelayUs, true);
  dv.setUint16(off + 10, c.defaultRapidDelayUs, true);
  dv.setUint16(off + 12, c.defaultZDelayUs, true);
  dv.setUint16(off + 14, c.penSettleMs, true);
  dv.setInt16(off + 16, c.zUpPos, true);
  dv.setInt16(off + 18, c.zDownPos, true);
  dv.setInt16(off + 20, c.zMinPos, true);
  dv.setInt16(off + 22, c.zMaxPos, true);
  dv.setUint16(off + 24, c.maxTravelX, true);
  dv.setUint16(off + 26, c.maxTravelY, true);
  dv.setUint16(off + 28, c.stepsPerMmXX100, true);
  dv.setUint16(off + 30, c.stepsPerMmYX100, true);
  dv.setUint16(off + 32, c.stepsPerMmZX100, true);
  dv.setUint16(off + 34, c.coilIdleTimeoutMs, true);
}

function readConfig(dv: DataView, off: number): ConfigPayload {
  return {
    flags: dv.getUint8(off),
    backlashMode: dv.getUint8(off + 1),
    axisInvertMask: dv.getUint8(off + 2),
    reserved: dv.getUint8(off + 3),
    backlashStepsX: dv.getUint16(off + 4, true),
    backlashStepsY: dv.getUint16(off + 6, true),
    defaultDrawDelayUs: dv.getUint16(off + 8, true),
    defaultRapidDelayUs: dv.getUint16(off + 10, true),
    defaultZDelayUs: dv.getUint16(off + 12, true),
    penSettleMs: dv.getUint16(off + 14, true),
    zUpPos: dv.getInt16(off + 16, true),
    zDownPos: dv.getInt16(off + 18, true),
    zMinPos: dv.getInt16(off + 20, true),
    zMaxPos: dv.getInt16(off + 22, true),
    maxTravelX: dv.getUint16(off + 24, true),
    maxTravelY: dv.getUint16(off + 26, true),
    stepsPerMmXX100: dv.getUint16(off + 28, true),
    stepsPerMmYX100: dv.getUint16(off + 30, true),
    stepsPerMmZX100: dv.getUint16(off + 32, true),
    coilIdleTimeoutMs: dv.getUint16(off + 34, true)
  };
}

function writeCString(out: Uint8Array, off: number, len: number, str: string): void {
  const raw = encoder.encode(str);
  if (raw.length >= len) throw new Error('cstring_overflow');
  out.set(raw, off);
}

function readCString(bytes: Uint8Array, off: number, len: number): string {
  let end = off;
  while (end < off + len && bytes[end] !== 0) end++;
  return decoder.decode(bytes.subarray(off, end));
}

export function encodeDownstream(msg: DownstreamMessage): Uint8Array {
  switch (msg.kind) {
    case 'motion': {
      const p = new Uint8Array(14);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.seqId >>> 0, true);
      dv.setUint8(4, msg.payload.cmd);
      dv.setUint8(5, msg.payload.flags);
      dv.setInt16(6, msg.payload.targetX, true);
      dv.setInt16(8, msg.payload.targetY, true);
      dv.setInt16(10, msg.payload.targetZ, true);
      dv.setUint16(12, msg.payload.stepDelayUs, true);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.MOTION, p);
    }
    case 'arc': {
      const p = new Uint8Array(20);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.seqId >>> 0, true);
      dv.setUint8(4, msg.payload.flags);
      dv.setUint8(5, msg.payload.reserved);
      dv.setInt16(6, msg.payload.endX, true);
      dv.setInt16(8, msg.payload.endY, true);
      dv.setInt16(10, msg.payload.endZ, true);
      dv.setInt16(12, msg.payload.centerDx, true);
      dv.setInt16(14, msg.payload.centerDy, true);
      dv.setUint16(16, msg.payload.stepDelayUs, true);
      dv.setUint16(18, msg.payload.maxChordErr, true);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.ARC, p);
    }
    case 'jog': {
      const p = new Uint8Array(8);
      const dv = new DataView(p.buffer);
      dv.setInt32(0, msg.payload.stepDelta, true);
      dv.setUint16(4, msg.payload.stepDelayUs, true);
      dv.setUint8(6, msg.payload.axis);
      dv.setUint8(7, msg.payload.flags);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.JOG, p);
    }
    case 'system': {
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.SYSTEM, new Uint8Array([msg.payload.action, msg.payload.param]));
    }
    case 'config_get':
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.CONFIG_GET);
    case 'config_set': {
      const p = new Uint8Array(36);
      writeConfig(new DataView(p.buffer), 0, msg.payload);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.CONFIG_SET, p);
    }
    case 'ping': {
      const p = new Uint8Array(12);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.pingId >>> 0, true);
      dv.setBigUint64(4, msg.payload.clientTimeMs & 0xffffffffffffffffn, true);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.PING, p);
    }
    case 'auth_handshake': {
      const p = new Uint8Array(36);
      new DataView(p.buffer).setUint32(0, msg.payload.clientNonce >>> 0, true);
      p.set(msg.payload.hmacSha256, 4);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.AUTH_HANDSHAKE, p);
    }
    case 'wifi_config': {
      const p = new Uint8Array(100);
      p[0] = msg.payload.wifiMode;
      p[1] = msg.payload.flags;
      writeCString(p, 2, PROTO.SSID_BYTES, msg.payload.ssid);
      writeCString(p, 35, PROTO.PASSWORD_BYTES, msg.payload.password);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.WIFI_CONFIG, p);
    }
    case 'pair_request': {
      const p = new Uint8Array(4);
      const dv = new DataView(p.buffer);
      dv.setUint8(0, msg.payload.protocolVersion);
      dv.setUint8(1, msg.payload.flags);
      dv.setUint16(2, msg.payload.reserved, true);
      return encodeFrame(PROTO.MAGIC_DOWN, MsgType.PAIR_REQUEST, p);
    }
  }
}

export function encodeUpstream(msg: UpstreamMessage): Uint8Array {
  switch (msg.kind) {
    case 'telemetry': {
      const p = new Uint8Array(16);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.lastAckSeq >>> 0, true);
      dv.setInt16(4, msg.payload.currentX, true);
      dv.setInt16(6, msg.payload.currentY, true);
      dv.setInt16(8, msg.payload.currentZ, true);
      dv.setUint8(10, msg.payload.freeSlots);
      dv.setUint8(11, msg.payload.state);
      dv.setUint8(12, msg.payload.errorCode);
      dv.setUint8(13, msg.payload.statusFlags);
      dv.setUint16(14, msg.payload.activeDelayUs, true);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.TELEMETRY, p);
    }
    case 'cmd_ack': {
      const p = new Uint8Array(8);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.refSeqId >>> 0, true);
      dv.setUint8(4, msg.payload.ackedMsgType);
      dv.setUint8(5, msg.payload.errorCode);
      dv.setUint8(6, msg.payload.freeSlots);
      dv.setUint8(7, msg.payload.state);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.CMD_ACK, p);
    }
    case 'config_report': {
      const p = new Uint8Array(52);
      const dv = new DataView(p.buffer);
      dv.setUint8(0, msg.payload.protocolVersion);
      dv.setUint8(1, msg.payload.ringBufferCapacity);
      dv.setUint16(2, msg.payload.featureFlags, true);
      dv.setUint32(4, msg.payload.fwVersion >>> 0, true);
      dv.setUint32(8, msg.payload.bootId >>> 0, true);
      writeConfig(dv, 12, msg.payload.config);
      dv.setUint8(48, msg.payload.reportFlags & 0xff);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.CONFIG_REPORT, p);
    }
    case 'pong': {
      const p = new Uint8Array(20);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.pingId >>> 0, true);
      dv.setBigUint64(4, msg.payload.clientTimeMs & 0xffffffffffffffffn, true);
      dv.setBigUint64(12, msg.payload.serverUptimeMs & 0xffffffffffffffffn, true);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.PONG, p);
    }
    case 'auth_result': {
      const p = new Uint8Array(8);
      const dv = new DataView(p.buffer);
      dv.setUint8(0, msg.payload.status);
      dv.setUint8(1, msg.payload.protocolVersion);
      dv.setUint16(2, msg.payload.reserved, true);
      dv.setUint32(4, msg.payload.sessionTtlS >>> 0, true);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.AUTH_RESULT, p);
    }
    case 'auth_challenge': {
      const p = new Uint8Array(16);
      const dv = new DataView(p.buffer);
      dv.setBigUint64(0, msg.payload.serverChallenge & 0xffffffffffffffffn, true);
      dv.setUint32(8, msg.payload.sessionTtlS >>> 0, true);
      dv.setUint8(12, msg.payload.protocolVersion);
      dv.setUint8(13, msg.payload.authMode);
      dv.setUint16(14, msg.payload.reserved, true);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.AUTH_CHALLENGE, p);
    }
    case 'debug_telem': {
      const p = new Uint8Array(16);
      const dv = new DataView(p.buffer);
      dv.setUint32(0, msg.payload.freeHeap >>> 0, true);
      dv.setUint16(4, msg.payload.maxStepJitterUs, true);
      dv.setInt16(6, msg.payload.chipTempX10C, true);
      dv.setUint8(8, msg.payload.coilPhaseXy & 0xff);
      dv.setUint8(9, msg.payload.coilPhaseZ & 0x0f);
      dv.setUint8(10, msg.payload.queueHighWater & 0xff);
      dv.setInt8(11, msg.payload.rssiDbm);
      dv.setUint8(12, msg.payload.buttonMask & 0xff);
      dv.setUint8(13, msg.payload.debugFlags & 0xff);
      dv.setUint16(14, msg.payload.calStepSeq, true);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.DEBUG_TELEM, p);
    }
    case 'pair_result': {
      const p = new Uint8Array(24);
      const dv = new DataView(p.buffer);
      dv.setUint8(0, msg.payload.status);
      dv.setUint8(1, msg.payload.protocolVersion);
      dv.setUint16(2, msg.payload.reserved, true);
      dv.setUint32(4, msg.payload.sessionTtlS >>> 0, true);
      p.set(msg.payload.ownerSecret.subarray(0, PROTO.AUTH_SECRET_SIZE), 8);
      return encodeFrame(PROTO.MAGIC_UP, MsgType.PAIR_RESULT, p);
    }
  }
}

export function decodeDownstreamFrame(
  frame: PlotterFrame
): { ok: true; msg: DownstreamMessage } | { ok: false; unsupported?: true; error: number } {
  const b = frame.payload;
  const dv = new DataView(b.buffer, b.byteOffset, b.byteLength);
  switch (frame.msgType) {
    case MsgType.MOTION:
      if (b.length !== 14) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'motion',
          payload: {
            seqId: dv.getUint32(0, true),
            cmd: dv.getUint8(4),
            flags: dv.getUint8(5),
            targetX: dv.getInt16(6, true),
            targetY: dv.getInt16(8, true),
            targetZ: dv.getInt16(10, true),
            stepDelayUs: dv.getUint16(12, true)
          }
        }
      };
    case MsgType.ARC:
      if (b.length !== 20) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'arc',
          payload: {
            seqId: dv.getUint32(0, true),
            flags: dv.getUint8(4),
            reserved: dv.getUint8(5),
            endX: dv.getInt16(6, true),
            endY: dv.getInt16(8, true),
            endZ: dv.getInt16(10, true),
            centerDx: dv.getInt16(12, true),
            centerDy: dv.getInt16(14, true),
            stepDelayUs: dv.getUint16(16, true),
            maxChordErr: dv.getUint16(18, true)
          }
        }
      };
    case MsgType.JOG:
      if (b.length !== 8) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'jog',
          payload: {
            stepDelta: dv.getInt32(0, true),
            stepDelayUs: dv.getUint16(4, true),
            axis: dv.getUint8(6),
            flags: dv.getUint8(7)
          }
        }
      };
    case MsgType.SYSTEM:
      if (b.length !== 2) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return { ok: true, msg: { kind: 'system', payload: { action: dv.getUint8(0), param: dv.getUint8(1) } } };
    case MsgType.CONFIG_GET:
      if (b.length !== 0) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return { ok: true, msg: { kind: 'config_get' } };
    case MsgType.CONFIG_SET:
      if (b.length !== 36) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return { ok: true, msg: { kind: 'config_set', payload: readConfig(dv, 0) } };
    case MsgType.PING:
      if (b.length !== 12) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return { ok: true, msg: { kind: 'ping', payload: { pingId: dv.getUint32(0, true), clientTimeMs: dv.getBigUint64(4, true) } } };
    case MsgType.AUTH_HANDSHAKE:
      if (b.length !== 36) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return { ok: true, msg: { kind: 'auth_handshake', payload: { clientNonce: dv.getUint32(0, true), hmacSha256: b.slice(4, 36) } } };
    case MsgType.WIFI_CONFIG:
      if (b.length !== 100) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'wifi_config',
          payload: {
            wifiMode: dv.getUint8(0),
            flags: dv.getUint8(1),
            ssid: readCString(b, 2, PROTO.SSID_BYTES),
            password: readCString(b, 35, PROTO.PASSWORD_BYTES)
          }
        }
      };
    case MsgType.PAIR_REQUEST:
      if (b.length !== 4) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'pair_request',
          payload: {
            protocolVersion: dv.getUint8(0),
            flags: dv.getUint8(1),
            reserved: dv.getUint16(2, true)
          }
        }
      };
    default:
      return { ok: false, unsupported: true, error: ErrorCode.UNSUPPORTED_MSG };
  }
}

export function decodeUpstreamFrame(
  frame: PlotterFrame
): { ok: true; msg: UpstreamMessage } | { ok: false; unsupported?: true; error: number } {
  const b = frame.payload;
  const dv = new DataView(b.buffer, b.byteOffset, b.byteLength);
  switch (frame.msgType) {
    case MsgType.TELEMETRY:
      if (b.length !== 16) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'telemetry',
          payload: {
            lastAckSeq: dv.getUint32(0, true),
            currentX: dv.getInt16(4, true),
            currentY: dv.getInt16(6, true),
            currentZ: dv.getInt16(8, true),
            freeSlots: dv.getUint8(10),
            state: dv.getUint8(11),
            errorCode: dv.getUint8(12),
            statusFlags: dv.getUint8(13),
            activeDelayUs: dv.getUint16(14, true)
          }
        }
      };
    case MsgType.CMD_ACK:
      if (b.length !== 8) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'cmd_ack',
          payload: {
            refSeqId: dv.getUint32(0, true),
            ackedMsgType: dv.getUint8(4),
            errorCode: dv.getUint8(5),
            freeSlots: dv.getUint8(6),
            state: dv.getUint8(7)
          }
        }
      };
    case MsgType.CONFIG_REPORT:
      if (b.length !== 52) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'config_report',
          payload: {
            protocolVersion: dv.getUint8(0),
            ringBufferCapacity: dv.getUint8(1),
            featureFlags: dv.getUint16(2, true),
            fwVersion: dv.getUint32(4, true),
            bootId: dv.getUint32(8, true),
            config: readConfig(dv, 12),
            reportFlags: dv.getUint8(48)
          }
        }
      };
    case MsgType.PONG:
      if (b.length !== 20) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'pong',
          payload: {
            pingId: dv.getUint32(0, true),
            clientTimeMs: dv.getBigUint64(4, true),
            serverUptimeMs: dv.getBigUint64(12, true)
          }
        }
      };
    case MsgType.AUTH_RESULT:
      if (b.length !== 8) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'auth_result',
          payload: {
            status: dv.getUint8(0),
            protocolVersion: dv.getUint8(1),
            reserved: dv.getUint16(2, true),
            sessionTtlS: dv.getUint32(4, true)
          }
        }
      };
    case MsgType.AUTH_CHALLENGE:
      if (b.length !== 16) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'auth_challenge',
          payload: {
            serverChallenge: dv.getBigUint64(0, true),
            sessionTtlS: dv.getUint32(8, true),
            protocolVersion: dv.getUint8(12),
            authMode: dv.getUint8(13),
            reserved: dv.getUint16(14, true)
          }
        }
      };
    case MsgType.DEBUG_TELEM:
      if (b.length !== 16) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'debug_telem',
          payload: {
            freeHeap: dv.getUint32(0, true),
            maxStepJitterUs: dv.getUint16(4, true),
            chipTempX10C: dv.getInt16(6, true),
            coilPhaseXy: dv.getUint8(8),
            coilPhaseZ: dv.getUint8(9) & 0x0f,
            queueHighWater: dv.getUint8(10),
            rssiDbm: dv.getInt8(11),
            buttonMask: dv.getUint8(12),
            debugFlags: dv.getUint8(13),
            calStepSeq: dv.getUint16(14, true)
          }
        }
      };
    case MsgType.PAIR_RESULT:
      if (b.length !== 24) return { ok: false, error: ErrorCode.INVALID_FRAME };
      return {
        ok: true,
        msg: {
          kind: 'pair_result',
          payload: {
            status: dv.getUint8(0),
            protocolVersion: dv.getUint8(1),
            reserved: dv.getUint16(2, true),
            sessionTtlS: dv.getUint32(4, true),
            ownerSecret: b.slice(8, 24)
          }
        }
      };
    default:
      return { ok: false, unsupported: true, error: ErrorCode.UNSUPPORTED_MSG };
  }
}

export function summarizeDownstream(msg: DownstreamMessage): string {
  switch (msg.kind) {
    case 'motion': return `MOTION #${msg.payload.seqId} cmd=${msg.payload.cmd} (${msg.payload.targetX / 100},${msg.payload.targetY / 100},${msg.payload.targetZ / 100})`;
    case 'arc': return `ARC #${msg.payload.seqId}`;
    case 'jog': return `JOG axis=${msg.payload.axis} delta=${msg.payload.stepDelta}`;
    case 'system': return `SYS action=0x${msg.payload.action.toString(16)} p=${msg.payload.param}`;
    case 'config_get': return 'CONFIG_GET';
    case 'config_set': return 'CONFIG_SET';
    case 'ping': return `PING #${msg.payload.pingId}`;
    case 'auth_handshake': return `AUTH_HANDSHAKE nonce=0x${msg.payload.clientNonce.toString(16)}`;
    case 'wifi_config': return `WIFI_CONFIG mode=${msg.payload.wifiMode} ssid=${msg.payload.ssid}`;
    case 'pair_request': return `PAIR_REQUEST v${msg.payload.protocolVersion}`;
  }
}

export function summarizeUpstream(msg: UpstreamMessage): string {
  switch (msg.kind) {
    case 'telemetry': {
      const t = msg.payload;
      return `TELEM ${STATE_NAMES[t.state] ?? t.state} seq=${t.lastAckSeq} free=${t.freeSlots} (${(t.currentX / 100).toFixed(1)},${(t.currentY / 100).toFixed(1)},${(t.currentZ / 100).toFixed(1)})`;
    }
    case 'cmd_ack': {
      const a = msg.payload;
      return `ACK 0x${a.ackedMsgType.toString(16)} ${ERROR_NAMES[a.errorCode] ?? a.errorCode}`;
    }
    case 'config_report': return `CFG_REPORT v${msg.payload.protocolVersion} boot=0x${msg.payload.bootId.toString(16)}`;
    case 'pong': return `PONG #${msg.payload.pingId}`;
    case 'auth_result': return `AUTH_RESULT status=${msg.payload.status}`;
    case 'auth_challenge': return `AUTH_CHALLENGE v${msg.payload.protocolVersion} mode=${msg.payload.authMode}`;
    case 'debug_telem': return `DBG heap=${msg.payload.freeHeap} jitter=${msg.payload.maxStepJitterUs}us q=${msg.payload.queueHighWater}`;
    case 'pair_result': return `PAIR_RESULT status=${msg.payload.status}`;
  }
}