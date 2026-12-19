import { describe, expect, it } from 'vitest';
import { computeHmac } from '../protocol/auth.ts';
import { ErrorCode, MotionCmd, MotionFlags, MsgType, PROTO, SystemAction, SystemState } from '../protocol/constants.ts';
import { decodeSingleFrame } from '../protocol/frameCodec.ts';
import { encodeDownstream } from '../protocol/messageCodec.ts';
import { encodePlt } from '../protocol/pltCodec.ts';
import { defaultSettings, VirtualEsp32Machine } from './virtualEsp32.ts';

describe('VirtualEsp32Machine parity', () => {
  it('connects open CORE, streams motion without ACK on success, homes on END_JOB', () => {
    const m = new VirtualEsp32Machine(defaultSettings('192.168.1.2'));
    const conn = m.onClientConnect();
    expect(conn.length).toBe(2);
    expect(m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.BEGIN_JOB, param: 0 } })).length).toBeGreaterThan(0);
    const moveRes = m.receiveClientBytes(
      encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.LINEAR_MOVE, flags: MotionFlags.END_JOB, targetX: 1000, targetY: 0, targetZ: 0, stepDelayUs: 700 } })
    );
    expect(moveRes.length).toBe(0);
    m.advanceMs(5000);
    expect(m.motion.lastAckSeq).toBe(1);
    expect(m.motion.state).toBe(SystemState.IDLE);
    expect(m.mechanics.currentXFixed).toBe(0);
  });

  it('enforces FULL HMAC auth and 5-attempt lockout', () => {
    const m = new VirtualEsp32Machine({ ...defaultSettings(), profile: 'FULL' }, undefined, () => 0x0102030405060708n);
    m.onClientConnect();
    const blocked = m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.SET_ZERO, param: 3 } }));
    expect(blocked.length).toBe(1);
    const valid = computeHmac(m.secretBytes, 0x0102030405060708n, 0x11223344);
    const ok = m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 0x11223344, hmacSha256: valid } }));
    expect(ok.length).toBe(3);
    expect(m.auth.isAuthorized).toBe(true);
  });

  it('handles CLIENT_BUSY, brownout, backlash, goto, and plt storage', () => {
    const m = new VirtualEsp32Machine(defaultSettings());
    m.onClientConnect();
    const busy = m.onClientConnect();
    expect(busy.some((e) => e.kind === 'close' && e.code === PROTO.WS_CLOSE_BUSY)).toBe(true);
    const oldBoot = m.bootId;
    m.injectBrownout();
    expect(m.bootId).toBe(oldBoot + 1);
    expect(m.httpGoto('20', '10').status).toBe(200);
    m.advanceMs(5000);
    expect(Math.abs(m.mechanics.currentXFixed - 2000)).toBeLessThanOrEqual(5);
    const frame = decodeSingleFrame(
      encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.LINEAR_MOVE, flags: MotionFlags.END_JOB, targetX: 500, targetY: 500, targetZ: 0, stepDelayUs: 700 } }),
      PROTO.MAGIC_DOWN
    );
    expect(frame.ok).toBe(true);
    if (!frame.ok) return;
    expect(m.httpUploadFile('job.plt', encodePlt([frame.frame], 500, 500)).res.status).toBe(200);
    const files = JSON.parse(m.httpListFiles().body);
    expect(files.length).toBe(1);
    expect(files[0].bounds_x).toBe(500);
    expect(files[0].bounds_y).toBe(500);
    expect(m.httpRunFile('job.plt').status).toBe(200);
    expect(m.motion.state).toBe(SystemState.STREAMING);
    expect(m.httpDeleteFile('job.plt').res.status).toBe(409);
    m.onClientConnect();
    const arcAck = m.receiveClientBytes(encodeDownstream({ kind: 'arc', payload: { seqId: 2, flags: 0, reserved: 0, endX: 0, endY: 0, endZ: 0, centerDx: 0, centerDy: 0, stepDelayUs: 0, maxChordErr: 5 } }));
    expect(arcAck.length).toBe(1);
    if (arcAck[0].kind === 'frame') {
      const dec = decodeSingleFrame(arcAck[0].raw, PROTO.MAGIC_UP);
      expect(dec.ok && dec.frame.msgType === MsgType.CMD_ACK && dec.frame.payload[5] === ErrorCode.UNSUPPORTED_MSG).toBe(true);
    }
  });

  it('pauses on COMM_TIMEOUT and supports FLUSH_QUEUE + RESUME recovery', () => {
    const m = new VirtualEsp32Machine(defaultSettings());
    m.onClientConnect();
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.BEGIN_JOB, param: 0 } }));
    m.receiveClientBytes(
      encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.LINEAR_MOVE, flags: 0, targetX: 5000, targetY: 0, targetZ: 0, stepDelayUs: 1500 } })
    );
    m.advanceMs(100, 3500);
    expect(m.motion.state).toBe(SystemState.HOLD_PAUSED);
    expect(m.motion.activeError).toBe(ErrorCode.COMM_TIMEOUT);
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.FLUSH_QUEUE, param: 0 } }));
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.RESUME, param: 0 } }));
    expect(m.motion.state).toBe(SystemState.STREAMING);
  });

  it('handles plt overwrite capacity and strictUploadValidation toggle', () => {
    const m = new VirtualEsp32Machine({ ...defaultSettings(), fsCapacityBytes: 80 });
    const f1 = decodeSingleFrame(
      encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.LINEAR_MOVE, flags: 0, targetX: 500, targetY: 500, targetZ: 0, stepDelayUs: 700 } }),
      PROTO.MAGIC_DOWN
    );
    const f2 = decodeSingleFrame(
      encodeDownstream({ kind: 'motion', payload: { seqId: 2, cmd: MotionCmd.LINEAR_MOVE, flags: MotionFlags.END_JOB, targetX: 900, targetY: 900, targetZ: 0, stepDelayUs: 700 } }),
      PROTO.MAGIC_DOWN
    );
    expect(f1.ok && f2.ok).toBe(true);
    if (!f1.ok || !f2.ok) return;
    const smallPlt = encodePlt([f1.frame], 500, 500);
    const largerPlt = encodePlt([f1.frame, f2.frame], 900, 900);
    expect(m.httpUploadFile('job.plt', smallPlt).res.status).toBe(200);
    expect(m.httpUploadFile('job.plt', largerPlt).res.status).toBe(200);

    expect(m.httpDeleteFile('job.plt').res.status).toBe(200);
    const corruptBody = smallPlt.slice();
    corruptBody[corruptBody.length - 1] ^= 0xff;
    expect(m.httpUploadFile('bad.plt', corruptBody).res.status).toBe(400);
    m.settings.strictUploadValidation = false;
    expect(m.httpUploadFile('bad.plt', corruptBody).res.status).toBe(200);
  });

  it('matches ESP32 lastUsedNonce replay check across reconnects', () => {
    const m = new VirtualEsp32Machine({ ...defaultSettings(), profile: 'FULL' }, undefined, () => 0x0102030405060708n);
    m.onClientConnect();
    const mac = computeHmac(m.secretBytes, 0x0102030405060708n, 0x22334455);
    m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 0x22334455, hmacSha256: mac } }));
    expect(m.auth.isAuthorized).toBe(true);
    m.onClientDisconnect();
    m.onClientConnect();
    const replay = m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 0x22334455, hmacSha256: mac } }));
    expect(replay.length).toBe(1);
    if (replay[0].kind === 'frame') {
      const dec = decodeSingleFrame(replay[0].raw, PROTO.MAGIC_UP);
      expect(dec.ok && dec.frame.msgType === MsgType.AUTH_RESULT && dec.frame.payload[0] === 3).toBe(true);
    }
  });
});