import { ErrorCode, PROTO } from './constants.ts';
import { crc8 } from './crc8.ts';
import type { PlotterFrame } from './types.ts';

export function encodeFrame(magic: number, msgType: number, payload: Uint8Array = new Uint8Array(0)): Uint8Array {
  if (payload.length > PROTO.MAX_PAYLOAD) {
    throw new Error('payload_too_large');
  }
  const out = new Uint8Array(PROTO.OVERHEAD + payload.length);
  out[0] = magic & 0xff;
  out[1] = (magic >>> 8) & 0xff;
  out[2] = msgType & 0xff;
  out[3] = payload.length & 0xff;
  if (payload.length > 0) out.set(payload, PROTO.HEADER_SIZE);
  out[out.length - 1] = crc8(out, 0, out.length - 1);
  return out;
}

export function encodeBatch(frames: PlotterFrame[]): Uint8Array {
  const parts = frames.map((f) => encodeFrame(f.magic, f.msgType, f.payload));
  const total = parts.reduce((acc, p) => acc + p.length, 0);
  const out = new Uint8Array(total);
  let cursor = 0;
  for (const p of parts) {
    out.set(p, cursor);
    cursor += p.length;
  }
  return out;
}

export function decodeSingleFrame(
  bytes: Uint8Array,
  expectedMagic: number,
  offset = 0
): { ok: true; frame: PlotterFrame; consumed: number } | { ok: false; error: number } {
  const remaining = bytes.length - offset;
  if (remaining < PROTO.OVERHEAD) return { ok: false, error: ErrorCode.INVALID_FRAME };
  const magic = bytes[offset] | (bytes[offset + 1] << 8);
  if (magic !== expectedMagic) return { ok: false, error: ErrorCode.INVALID_FRAME };
  const msgType = bytes[offset + 2];
  const len = bytes[offset + 3];
  const frameLen = PROTO.OVERHEAD + len;
  if (len > PROTO.MAX_PAYLOAD || remaining < frameLen) {
    return { ok: false, error: ErrorCode.INVALID_FRAME };
  }
  const expected = crc8(bytes, offset, frameLen - 1);
  if (expected !== bytes[offset + frameLen - 1]) {
    return { ok: false, error: ErrorCode.INVALID_CHECKSUM };
  }
  return {
    ok: true,
    frame: {
      magic,
      msgType,
      payload: len === 0 ? new Uint8Array(0) : bytes.slice(offset + PROTO.HEADER_SIZE, offset + PROTO.HEADER_SIZE + len)
    },
    consumed: frameLen
  };
}

export function decodeBatch(
  bytes: Uint8Array,
  expectedMagic: number
): { ok: true; frames: PlotterFrame[] } | { ok: false; error: number; offset: number } {
  if (bytes.length === 0) return { ok: false, error: ErrorCode.INVALID_FRAME, offset: 0 };
  const frames: PlotterFrame[] = [];
  let offset = 0;
  while (offset < bytes.length) {
    const res = decodeSingleFrame(bytes, expectedMagic, offset);
    if (!res.ok) return { ok: false, error: res.error, offset };
    frames.push(res.frame);
    offset += res.consumed;
  }
  return { ok: true, frames };
}