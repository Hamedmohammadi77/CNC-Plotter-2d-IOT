import { parseHexSecret } from './auth.ts';
import { toHexUpper } from './crc8.ts';

export type CalCorner = 'TL' | 'TR' | 'BL' | 'BR';

export function formatPairingQr(host: string, port: number, secret: Uint8Array): string {
  return `PLT1|${host}|${port}|${toHexUpper(secret)}`;
}

export function parsePairingQr(raw: string): { host: string; port: number; secretHex: string; secretBytes: Uint8Array } | null {
  const parts = raw.trim().split('|');
  if (parts.length !== 4 || parts[0] !== 'PLT1') return null;
  const host = parts[1].trim();
  if (!host || /[\s/?#]/.test(host)) return null;
  const port = Number(parts[2]);
  if (!Number.isInteger(port) || port < 1 || port > 65535) return null;
  const secretBytes = parseHexSecret(parts[3]);
  if (!secretBytes) return null;
  return { host, port, secretHex: toHexUpper(secretBytes), secretBytes };
}

export function formatCalibrationQr(corner: CalCorner, spanWidthMm: number, spanHeightMm: number): string {
  return `CAL|${corner}|${Math.round(spanWidthMm)}x${Math.round(spanHeightMm)}`;
}

export function parseCalibrationQr(raw: string): { corner: CalCorner; spanWidthMm: number; spanHeightMm: number } | null {
  const parts = raw.trim().split('|');
  if (parts.length !== 3 || parts[0] !== 'CAL') return null;
  const corner = parts[1].trim().toUpperCase();
  if (corner !== 'TL' && corner !== 'TR' && corner !== 'BL' && corner !== 'BR') return null;
  const dims = parts[2].trim().toLowerCase().split('x');
  if (dims.length !== 2) return null;
  const w = Number(dims[0]);
  const h = Number(dims[1]);
  if (!Number.isInteger(w) || !Number.isInteger(h) || w < 10 || w > 1000 || h < 10 || h > 1000) return null;
  return { corner, spanWidthMm: w, spanHeightMm: h };
}