import { toHexUpper } from './crc8.ts';

export function formatPairingQr(host: string, port: number, secret: Uint8Array): string {
  return `PLT1|${host}|${port}|${toHexUpper(secret)}`;
}