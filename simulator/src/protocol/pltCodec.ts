import { PROTO } from './constants.ts';
import { decodeBatch, encodeBatch } from './frameCodec.ts';
import type { PlotterFrame, PltFile, PltFileHeader } from './types.ts';

const MAGIC = new Uint8Array([0x50, 0x4c, 0x54, 0x31]);

export function isValidPltFilename(name: string): boolean {
  if (name.length < 5 || name.length > 30) return false;
  if (name.startsWith('_') || !name.endsWith('.plt') || name.includes('..')) return false;
  return /^[A-Za-z0-9_.-]+$/.test(name);
}

export function encodePlt(frames: PlotterFrame[], boundsX: number, boundsY: number, flags = 0): Uint8Array {
  const header = new Uint8Array(PROTO.FILE_HEADER_SIZE);
  header.set(MAGIC, 0);
  const dv = new DataView(header.buffer);
  dv.setUint8(4, PROTO.VERSION);
  dv.setUint8(5, flags & 0xff);
  dv.setUint16(6, 0, true);
  dv.setUint32(8, frames.length, true);
  dv.setUint16(12, boundsX & 0xffff, true);
  dv.setUint16(14, boundsY & 0xffff, true);
  if (frames.length === 0) return header;
  const body = encodeBatch(frames);
  const out = new Uint8Array(header.length + body.length);
  out.set(header, 0);
  out.set(body, header.length);
  return out;
}

export function decodePltHeader(bytes: Uint8Array): PltFileHeader | null {
  if (bytes.length < PROTO.FILE_HEADER_SIZE) return null;
  for (let i = 0; i < 4; i++) {
    if (bytes[i] !== MAGIC[i]) return null;
  }
  const dv = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const version = dv.getUint8(4);
  if (version !== PROTO.VERSION) return null;
  return {
    protocolVersion: version,
    flags: dv.getUint8(5),
    reserved: dv.getUint16(6, true),
    packetCount: dv.getUint32(8, true),
    boundsX: dv.getUint16(12, true),
    boundsY: dv.getUint16(14, true)
  };
}

export function decodePlt(bytes: Uint8Array): { ok: true; file: PltFile } | { ok: false; error: string } {
  const header = decodePltHeader(bytes);
  if (!header) return { ok: false, error: 'bad_header' };
  const frames =
    bytes.length === PROTO.FILE_HEADER_SIZE
      ? []
      : (() => {
          const res = decodeBatch(bytes.subarray(PROTO.FILE_HEADER_SIZE), PROTO.MAGIC_DOWN);
          return res.ok ? res.frames : null;
        })();
  if (!frames) return { ok: false, error: 'corrupt_frame' };
  if (frames.length !== header.packetCount) return { ok: false, error: 'packet_count_mismatch' };
  return { ok: true, file: { header, frames } };
}