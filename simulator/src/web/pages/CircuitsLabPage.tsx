import { useMemo, useState } from 'react';
import type { MonitorSnapshot } from '../types';
import {
  ADC_KEYPAD_WINDOWS,
  decodeAdcKey,
  defaultCircuitParams,
  polylinesToPlt,
  simulateDecouplingDroop,
  solveCircuitPlot,
  type CircuitPlotKind,
  type CircuitTopology,
} from '../utils/circuitEngine';

export function CircuitsLabPage({ snap, isDark }: { snap: MonitorSnapshot; isDark: boolean }) {
  const [params, setParams] = useState(defaultCircuitParams);
  const [sendStatus, setSendStatus] = useState<string | null>(null);

  const [loadCurrentMa, setLoadCurrentMa] = useState(280);
  const [coilOn, setCoilOn] = useState(true);
  const [capUf, setCapUf] = useState<0 | 100 | 1000>(1000);
  const [surgeMa, setSurgeMa] = useState(1400);
  const [tolPct, setTolPct] = useState(5);
  const [noiseCounts, setNoiseCounts] = useState(35);

  const solved = useMemo(() => solveCircuitPlot(params), [params]);
  const pltBytes = useMemo(() => polylinesToPlt(solved.polylines), [solved.polylines]);

  const vceSat = 0.85 + (loadCurrentMa / 500) * 0.35;
  const vCoil = Math.max(0, 5.0 - vceSat);
  const pLossMw = Math.round(loadCurrentMa * vceSat);
  const droop = useMemo(() => simulateDecouplingDroop(capUf, surgeMa), [capUf, surgeMa]);

  const adcHealth = useMemo(() => {
    return ADC_KEYPAD_WINDOWS.map((w) => {
      const worstShift = Math.round((w.ideal * tolPct) / 100 + noiseCounts);
      const lowKey = decodeAdcKey(w.ideal - worstShift);
      const highKey = decodeAdcKey(w.ideal + worstShift);
      return { key: w.key, ok: lowKey === w.key && highKey === w.key, worstLow: w.ideal - worstShift, worstHigh: w.ideal + worstShift };
    });
  }, [tolPct, noiseCounts]);

  const downloadPlt = () => {
    const blob = new Blob([pltBytes as Uint8Array<ArrayBuffer>], { type: 'application/octet-stream' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `${params.topology.toLowerCase()}.plt`;
    a.click();
    URL.revokeObjectURL(url);
  };

  const sendToSimulator = async () => {
    if (snap.authRequired && !snap.paired) {
      setSendStatus('Pair a client first (TOFU) or switch simulator profile to CORE (Open) before uploading.');
      return;
    }
    const name = `${params.topology.toLowerCase().slice(0, 18)}.plt`;
    try {
      const hdrs: Record<string, string> = { 'Content-Type': 'application/octet-stream' };
      if (snap.authRequired) hdrs['X-Plotter-Auth'] = snap.secretHex;
      const r = await fetch(`http://127.0.0.1:${snap.port}/api/files?name=${encodeURIComponent(name)}`, {
        method: 'POST',
        headers: hdrs,
        body: pltBytes as Uint8Array<ArrayBuffer>,
      });
      if (r.ok) setSendStatus(`Uploaded ${name} (${pltBytes.length} B) to Simulator LittleFS.`);
      else setSendStatus(`Upload rejected (${r.status}): ${await r.text()}`);
    } catch (e) {
      setSendStatus(`Upload failed: ${String(e)}`);
    }
  };

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <div className="grid">
        <div className="card">
          <h3><span>1. Parametric Circuit Plotter</span></h3>
          <div className="row">
            {([
              ['RC_LOW_PASS', 'RC LP'],
              ['RC_HIGH_PASS', 'RC HP'],
              ['SERIES_RLC', 'Series RLC'],
              ['INVERTING_OPAMP', 'Inv OpAmp'],
              ['NON_INVERTING_OPAMP', 'Non-Inv'],
              ['THEVENIN_MAX_POWER', 'Thevenin'],
            ] as Array<[CircuitTopology, string]>).map(([id, lbl]) => (
              <button key={id} className={`btn${params.topology === id ? ' active' : ''}`} onClick={() => setParams((p) => ({ ...p, topology: id }))}>{lbl}</button>
            ))}
          </div>
          <div className="row">
            {(['BODE', 'STEP', 'PHASOR'] as CircuitPlotKind[]).map((k) => (
              <button key={k} className={`btn${params.plotKind === k ? ' active' : ''}`} onClick={() => setParams((p) => ({ ...p, plotKind: k }))}>{k}</button>
            ))}
          </div>

          <label className="mono row" style={{ justifyContent: 'space-between' }}>
            <span>R = {(params.rOhm / 1000).toFixed(1)} kOhm</span>
            <input type="range" min={500} max={50000} step={500} value={params.rOhm} onChange={(e) => setParams((p) => ({ ...p, rOhm: Number(e.target.value) }))} />
          </label>
          <label className="mono row" style={{ justifyContent: 'space-between' }}>
            <span>C = {(params.cFarad * 1e9).toFixed(0)} nF</span>
            <input type="range" min={10} max={1000} step={10} value={params.cFarad * 1e9} onChange={(e) => setParams((p) => ({ ...p, cFarad: Number(e.target.value) * 1e-9 }))} />
          </label>
          <label className="mono row" style={{ justifyContent: 'space-between' }}>
            <span>L = {(params.lHenry * 1e3).toFixed(1)} mH</span>
            <input type="range" min={1} max={100} step={1} value={params.lHenry * 1e3} onChange={(e) => setParams((p) => ({ ...p, lHenry: Number(e.target.value) * 1e-3 }))} />
          </label>
          {(params.topology === 'INVERTING_OPAMP' || params.topology === 'NON_INVERTING_OPAMP') && (
            <>
              <label className="mono row" style={{ justifyContent: 'space-between' }}>
                <span>Rf / R2 = {(params.r2Ohm / 1000).toFixed(0)} kOhm</span>
                <input type="range" min={1000} max={220000} step={1000} value={params.r2Ohm} onChange={(e) => setParams((p) => ({ ...p, r2Ohm: Number(e.target.value) }))} />
              </label>
              <label className="mono row" style={{ justifyContent: 'space-between' }}>
                <span>GBW = {(params.gbwHz / 1e6).toFixed(2)} MHz</span>
                <input type="range" min={200000} max={5000000} step={100000} value={params.gbwHz} onChange={(e) => setParams((p) => ({ ...p, gbwHz: Number(e.target.value) }))} />
              </label>
            </>
          )}
          <label className="mono row" style={{ justifyContent: 'space-between' }}>
            <span>{params.topology === 'THEVENIN_MAX_POWER' ? `Probe RL = ${params.probeFreqHz.toFixed(0)} Ohm` : `Probe f = ${params.probeFreqHz.toFixed(0)} Hz`}</span>
            <input type="range" min={10} max={20000} step={10} value={params.probeFreqHz} onChange={(e) => setParams((p) => ({ ...p, probeFreqHz: Number(e.target.value) }))} />
          </label>

          <div className="row">
            <button className="btn active" onClick={downloadPlt}>Export .plt ({pltBytes.length} B)</button>
            <button className="btn" onClick={sendToSimulator}>Send .plt to Simulator</button>
          </div>
          {sendStatus && <div className="mono" style={{ color: 'var(--accent)' }}>{sendStatus}</div>}
        </div>

        <div className="card">
          <h3><span>{solved.title}</span><span className="mono">{solved.metricLabel}</span></h3>
          <svg viewBox="0 0 100 100" style={{ width: '100%', maxWidth: 360, margin: '0 auto', background: isDark ? '#0d1116' : '#faf7f1', borderRadius: 12, border: '1px solid var(--border-mid)' }}>
            {solved.polylines.map((poly, pi) => (
              <polyline key={pi} fill="none" stroke={pi === 0 ? '#64748b' : (isDark ? '#4fbfa7' : '#1b5e52')} strokeWidth={pi === 0 ? 0.9 : 1.8} points={poly.map(([x, y]) => `${x},${100 - y}`).join(' ')} />
            ))}
          </svg>
          <div className="mono row" style={{ justifyContent: 'space-between', color: 'var(--muted)' }}>
            <span>Y:[{solved.yMinLabel}..{solved.yMaxLabel}] · {solved.xLabel}</span>
            <span>|H|={solved.mag.toFixed(2)} angle={solved.phaseDeg.toFixed(1)} deg</span>
          </div>
        </div>

        <div className="card">
          <h3><span>2. ULN2003 Vce(sat), Flyback &amp; 500ms Cutoff</span></h3>
          <label className="mono row" style={{ justifyContent: 'space-between' }}>
            <span>Coil Load I_C ({loadCurrentMa} mA)</span>
            <input type="range" min={100} max={500} step={20} value={loadCurrentMa} onChange={(e) => setLoadCurrentMa(Number(e.target.value))} />
          </label>
          <div className="wire-item mono">
            <div>V_supply = 5.00 V · V_CE(sat) = {vceSat.toFixed(2)} V (Darlington pair)</div>
            <div style={{ color: 'var(--brass)' }}>Effective Coil Voltage = {vCoil.toFixed(2)} V · Driver Heat = {pLossMw} mW</div>
            <div>Flyback Clamp Diode: limits L*dI/dt spike to 5.7 V (vs &gt;40 V unclamped).</div>
          </div>
          <div className="row">
            <button className={`btn${coilOn ? ' active' : ''}`} onClick={() => setCoilOn((c) => !c)}>
              {coilOn ? 'Coil Energized (500ms auto-cutoff active)' : 'Idle Cutoff (0 mA, cool)'}
            </button>
          </div>
          <div className="mono" style={{ color: coilOn ? 'var(--copper)' : 'var(--accent)' }}>
            {coilOn ? 'Active phase: ~38.3 C; Firmware cuts off to 0 mA at 500 ms idle.' : 'Coils de-energized -> 0 mW static power, 28BYJ-48 gear hold prevents drift.'}
          </div>
        </div>
      </div>

      <div className="grid">
        <div className="card">
          <h3><span>3. 1000 uF Decoupling Cap Brownout Droop</span></h3>
          <div className="row">
            {([0, 100, 1000] as const).map((u) => (
              <button key={u} className={`btn${capUf === u ? ' active' : ''}`} onClick={() => setCapUf(u)}>{u} uF</button>
            ))}
          </div>
          <label className="mono row" style={{ justifyContent: 'space-between' }}>
            <span>3-Motor Surge ({surgeMa} mA)</span>
            <input type="range" min={400} max={2000} step={100} value={surgeMa} onChange={(e) => setSurgeMa(Number(e.target.value))} />
          </label>
          <svg viewBox="0 0 200 80" style={{ width: '100%', background: isDark ? '#0d1116' : '#faf7f1', borderRadius: 10, border: '1px solid var(--border-mid)' }}>
            <line x1={0} y1={80 - (2.85 / 5.5) * 80} x2={200} y2={80 - (2.85 / 5.5) * 80} stroke="#ef4444" strokeDasharray="4,3" strokeWidth={1} />
            <polyline
              fill="none"
              stroke={droop.brownout ? '#ef4444' : '#4fbfa7'}
              strokeWidth={2}
              points={droop.samplesV.map((v, i) => `${(i / (droop.samplesV.length - 1)) * 200},${80 - (v / 5.5) * 80}`).join(' ')}
            />
          </svg>
          <div className={`pill${droop.brownout ? ' err' : ' ok'}`}>
            Min 5V={droop.minRail5V.toFixed(2)}V · 3V3 LDO={droop.ldoOut3V3.toFixed(2)}V · {droop.brownout ? 'ESP32 BROWNOUT RESET!' : 'SAFE (>=2.85V)'}
          </div>
        </div>

        <div className="card" style={{ gridColumn: 'span 2' }}>
          <h3>
            <span>4. ADC1 Resistor-Ladder Tolerance (GPIO 1)</span>
            <span className="pill info">Simulated / Future HW</span>
          </h3>
          <div className="row mono">
            <label className="row"><span>Tolerance +/-{tolPct}%</span><input type="range" min={1} max={15} value={tolPct} onChange={(e) => setTolPct(Number(e.target.value))} /></label>
            <label className="row"><span>ADC Noise +/-{noiseCounts}</span><input type="range" min={0} max={100} step={5} value={noiseCounts} onChange={(e) => setNoiseCounts(Number(e.target.value))} /></label>
          </div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, 1fr)', gap: 6 }}>
            {adcHealth.map((k) => (
              <div key={k.key} className="wire-item mono" style={{ borderColor: k.ok ? 'var(--accent)' : 'var(--err)' }}>
                <strong>Key {k.key}</strong> · <span style={{ color: k.ok ? 'var(--accent)' : 'var(--err)' }}>{k.ok ? 'PASS' : 'MISREAD'}</span>
                <div style={{ color: 'var(--muted)' }}>[{k.worstLow}..{k.worstHigh}]</div>
              </div>
            ))}
          </div>
        </div>
      </div>
    </div>
  );
}