import type { MonitorCommand, MonitorSnapshot } from '../types';

export function StoragePanel({ snap, send }: { snap: MonitorSnapshot; send: (c: MonitorCommand) => void }) {
  return (
    <div className="card">
      <h3>
        <span>LittleFS (data/plt)</span>
        <span className="mono">{Math.round(snap.fsFreeBytes / 1024)} KB free</span>
      </h3>
      {snap.files.length === 0 ? (
        <div className="mono" style={{ color: 'var(--muted)' }}>No .plt files uploaded yet.</div>
      ) : (
        snap.files.map((f) => (
          <div key={f.name} className="wire-item row" style={{ justifyContent: 'space-between' }}>
            <div>
              <div className="mono" style={{ fontWeight: 700 }}>{f.name}</div>
              <div className="mono" style={{ color: 'var(--muted)' }}>{f.size}B | {f.packets} pkts | {(f.bounds_x / 100).toFixed(1)}x{(f.bounds_y / 100).toFixed(1)}mm</div>
            </div>
            <div className="row">
              <button className="btn" onClick={() => send({ cmd: 'runFile', name: f.name })}>Run</button>
              <button className="btn danger" onClick={() => send({ cmd: 'deleteFile', name: f.name })}>Del</button>
            </div>
          </div>
        ))
      )}
    </div>
  );
}