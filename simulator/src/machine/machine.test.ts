import { describe, expect, it } from 'vitest';
import { computeHmac, parseHexSecret } from '../protocol/auth.ts';
import {
  AuthMode,
  AuthStatus,
  CalProbeMode,
  ErrorCode,
  MotionCmd,
  MotionFlags,
  MsgType,
  PROTO,
  PairStatus,
  SystemAction,
  SystemState
} from '../protocol/constants.ts';
import { decodeSingleFrame } from '../protocol/frameCodec.ts';
import { decodeDownstreamFrame, decodeUpstreamFrame, encodeDownstream } from '../protocol/messageCodec.ts';
import { encodePlt } from '../protocol/pltCodec.ts';
import { corsHeadersForOrigin } from '../server/esp32Server.ts';
import { isAllowedMonitorOrigin } from '../server/monitorHub.ts';
import { defaultSettings, VirtualEsp32Machine } from './virtualEsp32.ts';

describe('VirtualEsp32Machine v2 parity', () => {
  it('connects open CORE, streams motion without ACK on success, homes on END_JOB', () => {
    const m = new VirtualEsp32Machine({ ...defaultSettings('192.168.1.2'), profile: 'CORE' });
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

  it('boots FULL unpaired in TOFU mode, pairs once, rejects non-owners, and resets pairing', () => {
    const fixedSecret = parseHexSecret('00112233445566778899AABBCCDDEEFF')!;
    const m = new VirtualEsp32Machine(defaultSettings(), undefined, () => 0x0102030405060708n, () => fixedSecret);
    const preInfo = JSON.parse(m.httpGetInfo().body);
    expect(preInfo.protocol_version).toBe(2);
    expect(preInfo.paired).toBe(false);
    expect(preInfo.free_heap).toBeUndefined();

    const chEv = m.onClientConnect();
    expect(chEv.length).toBe(1);
    if (chEv[0].kind === 'frame') {
      const dec = decodeSingleFrame(chEv[0].raw, PROTO.MAGIC_UP);
      expect(dec.ok).toBe(true);
      if (dec.ok) {
        const up = decodeUpstreamFrame(dec.frame);
        expect(up.ok && up.msg.kind === 'auth_challenge' && up.msg.payload.authMode === AuthMode.TOFU_UNPAIRED).toBe(true);
      }
    }

    const blocked = m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.SET_ZERO, param: 3 } }));
    expect(blocked.length).toBe(1);
    if (blocked[0].kind === 'frame') {
      const d = decodeSingleFrame(blocked[0].raw, PROTO.MAGIC_UP);
      expect(d.ok && d.frame.payload[5] === ErrorCode.UNPAIRED).toBe(true);
    }

    const unauthEstop = m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.EMERGENCY_STOP, param: 0 } }));
    expect(unauthEstop.length).toBe(2);
    expect(m.motion.state).toBe(SystemState.ESTOP_LATCH);
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.CLEAR_ERROR, param: 0 } }));
    expect(m.motion.state).toBe(SystemState.ESTOP_LATCH);

    const pairRes = m.receiveClientBytes(encodeDownstream({ kind: 'pair_request', payload: { protocolVersion: 2, flags: 0, reserved: 0 } }));
    expect(pairRes.length).toBe(3);
    expect(m.isPaired).toBe(true);
    expect(m.auth.isAuthorized).toBe(true);

    m.onClientDisconnect();
    m.onClientConnect();
    const secondPair = m.receiveClientBytes(encodeDownstream({ kind: 'pair_request', payload: { protocolVersion: 2, flags: 0, reserved: 0 } }));
    if (secondPair[0].kind === 'frame') {
      const dec = decodeSingleFrame(secondPair[0].raw, PROTO.MAGIC_UP);
      expect(dec.ok).toBe(true);
      if (dec.ok) {
        const up = decodeUpstreamFrame(dec.frame);
        expect(up.ok && up.msg.kind === 'pair_result' && up.msg.payload.status === PairStatus.ALREADY_PAIRED).toBe(true);
      }
    }

    const mac = computeHmac(fixedSecret, 0x0102030405060708n, 0x11223344);
    m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 0x11223344, hmacSha256: mac } }));
    expect(m.auth.isAuthorized).toBe(true);

    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.RESET_PAIRING, param: 0 } }));
    expect(m.isPaired).toBe(false);
  });

  it('enforces 64-nonce replay window and 5-attempt exponential backoff', () => {
    const fixedSecret = parseHexSecret('00112233445566778899AABBCCDDEEFF')!;
    const m = new VirtualEsp32Machine(defaultSettings(), undefined, () => 0x0102030405060708n, () => fixedSecret);
    m.onClientConnect();
    m.receiveClientBytes(encodeDownstream({ kind: 'pair_request', payload: { protocolVersion: 2, flags: 0, reserved: 0 } }));
    m.onClientDisconnect();
    m.onClientConnect();

    const mac = computeHmac(fixedSecret, 0x0102030405060708n, 0x22334455);
    m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 0x22334455, hmacSha256: mac } }));
    expect(m.auth.isAuthorized).toBe(true);

    m.onClientDisconnect();
    m.onClientConnect();
    const replay = m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 0x22334455, hmacSha256: mac } }));
    if (replay[0].kind === 'frame') {
      const dec = decodeSingleFrame(replay[0].raw, PROTO.MAGIC_UP);
      expect(dec.ok && dec.frame.payload[0] === AuthStatus.REPLAYED_NONCE).toBe(true);
    }

    const bad = new Uint8Array(32).fill(0xaa);
    for (let i = 0; i < 4; i++) {
      const r = m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 100 + i, hmacSha256: bad } }));
      if (r[0].kind === 'frame') {
        const dec = decodeSingleFrame(r[0].raw, PROTO.MAGIC_UP);
        expect(dec.ok && dec.frame.payload[0] === (i < 3 ? AuthStatus.INVALID_SIG : AuthStatus.RATE_LIMITED)).toBe(true);
      }
    }
  });

  it('supports CAL_BEGIN/STEP_DONE/ABORT with fake stall wall, DEBUG_TELEM, meta sidecar, and CORS checks', () => {
    const m = new VirtualEsp32Machine({ ...defaultSettings(), profile: 'CORE' });
    m.onClientConnect();
    m.setCalFaults({ fakeMaxTravelXMm: 2.0, stepsScaleX: 1.0 });

    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.CAL_BEGIN, param: CalProbeMode.POS_X } }));
    expect(m.motion.state).toBe(SystemState.CALIBRATING);
    for (let i = 0; i < 8; i++) {
      m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.CAL_STEP_DONE, param: 0 } }));
      m.advanceMs(150);
    }
    expect(m.mechanics.physicalXMm).toBe(2.0);
    expect(m.motion.calStepSeq).toBe(8);

    const dbgOne = m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.SET_DEBUG_TELEM, param: 2 } }));
    expect(dbgOne.length).toBe(2);
    if (dbgOne[1].kind === 'frame') {
      const dec = decodeSingleFrame(dbgOne[1].raw, PROTO.MAGIC_UP);
      expect(dec.ok && dec.frame.msgType === MsgType.DEBUG_TELEM).toBe(true);
    }

    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.CAL_ABORT, param: 0 } }));
    expect(m.motion.state).toBe(SystemState.IDLE);

    const frame = decodeSingleFrame(
      encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.LINEAR_MOVE, flags: MotionFlags.END_JOB, targetX: 500, targetY: 500, targetZ: 0, stepDelayUs: 700 } }),
      PROTO.MAGIC_DOWN
    );
    expect(frame.ok).toBe(true);
    if (!frame.ok) return;
    expect(m.httpUploadFile('job.plt', encodePlt([frame.frame], 500, 500)).res.status).toBe(200);
    expect(m.httpUploadMeta('job.plt', new TextEncoder().encode('{"title":"Square","tags":["cal"],"engine_id":"diag_square","score":0.95}')).res.status).toBe(200);
    const list = JSON.parse(m.httpListFiles(undefined, true).body);
    expect(list[0].meta.title).toBe('Square');

    expect(isAllowedMonitorOrigin('http://localhost:5173', false)).toBe(true);
    expect(isAllowedMonitorOrigin('https://evil.example', false)).toBe(false);
    expect(isAllowedMonitorOrigin('https://evil.example', true)).toBe(true);
    expect(corsHeadersForOrigin('https://evil.example')['Access-Control-Allow-Origin']).toBeUndefined();
    expect(corsHeadersForOrigin('http://localhost:5173')['Access-Control-Allow-Origin']).toBe('http://localhost:5173');
  });

  it('deforms recorded ink with physical faults while keeping telemetry commanded', () => {
    const m = new VirtualEsp32Machine({ ...defaultSettings(), profile: 'CORE' });
    m.onClientConnect();
    m.setCalFaults({ stepsScaleX: 0.8, fakeMaxTravelXMm: 25.0 });
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.BEGIN_JOB, param: 0 } }));
    m.receiveClientBytes(encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.PEN_DOWN, flags: 0, targetX: PROTO.COORD_UNCHANGED, targetY: PROTO.COORD_UNCHANGED, targetZ: 0, stepDelayUs: 700 } }));
    m.receiveClientBytes(encodeDownstream({ kind: 'motion', payload: { seqId: 2, cmd: MotionCmd.LINEAR_MOVE, flags: 0, targetX: 5000, targetY: 0, targetZ: 0, stepDelayUs: 700 } }));
    m.advanceMs(5000);
    expect(Math.abs(m.motion.telemetry(true).currentX - 5000)).toBeLessThanOrEqual(1);
    expect(m.mechanics.physicalXMm).toBe(25.0);
    expect(m.motion.strokes.length).toBeGreaterThan(0);
    expect(m.motion.strokes[m.motion.strokes.length - 1].x2Mm).toBe(25.0);
  });

  it('rejects unknown motion cmd, shields mid-handshake client, aborts CAL on reset, clears buttonMask, and rate-limits HTTP', () => {
    const fixedSecret = parseHexSecret('00112233445566778899AABBCCDDEEFF')!;
    const m = new VirtualEsp32Machine(defaultSettings(), undefined, () => 0x0102030405060708n, () => fixedSecret);
    m.onClientConnect();
    const attacker = m.onClientConnect();
    expect(attacker.some((e) => e.kind === 'close' && e.code === PROTO.WS_CLOSE_BUSY)).toBe(true);
    m.receiveClientBytes(encodeDownstream({ kind: 'pair_request', payload: { protocolVersion: 2, flags: 0, reserved: 0 } }));

    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.BEGIN_JOB, param: 0 } }));
    const badCmd = m.receiveClientBytes(encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: 99, flags: 0, targetX: 100, targetY: 100, targetZ: 0, stepDelayUs: 700 } }));
    if (badCmd[0]?.kind === 'frame') {
      const dec = decodeSingleFrame(badCmd[0].raw, PROTO.MAGIC_UP);
      expect(dec.ok && dec.frame.payload[5] === ErrorCode.INVALID_FRAME).toBe(true);
    }
    m.pressPhysicalButton('ESTOP');
    expect((m.motion.buttonMask & 1) !== 0).toBe(true);
    m.advanceMs(300);
    expect(m.motion.buttonMask).toBe(0);
    m.onClientDisconnect();
    m.pressKeypad('0');
    expect(m.motion.state).toBe(SystemState.ESTOP_LATCH);

    m.onClientConnect();
    m.receiveClientBytes(encodeDownstream({ kind: 'auth_handshake', payload: { clientNonce: 500, hmacSha256: computeHmac(fixedSecret, 0x0102030405060708n, 500) } }));
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.CLEAR_ERROR, param: 0 } }));
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.CAL_BEGIN, param: CalProbeMode.POS_X } }));
    m.receiveClientBytes(encodeDownstream({ kind: 'system', payload: { action: SystemAction.RESET_PAIRING, param: 0 } }));
    m.advanceMs(100);
    expect(m.motion.state).toBe(SystemState.IDLE);

    m.onClientConnect();
    m.receiveClientBytes(encodeDownstream({ kind: 'pair_request', payload: { protocolVersion: 2, flags: 0, reserved: 0 } }));
    for (let i = 0; i < 5; i++) {
      expect(m.httpListFiles('DEADBEAF000000000000000000000000').status).toBe(401);
    }
    // Backed off even with correct secret during 1s penalty window
    expect(m.httpListFiles(m.activeSecretHex).status).toBe(401);
    m.advanceMs(1100);
    expect(m.httpListFiles(m.activeSecretHex).status).toBe(200);
  });
});