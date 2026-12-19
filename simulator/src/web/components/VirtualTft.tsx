import type { MonitorCommand, MonitorSnapshot } from '../types';

const KEYS = ['1', '2', '3', 'A', '4', '5', '6', 'B', '7', '8', '9', 'C', '*', '0', '#', 'D'];

export function VirtualTft({ snap, send }: { snap: MonitorSnapshot; send: (c: MonitorCommand) => void }) {
  const showQr = snap.authRequired && !snap.authorized;
  return (
    <div className="card">
      <h3>
        <span>Virtual ST7735 + Keypad</span>
        <select value={snap.ip} onChange={(e) => send({ cmd: 'setQrHost', host: e.target.value })}>
          {snap.hostChoices.map((h) => <option key={h} value={h}>{h}</option>)}
        </select>
      </h3>
      <div className="tft">
        {showQr ? (
          <div className="tft-screen" style={{ background: '#fff', color: '#000', alignItems: 'center' }}>
            {snap.qrDataUrl && <img src={snap.qrDataUrl} alt="PLT1 QR" style={{ width: 170, height: 170 }} />}
            <div style={{ fontSize: 10, fontWeight: 700 }}>SCAN TO PAIR ({snap.ip}:{snap.port})</div>
          </div>
        ) : (
          <div className="tft-screen">
            <div style={{ color: '#22c55e' }}>IP:{snap.ip}:{snap.port}</div>
            <div style={{ border: '1px solid #fff', padding: 6 }}>
              <div style={{ color: '#38bdf8' }}>X: {snap.xMm.toFixed(2)} mm</div>
              <div style={{ color: '#38bdf8' }}>Y: {snap.yMm.toFixed(2)} mm</div>
              <div style={{ color: '#38bdf8' }}>Z: {snap.zMm.toFixed(2)} mm</div>
            </div>
            <div style={{ color: '#f59e0b' }}>BUF: {32 - snap.freeSlots}/32</div>
            <div style={{ color: snap.stateCode === 6 ? '#ef4444' : '#e2e8f0' }}>STATE: {snap.stateName}</div>
            <div>{snap.offlineActive ? `PLT: ${snap.offlineQueued}/${snap.offlineTotal}` : `SEQ: ${snap.lastAckSeq}`}</div>
            <div style={{ color: '#94a3b8' }}>BOOT: {snap.bootIdHex}</div>
          </div>
        )}
        <div className="keypad">
          {KEYS.map((k) => (
            <button key={k} className={`btn${k === '#' ? ' danger' : ''}`} onClick={() => send({ cmd: 'keypad', key: k })}>
              {k}
            </button>
          ))}
        </div>
      </div>
      <div className="row mono">
        <button className="btn" onClick={() => navigator.clipboard?.writeText(snap.qrPayload)}>Copy QR</button>
        <button className="btn" onClick={() => navigator.clipboard?.writeText(snap.secretHex)}>Copy Secret</button>
      </div>
    </div>
  );
}