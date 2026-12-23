import { useState } from 'react';
import type { MonitorCommand, MonitorSnapshot } from '../types';
import { ST7735_PAGE_NAMES, type St7735PageId } from './plotter3d/display';

const KEYS = ['1', '2', '3', 'A', '4', '5', '6', 'B', '7', '8', '9', 'C', '*', '0', '#', 'D'];

export function VirtualTft({
  snap,
  send,
  tftPage,
  onTftPageChange,
  joyMode,
  onJoyModeChange,
  menuCursor,
  onMenuCursorChange,
  jogStepMm,
}: {
  snap: MonitorSnapshot;
  send: (c: MonitorCommand) => void;
  tftPage: St7735PageId;
  onTftPageChange: (p: St7735PageId) => void;
  joyMode: 'JOG' | 'MENU';
  onJoyModeChange: (m: 'JOG' | 'MENU') => void;
  menuCursor: number;
  onMenuCursorChange: (c: number) => void;
  jogStepMm: number;
}) {
  const [copyMsg, setCopyMsg] = useState<string | null>(null);
  const copyText = async (label: string, text: string) => {
    try {
      if (navigator.clipboard?.writeText) {
        await navigator.clipboard.writeText(text);
      } else {
        const ta = document.createElement('textarea');
        ta.value = text;
        ta.style.position = 'fixed';
        ta.style.opacity = '0';
        document.body.appendChild(ta);
        ta.select();
        document.execCommand('copy');
        document.body.removeChild(ta);
      }
      setCopyMsg(`${label} copied`);
    } catch {
      setCopyMsg(`Copy ${label} failed`);
    }
    window.setTimeout(() => setCopyMsg(null), 1800);
  };
  const showQr = snap.authRequired && !snap.authorized && tftPage === 4;
  return (
    <div className="card">
      <h3>
        <span>ST7735 + Future HW Plan</span>
        <span className="pill info">Simulated / Future HW</span>
      </h3>
      <div className="row" style={{ justifyContent: 'space-between' }}>
        <select value={snap.ip} onChange={(e) => send({ cmd: 'setQrHost', host: e.target.value })}>
          {snap.hostChoices.map((h) => <option key={h} value={h}>{h}</option>)}
        </select>
        <div className="row">
          <button className={`btn${joyMode === 'JOG' ? ' active' : ''}`} onClick={() => onJoyModeChange('JOG')}>JOG</button>
          <button className={`btn${joyMode === 'MENU' ? ' active' : ''}`} onClick={() => onJoyModeChange('MENU')}>MENU</button>
        </div>
      </div>

      <div className="row">
        {ST7735_PAGE_NAMES.map((name, idx) => (
          <button
            key={name}
            className={`btn${tftPage === idx ? ' active' : ''}`}
            style={{ padding: '4px 7px', fontSize: 10 }}
            onClick={() => onTftPageChange(idx as St7735PageId)}
          >
            {idx + 1}. {name}
          </button>
        ))}
      </div>

      <div className="row">
        <button className="btn danger" onClick={() => send({ cmd: 'pressButton', btn: 'ESTOP' })}>E-STOP</button>
        <button className="btn" onClick={() => send({ cmd: 'pressButton', btn: 'PAUSE_RESUME' })}>Pause/Res</button>
        <button className="btn" onClick={() => send({ cmd: 'pressButton', btn: 'HOME' })}>Home</button>
        <button className="btn" onClick={() => send({ cmd: 'pressButton', btn: 'PEN_TOGGLE' })}>Pen</button>
      </div>

      <div className="tft">
        {showQr ? (
          <div className="tft-screen" style={{ background: '#fff', color: '#000', alignItems: 'center' }}>
            {snap.qrDataUrl && <img src={snap.qrDataUrl} alt="PLT1 QR" style={{ width: 160, height: 160 }} />}
            <div style={{ fontSize: 10, fontWeight: 700 }}>{snap.paired ? 'PAIRED' : 'TOFU READY'} ({snap.ip}:{snap.port})</div>
          </div>
        ) : (
          <div className="tft-screen">
            <div style={{ color: '#d8a85c', fontWeight: 700 }}>P{tftPage + 1}/6 {ST7735_PAGE_NAMES[tftPage]} [{joyMode}]</div>
            {tftPage === 0 && (
              <>
                <div style={{ color: '#22c55e' }}>IP:{snap.ip}:{snap.port}</div>
                <div style={{ border: '1px solid #fff', padding: 6 }}>
                  <div style={{ color: '#38bdf8' }}>X: {snap.xMm.toFixed(2)} mm</div>
                  <div style={{ color: '#38bdf8' }}>Y: {snap.yMm.toFixed(2)} mm</div>
                  <div style={{ color: '#38bdf8' }}>Z: {snap.zMm.toFixed(2)} mm</div>
                </div>
                <div style={{ color: '#f59e0b' }}>BUF: {32 - snap.freeSlots}/32</div>
                <div style={{ color: snap.stateCode === 6 ? '#ef4444' : '#e2e8f0' }}>STATE: {snap.stateName}</div>
                <div>{snap.offlineActive ? `PLT: ${snap.offlineQueued}/${snap.offlineTotal}` : `SEQ: ${snap.lastAckSeq}`}</div>
              </>
            )}
            {tftPage === 1 && (
              <>
                <div>Step: {jogStepMm.toFixed(1)} mm</div>
                <div>Pen: {snap.penDown ? 'DOWN' : 'UP'}</div>
                <div className="row">
                  <button className="btn" onClick={() => send({ cmd: 'jogXY', dxMm: -jogStepMm, dyMm: 0 })}>-X</button>
                  <button className="btn" onClick={() => send({ cmd: 'jogXY', dxMm: jogStepMm, dyMm: 0 })}>+X</button>
                  <button className="btn" onClick={() => send({ cmd: 'jogXY', dxMm: 0, dyMm: jogStepMm })}>+Y</button>
                  <button className="btn" onClick={() => send({ cmd: 'jogXY', dxMm: 0, dyMm: -jogStepMm })}>-Y</button>
                </div>
              </>
            )}
            {tftPage === 2 && (
              <>
                {snap.files.length === 0 ? <div>No .plt files</div> : snap.files.slice(0, 4).map((f, i) => (
                  <div key={f.name} style={{ color: (menuCursor % snap.files.length) === i ? '#d8a85c' : '#e2e8f0' }}>
                    {(menuCursor % snap.files.length) === i ? '> ' : '  '}{f.name}
                  </div>
                ))}
                <button className="btn" onClick={() => onMenuCursorChange(menuCursor + 1)}>Next File</button>
              </>
            )}
            {tftPage === 3 && (
              <>
                <div>Bed: {snap.bedMaxXMm}x{snap.bedMaxYMm} mm</div>
                <div>Scale: {snap.calFaults.stepsScaleX.toFixed(2)} / {snap.calFaults.stepsScaleY.toFixed(2)}</div>
                <div>Fake BL: {snap.calFaults.fakeBacklashX} / {snap.calFaults.fakeBacklashY}</div>
                <div>Fake Wall: {snap.calFaults.fakeMaxTravelXMm ?? '-'} / {snap.calFaults.fakeMaxTravelYMm ?? '-'}</div>
              </>
            )}
            {tftPage === 4 && (
              <>
                <div>Mode: {snap.authRequired ? (snap.paired ? 'TOFU PAIRED' : 'TOFU READY') : 'OPEN'}</div>
                <div>Client: {snap.authorized ? 'AUTHORIZED' : 'WAIT'}</div>
                <div>RSSI: {snap.debugTelem.rssiDbm} dBm</div>
              </>
            )}
            {tftPage === 5 && (
              <>
                <div>Heap: {Math.round(snap.debugTelem.freeHeap / 1024)} KB</div>
                <div>Temp: {(snap.debugTelem.chipTempX10C / 10).toFixed(1)} C</div>
                <div>Jitter: {snap.debugTelem.maxStepJitterUs} us · QHWM: {snap.debugTelem.queueHighWater}/32</div>
              </>
            )}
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
        <button className="btn" onClick={() => void copyText('QR', snap.qrPayload)}>Copy QR</button>
        <button className="btn" onClick={() => void copyText('Secret', snap.secretHex)}>Copy Secret</button>
        {copyMsg && <span className="pill ok">{copyMsg}</span>}
      </div>
    </div>
  );
}