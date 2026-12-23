import { useMemo, useState } from 'react';
import {
  buildSampleLuminanceGrid,
  decodeGaps,
  evaluateEightEngines,
  levenshteinMatrix,
  preprocessTokens,
  RANKER_PRESETS,
  type IrDoc,
  type RankerWeights,
  IrIndexEngine,
} from '../utils/irLabEngine';

const SAMPLE_CORPUS: IrDoc[] = [
  { id: 'doc1', title: 'RC Low-Pass Filter', body: 'Resistor and capacitor attenuate high frequency signals in Bode plots', tags: ['rc', 'bode', 'filter'] },
  { id: 'doc2', title: 'Series RLC Resonance', body: 'Inductor capacitor and resistor resonant frequency damping response', tags: ['rlc', 'step'] },
  { id: 'doc3', title: 'Inverting Op-Amp Gain', body: 'Operational amplifier with feedback resistor setting negative gain', tags: ['opamp', 'gain'] },
  { id: 'doc4', title: 'TOFU HMAC Security', body: 'Trust on first use pairing secret stored in NVS with HMAC SHA256', tags: ['tofu', 'hmac', 'security'] },
  { id: 'doc5', title: '28BYJ-48 Kinematics', body: 'Stepper motor half stepping driver ULN2003 with backlash compensation', tags: ['stepper', 'uln2003'] },
  { id: 'doc6', title: 'FDoG Comic Contours', body: 'Edge tangent flow contour vectorization for pen plotting', tags: ['vector', 'contour'] },
];

export function IrLabPage({ isDark }: { isDark: boolean }) {
  const [rawText, setRawText] = useState('Resistors and Capacitors filtering high frequencies!');
  const [query, setQuery] = useState('resistor AND capacitor');
  const [axisTermA, setAxisTermA] = useState('resistor');
  const [axisTermB, setAxisTermB] = useState('capacitor');
  const [wordA, setWordA] = useState('resister');
  const [wordB, setWordB] = useState('resistor');

  const [sampleKind, setSampleKind] = useState<'portrait' | 'circuit' | 'ring'>('portrait');
  const [presetKey, setPresetKey] = useState<string>('BALANCED');
  const [weights, setWeights] = useState<RankerWeights>(RANKER_PRESETS.BALANCED.weights);

  const index = useMemo(() => new IrIndexEngine(SAMPLE_CORPUS), []);
  const prep = useMemo(() => preprocessTokens(rawText), [rawText]);
  const searchRes = useMemo(() => index.search(query, axisTermA, axisTermB), [index, query, axisTermA, axisTermB]);
  const dp = useMemo(() => levenshteinMatrix(wordA.slice(0, 10), wordB.slice(0, 10)), [wordA, wordB]);
  const rankedEngines = useMemo(() => {
    const grid = buildSampleLuminanceGrid(sampleKind, 48);
    return evaluateEightEngines(grid, 48, weights);
  }, [sampleKind, weights]);

  const maxCoord = Math.max(1e-3, searchRes.qVecX, searchRes.qVecY, ...searchRes.hits.map((h) => Math.max(h.vecX, h.vecY)));

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <div className="grid">
        <div className="card">
          <h3><span>1. Preprocessing (Tokenize / Stop-Word / Stem)</span></h3>
          <input value={rawText} onChange={(e) => setRawText(e.target.value)} />
          <div className="wire-item mono">
            <div><strong>Raw:</strong> {prep.raw.join(' · ')}</div>
            <div><strong>No Stop-Words:</strong> {prep.noStop.join(' · ')}</div>
            <div style={{ color: 'var(--accent)' }}><strong>Porter Stems:</strong> {prep.stems.join(' · ')}</div>
          </div>

          <h3><span>2. Inverted Index (Gap-Encoded) + Boolean</span></h3>
          <div className="row">
            <input style={{ flex: 1 }} value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Query: AND / OR / NOT" />
            <button className="btn" onClick={() => setQuery('resister')}>Try Typo</button>
          </div>
          {searchRes.suggestion && (
            <button className="btn active" onClick={() => setQuery(searchRes.suggestion!)}>
              Did you mean: {searchRes.suggestion}?
            </button>
          )}
          <div className="wire-list" style={{ maxHeight: 170 }}>
            {Object.entries(index.gapIndex).slice(0, 10).map(([term, gaps]) => (
              <div key={term} className="wire-item mono row" style={{ justifyContent: 'space-between' }}>
                <strong>{term}</strong>
                <span style={{ color: 'var(--muted)' }}>gaps=[{gaps.join(',')}] -&gt; docs=[{decodeGaps(gaps).join(',')}]</span>
              </div>
            ))}
          </div>
        </div>

        <div className="card">
          <h3><span>3. TF-IDF + Cosine 2D Vector Angle</span></h3>
          <div className="row mono">
            <span>Axis X:</span><input style={{ width: 90 }} value={axisTermA} onChange={(e) => setAxisTermA(e.target.value)} />
            <span>Axis Y:</span><input style={{ width: 90 }} value={axisTermB} onChange={(e) => setAxisTermB(e.target.value)} />
          </div>
          <svg viewBox="0 0 220 180" style={{ width: '100%', maxWidth: 280, margin: '0 auto', background: isDark ? '#0d1116' : '#faf7f1', borderRadius: 12, border: '1px solid var(--border-mid)' }}>
            <line x1={24} y1={156} x2={206} y2={156} stroke="currentColor" strokeOpacity={0.3} />
            <line x1={24} y1={156} x2={24} y2={16} stroke="currentColor" strokeOpacity={0.3} />
            <line x1={24} y1={156} x2={24 + (searchRes.qVecX / maxCoord) * 165} y2={156 - (searchRes.qVecY / maxCoord) * 125} stroke="#d8a85c" strokeWidth={3} />
            {searchRes.hits.slice(0, 4).map((h, i) => (
              <g key={h.id}>
                <line x1={24} y1={156} x2={24 + (h.vecX / maxCoord) * 165} y2={156 - (h.vecY / maxCoord) * 125} stroke="#4fbfa7" strokeWidth={2} strokeOpacity={0.85 - i * 0.15} />
                <text x={28 + (h.vecX / maxCoord) * 165} y={152 - (h.vecY / maxCoord) * 125} fill="#4fbfa7" fontSize="9">{h.id}</text>
              </g>
            ))}
            <text x={140} y={170} fill="currentColor" fontSize="9">{axisTermA}</text>
            <text x={6} y={24} fill="currentColor" fontSize="9">{axisTermB}</text>
          </svg>
          <div className="wire-list" style={{ maxHeight: 130 }}>
            {searchRes.hits.map((h) => (
              <div key={h.id} className="wire-item mono row" style={{ justifyContent: 'space-between' }}>
                <strong>{h.id} · {SAMPLE_CORPUS.find((d) => d.id === h.id)?.title}</strong>
                <span style={{ color: 'var(--accent)' }}>cos={h.score.toFixed(3)}</span>
              </div>
            ))}
          </div>
        </div>

        <div className="card">
          <h3><span>4. Levenshtein DP Matrix</span></h3>
          <div className="row mono">
            <input style={{ flex: 1 }} value={wordA} onChange={(e) => setWordA(e.target.value)} />
            <span>vs</span>
            <input style={{ flex: 1 }} value={wordB} onChange={(e) => setWordB(e.target.value)} />
            <span className="pill ok">dist={dp[dp.length - 1][dp[0].length - 1]}</span>
          </div>
          <div style={{ overflowX: 'auto' }}>
            <table className="mono" style={{ borderCollapse: 'collapse', width: '100%', textAlign: 'center' }}>
              <thead>
                <tr>
                  <th></th><th>#</th>
                  {[...wordB.slice(0, 10)].map((ch, j) => <th key={j} style={{ color: 'var(--brass)', padding: 3 }}>{ch}</th>)}
                </tr>
              </thead>
              <tbody>
                {dp.map((row, i) => (
                  <tr key={i}>
                    <th style={{ color: 'var(--brass)', padding: 3 }}>{i === 0 ? '#' : wordA[i - 1]}</th>
                    {row.map((val, j) => (
                      <td key={j} style={{ border: '1px solid var(--border-br)', padding: 3, background: i === dp.length - 1 && j === row.length - 1 ? 'var(--accent-bg)' : undefined }}>
                        {val}
                      </td>
                    ))}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      </div>

      <div className="card">
        <h3>
          <span>5. 8-Algorithm Image Ranker (Fast Preview Approx.; Android runs full 2-Opt / Eikonal / ETF)</span>
          <span className="row">
            {(['portrait', 'circuit', 'ring'] as const).map((k) => (
              <button key={k} className={`btn${sampleKind === k ? ' active' : ''}`} onClick={() => setSampleKind(k)}>{k}</button>
            ))}
          </span>
        </h3>

        <div className="row">
          {Object.entries(RANKER_PRESETS).map(([k, p]) => (
            <button key={k} className={`btn${presetKey === k ? ' active' : ''}`} onClick={() => { setPresetKey(k); setWeights(p.weights); }}>{p.label}</button>
          ))}
        </div>

        <div className="row mono" style={{ justifyContent: 'space-between' }}>
          {(['fidelity', 'edges', 'liftEfficiency', 'speed', 'inkEconomy', 'smudgeSafety'] as const).map((k) => (
            <label key={k} className="row" style={{ gap: 4 }}>
              <span>{k} ({weights[k].toFixed(2)})</span>
              <input type="range" min={0} max={1} step={0.02} value={weights[k]} onChange={(e) => { setPresetKey('CUSTOM'); setWeights((w) => ({ ...w, [k]: Number(e.target.value) })); }} />
            </label>
          ))}
        </div>

        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(170px, 1fr))', gap: 10 }}>
          {rankedEngines.map((eng, idx) => (
            <div key={eng.id} className="wire-item" style={{ borderColor: idx === 0 ? 'var(--brass)' : undefined }}>
              <div className="row mono" style={{ justifyContent: 'space-between' }}>
                <strong style={{ color: idx === 0 ? 'var(--brass)' : 'var(--text)' }}>#{idx + 1} {eng.name}</strong>
                <span style={{ color: 'var(--accent)' }}>{Math.round(eng.score * 100)}%</span>
              </div>
              <svg viewBox="0 0 100 100" style={{ width: '100%', height: 96, background: isDark ? '#0d1116' : '#faf7f1', borderRadius: 8, margin: '6px 0' }}>
                {eng.lines.map((poly, pi) => (
                  <polyline key={pi} fill="none" stroke={isDark ? '#4fbfa7' : '#1b5e52'} strokeWidth={1.6} points={poly.map(([x, y]) => `${x},${100 - y}`).join(' ')} />
                ))}
              </svg>
              <div className="mono" style={{ color: 'var(--muted)' }}>Lifts:{eng.lifts} · ~{eng.estSec}s</div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
}