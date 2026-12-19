import { describe, expect, it } from 'vitest';
import { computeHmac, parseHexSecret } from './auth.ts';
import { MotionCmd, PROTO, SystemAction } from './constants.ts';
import { crc8, toHexUpper } from './crc8.ts';
import { decodeSingleFrame } from './frameCodec.ts';
import { decodeDownstreamFrame, encodeDownstream } from './messageCodec.ts';
import { decodePlt, encodePlt, isValidPltFilename } from './pltCodec.ts';
import { formatPairingQr } from './qr.ts';

describe('v1.1 golden vectors', () => {
  it('matches CRC-8 vectors 1-3', () => {
    expect(crc8(new TextEncoder().encode('123456789'))).toBe(0xf4);
    expect(toHexUpper(encodeDownstream({ kind: 'config_get' }))).toBe('55AA05003C');
    expect(toHexUpper(encodeDownstream({ kind: 'system', payload: { action: SystemAction.EMERGENCY_STOP, param: 0 } }))).toBe('55AA0402050084');
  });

  it('matches HMAC-SHA256 vector 4', () => {
    const secret = parseHexSecret('00112233445566778899AABBCCDDEEFF')!;
    const mac = computeHmac(secret, 0x0102030405060708n, 0x11223344);
    expect(toHexUpper(mac)).toBe('DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D');
  });

  it('round-trips motion and plt and qr', () => {
    const raw = encodeDownstream({
      kind: 'motion',
      payload: { seqId: 7, cmd: MotionCmd.LINEAR_MOVE, flags: 2, targetX: 2500, targetY: 5000, targetZ: 0, stepDelayUs: 1500 }
    });
    const f = decodeSingleFrame(raw, PROTO.MAGIC_DOWN);
    expect(f.ok).toBe(true);
    if (!f.ok) return;
    const m = decodeDownstreamFrame(f.frame);
    expect(m.ok && m.msg.kind === 'motion' && m.msg.payload.targetX === 2500).toBe(true);
    const plt = encodePlt([f.frame], 2500, 5000);
    const dec = decodePlt(plt);
    expect(dec.ok && dec.file.frames.length === 1).toBe(true);
    expect(isValidPltFilename('test_1.plt')).toBe(true);
    expect(isValidPltFilename('../bad.plt')).toBe(false);
    expect(formatPairingQr('192.168.1.5', 8080, parseHexSecret('00112233445566778899AABBCCDDEEFF')!))
      .toBe('PLT1|192.168.1.5|8080|00112233445566778899AABBCCDDEEFF');
  });
});