import { useMemo, useState } from 'react';
import { AuthMode, AuthStatus, ErrorCode, MotionCmd, PairStatus, SystemAction } from '../../protocol/constants';
import { crc8, toHexUpper } from '../../protocol/crc8';
import { encodeDownstream } from '../../protocol/messageCodec';
import type { MonitorCommand, MonitorSnapshot, WireLogEntry } from '../types';
import { hmacSha256, parseHexBytes } from '../utils/browserCrypto';

const HARDCODED_ANTI_PATTERN = 'A8F4B92C11E03D7A9C44B20F6E81A5C3';

export function SecurityLabPage({
  snap,
  wireLog,
  send,
}: {
  snap: MonitorSnapshot;
  wireLog: WireLogEntry[];
  send: (c: MonitorCommand) => void;
}) {
  const [encryptedView, setEncryptedView] = useState(false);

  const [secretHex, setSecretHex] = useState('00112233445566778899AABBCCDDEEFF');
  const [challengeHex, setChallengeHex] = useState('0102030405060708');
  const [nonceHex, setNonceHex] = useState('11223344');
  const [mismatchByte, setMismatchByte] = useState(0);

  const [tofuScenario, setTofuScenario] = useState<'tofu' | 'hijack' | 'hardcoded'>('tofu');

  const [replayWindow, setReplayWindow] = useState<number[]>([]);
  const [replayLog, setReplayLog] = useState<string>('Ready: send nonce 0x1001 to record.');

  const [bfFails, setBfFails] = useState(0);
  const [bfBackoffS, setBfBackoffS] = useState(0);
  const [bfStatus, setBfStatus] = useState('Status: READY');

  const [crcMode, setCrcMode] = useState<'valid' | 'bitflip' | 'recompute'>('valid');
  const [unauthLog, setUnauthLog] = useState('Device Paired & Locked (unauthenticated attacker socket).');
  const [cswshOrigin, setCswshOrigin] = useState<'https://evil.attacker' | 'http://localhost:5173'>('https://evil.attacker');

  const hmacXray = useMemo(() => {
    const sec = parseHexBytes(secretHex, 16);
    if (!sec) return null;
    if (!/^[0-9a-fA-F]{16}$/.test(challengeHex.trim()) || !/^[0-9a-fA-F]{8}$/.test(nonceHex.trim())) return null;
    const ch = BigInt('0x' + challengeHex.trim());
    const nonce = parseInt(nonceHex.trim(), 16) >>> 0;
    const msg = new Uint8Array(12);
    const dv = new DataView(msg.buffer);
    dv.setBigUint64(0, ch, true);
    dv.setUint32(8, nonce, true);
    const digest = hmacSha256(sec, msg);
    return {
      msgHex: toHexUpper(msg),
      digestHex: toHexUpper(digest),
    };
  }, [secretHex, challengeHex, nonceHex]);

  const sampleFrames = useMemo(() => {
    if (wireLog.length > 0) return wireLog.slice(-6).reverse();
    const m1 = encodeDownstream({ kind: 'motion', payload: { seqId: 1, cmd: MotionCmd.LINEAR_MOVE, flags: 0, targetX: 4500, targetY: 3200, targetZ: 0, stepDelayUs: 1500 } });
    const s1 = encodeDownstream({ kind: 'system', payload: { action: SystemAction.EMERGENCY_STOP, param: 0 } });
    return [
      { id: 1, ts: Date.now(), dir: 'RX' as const, msgType: 0x01, summary: 'MOTION #1 (45.0, 32.0, 0)', hex: toHexUpper(m1), crcValid: true, bytes: m1.length },
      { id: 2, ts: Date.now(), dir: 'RX' as const, msgType: 0x04, summary: 'SYS EMERGENCY_STOP', hex: toHexUpper(s1), crcValid: true, bytes: s1.length },
    ];
  }, [wireLog]);

  const crcDemo = useMemo(() => {
    const base = encodeDownstream({ kind: 'motion', payload: { seqId: 5, cmd: MotionCmd.LINEAR_MOVE, flags: 0, targetX: 2500, targetY: 2500, targetZ: 0, stepDelayUs: 1500 } });
    const copy = base.slice();
    if (crcMode === 'bitflip') {
      copy[10] ^= 0x01;
    } else if (crcMode === 'recompute') {
      copy[10] = 0x7f;
      copy[11] = 0x7f;
      copy[copy.length - 1] = crc8(copy, 0, copy.length - 1);
    }
    const valid = crc8(copy, 0, copy.length - 1) === copy[copy.length - 1];
    return { hex: toHexUpper(copy), crcOk: valid };
  }, [crcMode]);

  const cswshBlocked = !snap.cswshVulnerable && cswshOrigin === 'https://evil.attacker';

  return (
    <div className="grid">
      <div className="side-col">
        <div className="card">
          <h3>
            <span>1. Passive ws:// Sniffer</span>
            <button className={`btn${encryptedView ? ' active' : ''}`} onClick={() => setEncryptedView((v) => !v)}>
              {encryptedView ? 'Ideal AEAD View' : 'Plaintext ws://'}
            </button>
          </h3>
          <div className="mono" style={{ color: 'var(--muted)' }}>
            {encryptedView
              ? 'Ideal AEAD (Ascon-128 / TLS): payload & header obscured with 16B auth tag.'
              : 'Current ws:// over WPA2-PSK: LAN sniffer sees raw binary frames, but secrets stay protected by HMAC.'}
          </div>
          {sampleFrames.map((f) => (
            <div key={f.id} className="wire-item mono">
              <div style={{ color: 'var(--brass)', fontWeight: 700 }}>{f.dir} {encryptedView ? 'AEAD_SEALED_PACKET' : f.summary}</div>
              <div style={{ color: 'var(--muted)', wordBreak: 'break-all' }}>
                {encryptedView ? `NONCE:${f.id.toString(16).padStart(8, '0')} CT:${f.hex.slice(0, 12).replace(/./g, 'A')}... TAG:9F2E...` : f.hex}
              </div>
            </div>
          ))}
        </div>

        <div className="card">
          <h3><span>2. TOFU vs Hijacker vs Hardcoded Key</span></h3>
          <div className="row">
            <button className={`btn${tofuScenario === 'tofu' ? ' active' : ''}`} onClick={() => setTofuScenario('tofu')}>TOFU First-Connect</button>
            <button className={`btn${tofuScenario === 'hijack' ? ' active' : ''}`} onClick={() => setTofuScenario('hijack')}>Hijacker</button>
            <button className={`btn${tofuScenario === 'hardcoded' ? ' active' : ''}`} onClick={() => setTofuScenario('hardcoded')}>Hardcoded Key</button>
          </div>
          {tofuScenario === 'tofu' && (
            <div className="wire-item mono">
              <div>1. ESP32 -&gt; App: AUTH_CHALLENGE(mode={AuthMode.TOFU_UNPAIRED})</div>
              <div>2. App -&gt; ESP32: PAIR_REQUEST(v2)</div>
              <div style={{ color: 'var(--accent)' }}>3. ESP32 NVS &lt;- rand128, App Keystore &lt;- PAIR_RESULT(status={PairStatus.OK}, secret)</div>
            </div>
          )}
          {tofuScenario === 'hijack' && (
            <div className="wire-item mono">
              <div>1. Attacker -&gt; Paired ESP32: PAIR_REQUEST(v2)</div>
              <div style={{ color: 'var(--err)' }}>2. Rejected: PAIR_RESULT(status={PairStatus.ALREADY_PAIRED}, secret=00..00)</div>
              <div style={{ color: 'var(--err)' }}>3. Attacker -&gt; AUTH_HANDSHAKE(fake) -&gt; INVALID_SIG ({AuthStatus.INVALID_SIG})</div>
            </div>
          )}
          {tofuScenario === 'hardcoded' && (
            <div className="wire-item mono" style={{ borderColor: 'var(--err)' }}>
              <div style={{ color: 'var(--err)' }}>ANTI-PATTERN: Shared key {HARDCODED_ANTI_PATTERN}</div>
              <div>Any attacker extracting APK/firmware strings computes valid HMACs and owns every plotter.</div>
            </div>
          )}
        </div>
      </div>

      <div className="side-col">
        <div className="card">
          <h3><span>3. HMAC-SHA256 Byte X-Ray</span></h3>
          <div className="mono row"><span>Secret(16B)</span><input style={{ flex: 1 }} value={secretHex} onChange={(e) => setSecretHex(e.target.value)} /></div>
          <div className="mono row"><span>Chall(u64)</span><input style={{ flex: 1 }} value={challengeHex} onChange={(e) => setChallengeHex(e.target.value)} /></div>
          <div className="mono row"><span>Nonce(u32)</span><input style={{ flex: 1 }} value={nonceHex} onChange={(e) => setNonceHex(e.target.value)} /></div>
          {hmacXray ? (
            <div className="wire-item mono">
              <div>Input LE (12B): <span style={{ color: 'var(--brass)' }}>{hmacXray.msgHex}</span></div>
              <div style={{ wordBreak: 'break-all' }}>HMAC-SHA256: <span style={{ color: 'var(--accent)' }}>{hmacXray.digestHex}</span></div>
            </div>
          ) : (
            <div className="pill err">Enter 32-hex secret, 16-hex challenge, 8-hex nonce</div>
          )}

          <div className="wire-item mono">
            <div>Constant-Time Compare vs Early Exit (mismatch byte #{mismatchByte})</div>
            <input type="range" min={0} max={31} value={mismatchByte} onChange={(e) => setMismatchByte(Number(e.target.value))} />
            <div>Constant-time: 32/32 bytes checked (0 ns timing leak)</div>
            <div style={{ color: 'var(--err)' }}>Naive memcmp: {mismatchByte + 1}/32 bytes (LEAKS byte position!)</div>
          </div>
        </div>

        <div className="card">
          <h3><span>4. Bit-Flip vs Tamper+Recompute CRC-8</span></h3>
          <div className="row">
            <button className={`btn${crcMode === 'valid' ? ' active' : ''}`} onClick={() => setCrcMode('valid')}>Valid</button>
            <button className={`btn${crcMode === 'bitflip' ? ' active' : ''}`} onClick={() => setCrcMode('bitflip')}>Bit-Flip</button>
            <button className={`btn${crcMode === 'recompute' ? ' active' : ''}`} onClick={() => setCrcMode('recompute')}>Tamper + Recompute CRC</button>
          </div>
          <div className="wire-item mono">
            <div style={{ wordBreak: 'break-all' }}>{crcDemo.hex}</div>
            <div style={{ color: crcDemo.crcOk ? 'var(--accent)' : 'var(--err)', marginTop: 4 }}>
              {crcMode === 'bitflip'
                ? `CRC-8 FAILED (ERR_INVALID_CHECKSUM=${ErrorCode.INVALID_CHECKSUM}) -> Detects noise.`
                : crcMode === 'recompute'
                  ? 'CRC-8 PASSED on tampered coords! Proves CRC is NOT cryptographic authentication.'
                  : 'CRC-8 OK.'}
            </div>
          </div>
        </div>
      </div>

      <div className="side-col side-col-wire">
        <div className="card">
          <h3><span>5. Replay (64-Window) &amp; 5x Brute-Force</span><span className="pill info">Simulated Walkthrough</span></h3>
          <div className="row">
            <button className="btn" onClick={() => {
              const n = 0x1001;
              if (replayWindow.includes(n)) setReplayLog(`BLOCKED: Nonce 0x${n.toString(16)} -> REPLAYED_NONCE (${AuthStatus.REPLAYED_NONCE})`);
              else { setReplayWindow((w) => [...w, n].slice(-64)); setReplayLog(`ACCEPTED: Nonce 0x${n.toString(16)} added (${replayWindow.length + 1}/64)`); }
            }}>Send Nonce 0x1001</button>
            <button className="btn" onClick={() => {
              setReplayWindow((w) => {
                const next = [...w];
                for (let i = 0; i < 64; i++) next.push(0x2000 + i);
                return next.slice(-64);
              });
              setReplayLog('Pushed 64 new nonces -> 0x1001 evicted from 64-slot sliding window.');
            }}>Fill 64 Nonces</button>
            <button className="btn" onClick={() => { setReplayWindow([]); setReplayLog('Window cleared.'); }}>Reset</button>
          </div>
          <div className="mono" style={{ color: 'var(--muted)' }}>{replayLog}</div>

          <div className="row">
            <button className="btn danger" onClick={() => {
              const next = bfFails + 1;
              setBfFails(next);
              if (next >= 5) {
                const sec = 1 << Math.min(5, next - 5);
                setBfBackoffS(sec);
                setBfStatus(`Attempt #${next}: RATE_LIMITED (${AuthStatus.RATE_LIMITED}) -> backoff ${sec}s`);
              } else {
                setBfStatus(`Attempt #${next}: INVALID_SIG (${AuthStatus.INVALID_SIG})`);
              }
            }}>Attack Bad HMAC ({bfFails}/5)</button>
            <button className="btn" onClick={() => { setBfFails(0); setBfBackoffS(0); setBfStatus('Status: READY'); }}>Clear</button>
          </div>
          <div className="mono" style={{ color: bfBackoffS > 0 ? 'var(--err)' : 'var(--muted)' }}>{bfStatus}</div>
        </div>

        <div className="card">
          <h3><span>6. Unauth E-STOP &amp; CSWSH (:8081)</span><span className="pill info">Origin Toggle Live · Probes Sim</span></h3>
          <div className="row">
            <button className="btn danger" onClick={() => setUnauthLog('Unauth MSG_SYSTEM(EMERGENCY_STOP) -> ALLOWED (Safety First: ESTOP_LATCH, coils=0)')}>Send Unauth E-STOP</button>
            <button className="btn" onClick={() => setUnauthLog(`Unauth MSG_SYSTEM(CLEAR_ERROR) -> BLOCKED (ERR_AUTH_REQUIRED=${ErrorCode.AUTH_REQUIRED})`)}>Unauth CLEAR_ERROR</button>
          </div>
          <div className="wire-item mono">{unauthLog}</div>

          <div className="row">
            <button className={`btn${snap.cswshVulnerable ? ' danger' : ' active'}`} onClick={() => send({ cmd: 'setCswshVulnerable', enabled: !snap.cswshVulnerable })}>
              :8081 Origin Check: {snap.cswshVulnerable ? 'OFF (CSWSH Demo)' : 'ENFORCED'}
            </button>
            <select value={cswshOrigin} onChange={(e) => setCswshOrigin(e.target.value as 'https://evil.attacker' | 'http://localhost:5173')}>
              <option value="https://evil.attacker">Origin: https://evil.attacker</option>
              <option value="http://localhost:5173">Origin: http://localhost:5173</option>
            </select>
          </div>
          <div className={`pill${cswshBlocked ? ' ok' : ' err'}`}>
            {cswshBlocked ? '403 Forbidden Origin (CSWSH Blocked)' : cswshOrigin === 'https://evil.attacker' ? 'VULNERABLE: Evil tab hijacked :8081!' : '200 Allowed local Vite Origin'}
          </div>
        </div>
      </div>
    </div>
  );
}