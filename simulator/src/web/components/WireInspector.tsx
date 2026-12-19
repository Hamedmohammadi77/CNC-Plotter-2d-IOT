import { useState } from 'react';
import type { WireLogEntry } from '../types';

export function WireInspector({ entries, onClear }: { entries: WireLogEntry[]; onClear: () => void }) {
  const [hideNoise, setHideNoise] = useState(true);
  const filtered = entries
    .filter((e) => !hideNoise || !e.crcValid || (e.msgType !== 0x81 && e.msgType !== 0x07 && e.msgType !== 0x84))
    .slice()
    .reverse()
    .slice(0, 60);

  return (
    <div className="card">
      <h3>
        <span>Wire Inspector ({filtered.length})</span>
        <span className="row">
          <button className={`btn${hideNoise ? ' active' : ''}`} onClick={() => setHideNoise((v) => !v)}>Hide 20Hz</button>
          <button className="btn" onClick={onClear}>Clear</button>
        </span>
      </h3>
      <div className="wire-list">
        {filtered.length === 0 ? (
          <div className="mono" style={{ color: '#94a3b8' }}>Waiting for binary frames on :8080/ws...</div>
        ) : (
          filtered.map((e) => (
            <div key={e.id} className={`wire-item${e.crcValid ? '' : ' bad'}`}>
              <div className="row mono" style={{ justifyContent: 'space-between' }}>
                <span style={{ color: !e.crcValid ? '#ef4444' : e.dir === 'RX' ? '#38bdf8' : '#22c55e', fontWeight: 700 }}>
                  {e.dir} {e.summary}
                </span>
                <span style={{ color: '#94a3b8' }}>{e.bytes}B {e.crcValid ? 'OK' : 'BAD CRC'}</span>
              </div>
              <div className="mono" style={{ color: '#64748b', wordBreak: 'break-all' }}>{e.hex}</div>
            </div>
          ))
        )}
      </div>
    </div>
  );
}