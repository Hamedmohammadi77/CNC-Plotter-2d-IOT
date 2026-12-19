import { createHmac, timingSafeEqual } from 'node:crypto';
import type { AuthHandshakePayload } from './types.ts';

export const SECRET_BYTES_LEN = 16;
export const SECRET_HEX_LEN = 32;

export function parseHexSecret(hex: string): Uint8Array | null {
  const clean = hex.trim();
  if (clean.length !== SECRET_HEX_LEN || !/^[0-9a-fA-F]{32}$/.test(clean)) return null;
  const out = new Uint8Array(SECRET_BYTES_LEN);
  for (let i = 0; i < SECRET_BYTES_LEN; i++) {
    out[i] = parseInt(clean.slice(i * 2, i * 2 + 2), 16);
  }
  return out;
}

export function constantTimeHexSecretEquals(provided: string | undefined, expected: Uint8Array): boolean {
  if (!provided || expected.length !== SECRET_BYTES_LEN) return false;
  const parsed = parseHexSecret(provided);
  if (!parsed) return false;
  return timingSafeEqual(parsed, expected);
}

export function computeHmac(secret: Uint8Array, serverChallenge: bigint, clientNonce: number): Uint8Array {
  const msg = new Uint8Array(12);
  const dv = new DataView(msg.buffer);
  dv.setBigUint64(0, serverChallenge & 0xffffffffffffffffn, true);
  dv.setUint32(8, clientNonce >>> 0, true);
  return new Uint8Array(createHmac('sha256', secret).update(msg).digest());
}

export function verifyHandshake(
  secret: Uint8Array,
  serverChallenge: bigint,
  payload: AuthHandshakePayload
): boolean {
  if (secret.length !== SECRET_BYTES_LEN || payload.hmacSha256.length !== 32) return false;
  const expected = computeHmac(secret, serverChallenge, payload.clientNonce);
  return timingSafeEqual(expected, payload.hmacSha256);
}