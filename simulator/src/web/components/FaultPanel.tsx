import type { MonitorCommand, MonitorSnapshot } from '../types';

export function FaultPanel({ snap, send }: { snap: MonitorSnapshot; send: (c: MonitorCommand) => void }) {
  return (
    <div className="card">
      <h3>Profile & Fault Injection</h3>
      <div className="row">
        <button className={`btn${snap.profile === 'CORE' ? ' active' : ''}`} onClick={() => send({ cmd: 'setProfile', profile: 'CORE' })}>CORE (Open)</button>
        <button className={`btn${snap.profile === 'FULL' ? ' active' : ''}`} onClick={() => send({ cmd: 'setProfile', profile: 'FULL' })}>FULL (HMAC)</button>
      </div>
      <div className="row">
        {([1, 10, 200] as const).map((sp) => (
          <button key={sp} className={`btn${snap.speed === sp ? ' active' : ''}`} onClick={() => send({ cmd: 'setSpeed', speed: sp })}>
            {sp === 200 ? 'Instant' : `${sp}x`}
          </button>
        ))}
      </div>
      <div className="row">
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
      {snap.lastChiptune && <div className="mono" style={{ color: 'var(--muted)' }}>Last Jingle ID: {snap.lastChiptune.id}</div>}
    </div>
  );
}