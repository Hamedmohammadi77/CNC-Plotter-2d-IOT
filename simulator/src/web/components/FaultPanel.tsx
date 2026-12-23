import type { MonitorCommand, MonitorSnapshot } from '../types';

function NibbleLeds({ label, nibble }: { label: string; nibble: number }) {
  return (
    <span className="row" style={{ gap: 3 }}>
      <span className="mono">{label}:</span>
      {[0, 1, 2, 3].map((b) => {
        const on = (nibble & (1 << b)) !== 0;
        return (
          <span key={b} className={`pill${on ? ' ok' : ''}`} style={{ padding: '1px 5px', fontSize: 10 }}>
            {String.fromCharCode(65 + b)}
          </span>
        );
      })}
    </span>
  );
}

export function FaultPanel({ snap, send }: { snap: MonitorSnapshot; send: (c: MonitorCommand) => void }) {
  const dbg = snap.debugTelem;
  const px = dbg.coilPhaseXy & 0x0f;
  const py = (dbg.coilPhaseXy >> 4) & 0x0f;
  const pz = dbg.coilPhaseZ & 0x0f;

  return (
    <div className="card">
      <h3>
        <span>Profile, TOFU &amp; Faults</span>
        <span className={`pill${snap.paired ? ' ok' : ' warn'}`}>{snap.paired ? 'PAIRED' : 'UNPAIRED'}</span>
      </h3>

      <div className="row">
        <button className={`btn${snap.profile === 'CORE' ? ' active' : ''}`} onClick={() => send({ cmd: 'setProfile', profile: 'CORE' })}>CORE (Open)</button>
        <button className={`btn${snap.profile === 'FULL' ? ' active' : ''}`} onClick={() => send({ cmd: 'setProfile', profile: 'FULL' })}>FULL (TOFU)</button>
        <button className="btn danger" onClick={() => send({ cmd: 'resetPairing' })}>Reset Pairing</button>
      </div>

      <div className="row">
        {([1, 10, 200] as const).map((sp) => (
          <button key={sp} className={`btn${snap.speed === sp ? ' active' : ''}`} onClick={() => send({ cmd: 'setSpeed', speed: sp })}>
            {sp === 200 ? 'Instant' : `${sp}x`}
          </button>
        ))}
        <button className={`btn${snap.forceBusy ? ' active' : ''}`} onClick={() => send({ cmd: 'setForceBusy', enabled: !snap.forceBusy })}>Busy 4001</button>
        <button className={`btn${snap.biArc ? ' active' : ''}`} onClick={() => send({ cmd: 'setBiArc', enabled: !snap.biArc })}>Bi-Arc</button>
        <button className={`btn${snap.strictUpload ? ' active' : ''}`} onClick={() => send({ cmd: 'setStrictUpload', enabled: !snap.strictUpload })}>Strict .plt</button>
      </div>

      <div className="row">
        <button className="btn" onClick={() => send({ cmd: 'disconnect' })}>Drop Wi-Fi</button>
        <button className="btn danger" onClick={() => send({ cmd: 'brownout' })}>Brownout</button>
        <button className="btn" onClick={() => send({ cmd: 'corruptCrc' })}>Corrupt CRC</button>
      </div>

      {snap.errorName !== 'NONE' && <div className="pill err">ERR: {snap.errorName}</div>}

      <div className="wire-item" style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
        <div className="row" style={{ justifyContent: 'space-between' }}>
          <span className="mono" style={{ fontWeight: 700, color: 'var(--brass)' }}>DEBUG TELEMETRY (0x87)</span>
          <button className={`btn${snap.debugStreamOn ? ' active' : ''}`} style={{ padding: '2px 7px', fontSize: 10 }} onClick={() => send({ cmd: 'setDebugTelem', enabled: !snap.debugStreamOn })}>
            {snap.debugStreamOn ? 'Stream ON' : 'Stream OFF'}
          </button>
        </div>
        <div className="mono" style={{ color: 'var(--muted)' }}>
          RSSI {dbg.rssiDbm} dBm · Heap {Math.round(dbg.freeHeap / 1024)} KB · Temp {(dbg.chipTempX10C / 10).toFixed(1)} C · Jitter {dbg.maxStepJitterUs} us · Q-HWM {dbg.queueHighWater}/32 · CalSeq {dbg.calStepSeq}
        </div>
        <div className="row" style={{ justifyContent: 'space-between' }}>
          <NibbleLeds label="X" nibble={px} />
          <NibbleLeds label="Y" nibble={py} />
          <NibbleLeds label="Z" nibble={pz} />
        </div>
      </div>

      <div className="wire-item" style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
        <div className="row" style={{ justifyContent: 'space-between' }}>
          <span className="mono" style={{ fontWeight: 700, color: 'var(--brass)' }}>FAKE CALIBRATION FAULTS</span>
          <button className="btn" style={{ padding: '2px 7px', fontSize: 10 }} onClick={() => send({ cmd: 'resetCalFaults' })}>Reset</button>
        </div>
        <label className="mono row" style={{ justifyContent: 'space-between' }}>
          <span>Steps Scale X ({snap.calFaults.stepsScaleX.toFixed(2)}x)</span>
          <input type="range" min={0.75} max={1.25} step={0.05} value={snap.calFaults.stepsScaleX} onChange={(e) => send({ cmd: 'setCalFaults', patch: { stepsScaleX: Number(e.target.value) } })} />
        </label>
        <label className="mono row" style={{ justifyContent: 'space-between' }}>
          <span>Steps Scale Y ({snap.calFaults.stepsScaleY.toFixed(2)}x)</span>
          <input type="range" min={0.75} max={1.25} step={0.05} value={snap.calFaults.stepsScaleY} onChange={(e) => send({ cmd: 'setCalFaults', patch: { stepsScaleY: Number(e.target.value) } })} />
        </label>
        <label className="mono row" style={{ justifyContent: 'space-between' }}>
          <span>Fake Backlash X ({snap.calFaults.fakeBacklashX} st)</span>
          <input type="range" min={0} max={60} step={5} value={snap.calFaults.fakeBacklashX} onChange={(e) => send({ cmd: 'setCalFaults', patch: { fakeBacklashX: Number(e.target.value) } })} />
        </label>
        <label className="mono row" style={{ justifyContent: 'space-between' }}>
          <span>Fake Backlash Y ({snap.calFaults.fakeBacklashY} st)</span>
          <input type="range" min={0} max={60} step={5} value={snap.calFaults.fakeBacklashY} onChange={(e) => send({ cmd: 'setCalFaults', patch: { fakeBacklashY: Number(e.target.value) } })} />
        </label>
        <label className="mono row" style={{ justifyContent: 'space-between' }}>
          <span>Fake Rail Wall X ({snap.calFaults.fakeMaxTravelXMm ?? 'OFF'})</span>
          <select value={snap.calFaults.fakeMaxTravelXMm === null ? '' : String(snap.calFaults.fakeMaxTravelXMm)} onChange={(e) => send({ cmd: 'setCalFaults', patch: { fakeMaxTravelXMm: e.target.value === '' ? null : Number(e.target.value) } })}>
            <option value="">None</option>
            <option value="45">45 mm</option>
            <option value="65">65 mm</option>
            <option value="82">82 mm</option>
          </select>
        </label>
        <label className="mono row" style={{ justifyContent: 'space-between' }}>
          <span>Fake Rail Wall Y ({snap.calFaults.fakeMaxTravelYMm ?? 'OFF'})</span>
          <select value={snap.calFaults.fakeMaxTravelYMm === null ? '' : String(snap.calFaults.fakeMaxTravelYMm)} onChange={(e) => send({ cmd: 'setCalFaults', patch: { fakeMaxTravelYMm: e.target.value === '' ? null : Number(e.target.value) } })}>
            <option value="">None</option>
            <option value="45">45 mm</option>
            <option value="65">65 mm</option>
            <option value="82">82 mm</option>
          </select>
        </label>
      </div>
    </div>
  );
}