import { useEffect, useRef, useState } from 'react';
import type { BacklashMarker, MonitorSnapshot, StrokeRecord } from '../types';

export function BedCanvas({
  snap,
  strokes,
  backlash,
  onClear
}: {
  snap: MonitorSnapshot;
  strokes: StrokeRecord[];
  backlash: BacklashMarker[];
  onClear: () => void;
}) {
  const ref = useRef<HTMLCanvasElement | null>(null);
  const [showTravel, setShowTravel] = useState(true);
  const [showBacklash, setShowBacklash] = useState(true);

  useEffect(() => {
    const c = ref.current;
    if (!c) return;
    const rect = c.getBoundingClientRect();
    const dpr = window.devicePixelRatio || 1;
    c.width = Math.max(1, Math.floor(rect.width * dpr));
    c.height = Math.max(1, Math.floor(rect.height * dpr));
    const ctx = c.getContext('2d');
    if (!ctx) return;
    ctx.scale(dpr, dpr);
    const w = rect.width;
    const h = rect.height;
    const pad = 16;
    const pw = Math.max(1, w - pad * 2);
    const ph = Math.max(1, h - pad * 2);
    const mx = Math.max(1, snap.bedMaxXMm);
    const my = Math.max(1, snap.bedMaxYMm);
    const sx = (x: number) => pad + (x / mx) * pw;
    const sy = (y: number) => pad + ph - (y / my) * ph;

    ctx.fillStyle = '#050a14';
    ctx.fillRect(0, 0, w, h);
    ctx.strokeStyle = '#1e293b';
    ctx.lineWidth = 1;
    for (let gx = 0; gx <= mx + 0.01; gx += 10) {
      ctx.beginPath(); ctx.moveTo(sx(gx), pad); ctx.lineTo(sx(gx), pad + ph); ctx.stroke();
    }
    for (let gy = 0; gy <= my + 0.01; gy += 10) {
      ctx.beginPath(); ctx.moveTo(pad, sy(gy)); ctx.lineTo(pad + pw, sy(gy)); ctx.stroke();
    }
    ctx.strokeStyle = '#334155';
    ctx.lineWidth = 2;
    ctx.strokeRect(pad, pad, pw, ph);

    for (const s of strokes) {
      if (s.penDown) {
        const p = Math.min(1, Math.max(0, -s.zMm));
        ctx.strokeStyle = p > 0.3 ? '#22c55e' : '#38bdf8';
        ctx.lineWidth = 1.6 + p * 2.2;
        ctx.setLineDash([]);
        ctx.beginPath(); ctx.moveTo(sx(s.x1Mm), sy(s.y1Mm)); ctx.lineTo(sx(s.x2Mm), sy(s.y2Mm)); ctx.stroke();
      } else if (showTravel) {
        ctx.strokeStyle = 'rgba(245, 158, 11, 0.45)';
        ctx.lineWidth = 1;
        ctx.setLineDash([5, 4]);
        ctx.beginPath(); ctx.moveTo(sx(s.x1Mm), sy(s.y1Mm)); ctx.lineTo(sx(s.x2Mm), sy(s.y2Mm)); ctx.stroke();
      }
    }
    ctx.setLineDash([]);

    if (showBacklash) {
      ctx.fillStyle = '#d946ef';
      for (const b of backlash) {
        ctx.beginPath(); ctx.arc(sx(b.xMm), sy(b.yMm), 2.5, 0, Math.PI * 2); ctx.fill();
      }
    }

    const px = sx(Math.min(mx, Math.max(0, snap.xMm)));
    const py = sy(Math.min(my, Math.max(0, snap.yMm)));
    const col = snap.penDown ? '#22c55e' : '#f59e0b';
    ctx.strokeStyle = col;
    ctx.lineWidth = 1.5;
    ctx.beginPath(); ctx.moveTo(px - 10, py); ctx.lineTo(px + 10, py); ctx.moveTo(px, py - 10); ctx.lineTo(px, py + 10); ctx.stroke();
    ctx.fillStyle = col;
    ctx.beginPath(); ctx.arc(px, py, 5, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = '#fff';
    ctx.beginPath(); ctx.arc(px, py, 2, 0, Math.PI * 2); ctx.fill();
  }, [snap, strokes, backlash, showTravel, showBacklash]);

  const used = 32 - snap.freeSlots;
  return (
    <div className="card">
      <h3>
        <span>Plotter Bed ({snap.bedMaxXMm}x{snap.bedMaxYMm} mm)</span>
        <span className="row">
          <button className={`btn${showTravel ? ' active' : ''}`} onClick={() => setShowTravel((v) => !v)}>Travel</button>
          <button className={`btn${showBacklash ? ' active' : ''}`} onClick={() => setShowBacklash((v) => !v)}>Backlash</button>
          <button className="btn" onClick={onClear}>Clear</button>
        </span>
      </h3>
      <div className="canvas-wrap"><canvas ref={ref} style={{ width: '100%', height: '100%', display: 'block' }} /></div>
      <div className="row mono">
        <span className={`pill${snap.coilMask & 1 ? ' ok' : ''}`}>X</span>
        <span className={`pill${snap.coilMask & 2 ? ' ok' : ''}`}>Y</span>
        <span className={`pill${snap.coilMask & 4 ? ' ok' : ''}`}>Z</span>
        <span className={`pill${snap.penDown ? ' ok' : ' warn'}`}>{snap.penDown ? 'PEN DOWN' : 'PEN UP'}</span>
        {snap.dryRun && <span className="pill warn">DRY-RUN</span>}
        {snap.zeroed && <span className="pill info">ZEROED</span>}
        <span>BL X:{snap.backlashCountX} Y:{snap.backlashCountY}</span>
        <span>BUF {used}/32</span>
      </div>
      <div className="buf"><div style={{ width: `${(used / 32) * 100}%` }} /></div>
    </div>
  );
}