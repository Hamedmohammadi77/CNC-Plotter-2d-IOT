import { describe, expect, it } from 'vitest';
import { computeHmac, parseHexSecret } from './auth.ts';
import { MotionCmd, PROTO, SystemAction } from './constants.ts';
import { crc8, toHexUpper } from './crc8.ts';
import { decodeSingleFrame } from './frameCodec.ts';
import { decodeDownstreamFrame, decodeUpstreamFrame, encodeDownstream, encodeUpstream } from './messageCodec.ts';
import { decodePlt, encodePlt, isValidPltFilename } from './pltCodec.ts';
import { formatCalibrationQr, formatPairingQr, parseCalibrationQr, parsePairingQr } from './qr.ts';
import { hmacSha256 } from '../web/utils/browserCrypto.ts';

describe('v2 golden vectors and codecs', () => {
  it('matches CRC-8 vectors 1-5', () => {
    expect(crc8(new TextEncoder().encode('123456789'))).toBe(0xf4);
    expect(toHexUpper(encodeDownstream({ kind: 'config_get' }))).toBe('55AA05003C');
    expect(toHexUpper(encodeDownstream({ kind: 'system', payload: { action: SystemAction.EMERGENCY_STOP, param: 0 } }))).toBe('55AA0402050084');
    expect(toHexUpper(encodeDownstream({ kind: 'pair_request', payload: { protocolVersion: 2, flags: 0, reserved: 0 } }))).toBe('55AA0A040200000072');
    expect(toHexUpper(encodeDownstream({ kind: 'system', payload: { action: SystemAction.RESET_PAIRING, param: 0 } }))).toBe('55AA04020E0013');
  });

  it('matches HMAC-SHA256 vector', () => {
    const secret = parseHexSecret('00112233445566778899AABBCCDDEEFF')!;
    const mac = computeHmac(secret, 0x0102030405060708n, 0x11223344);
    expect(toHexUpper(mac)).toBe('DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D');
    const msg = new Uint8Array(12); const dv = new DataView(msg.buffer); dv.setBigUint64(0, 0x0102030405060708n, true); dv.setUint32(8, 0x11223344, true);
    expect(toHexUpper(hmacSha256(secret, msg))).toBe('DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D');
  });

  it('round-trips v2 motion, debug_telem, pair_result, plt, and separated QRs', () => {
    const raw = encodeDownstream({
      kind: 'motion',
      payload: { seqId: 7, cmd: MotionCmd.LINEAR_MOVE, flags: 2, targetX: 2500, targetY: 5000, targetZ: 0, stepDelayUs: 1500 }
    });
    const f = decodeSingleFrame(raw, PROTO.MAGIC_DOWN);
    expect(f.ok).toBe(true);
    if (!f.ok) return;
    const m = decodeDownstreamFrame(f.frame);
    expect(m.ok && m.msg.kind === 'motion' && m.msg.payload.targetX === 2500).toBe(true);

    const dbgRaw = encodeUpstream({
      kind: 'debug_telem',
      payload: { freeHeap: 245760, maxStepJitterUs: 14, chipTempX10C: 395, coilPhaseXy: 0x63, coilPhaseZ: 1, queueHighWater: 12, rssiDbm: -55, buttonMask: 2, debugFlags: 7, calStepSeq: 4 }
    });
    expect(dbgRaw.length).toBe(21);
    const df = decodeSingleFrame(dbgRaw, PROTO.MAGIC_UP);
    expect(df.ok).toBe(true);
    if (df.ok) {
      const dm = decodeUpstreamFrame(df.frame);
      expect(dm.ok && dm.msg.kind === 'debug_telem' && dm.msg.payload.calStepSeq === 4).toBe(true);
    }

    const plt = encodePlt([f.frame], 2500, 5000);
    const dec = decodePlt(plt);
    expect(dec.ok && dec.file.header.protocolVersion === 2 && dec.file.frames.length === 1).toBe(true);
    expect(isValidPltFilename('test_1.plt')).toBe(true);
    expect(isValidPltFilename('_hidden.plt')).toBe(false);
    expect(isValidPltFilename('../bad.plt')).toBe(false);
    expect(isValidPltFilename('a'.repeat(28) + '.plt')).toBe(false);

    const pairQr = formatPairingQr('192.168.1.5', 8080, parseHexSecret('00112233445566778899AABBCCDDEEFF')!);
    expect(pairQr).toBe('PLT1|192.168.1.5|8080|00112233445566778899AABBCCDDEEFF');
    expect(parsePairingQr(pairQr)?.port).toBe(8080);
    const calQr = formatCalibrationQr('TL', 120, 120);
    expect(calQr).toBe('CAL|TL|120x120');
    expect(parseCalibrationQr(calQr)?.corner).toBe('TL');
    expect(parsePairingQr(calQr)).toBeNull();
    expect(parseCalibrationQr(pairQr)).toBeNull();
  });
});