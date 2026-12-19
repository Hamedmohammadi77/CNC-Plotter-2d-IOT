import { useEffect, useRef, useState } from 'react';
import type { BacklashMarker, MonitorSnapshot, StrokeRecord } from '../types';

export function BedCanvas({
  snap,
  strokes,
  backlash,
  isDark,
  onClear
}: {
  snap: MonitorSnapshot;
  strokes: StrokeRecord[];
  backlash: BacklashMarker[];
  isDark: boolean;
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

    const bg = isDark ? '#0d1116' : '#faf7f1';
    const grid = isDark ? '#1c252e' : '#e4ddd1';
    const tick = isDark ? '#d8a85c' : '#ae7e3a';
    const ink = isDark ? '#4fbfa7' : '#1b5e52';
    const inkHeavy = isDark ? '#f4f1ec' : '#1b1613';
    const travel = isDark ? 'rgba(224, 148, 77, 0.55)' : 'rgba(184, 107, 43, 0.55)';
    const penDownCol = isDark ? '#4fbfa7' : '#1b5e52';
    const penUpCol = isDark ? '#e0944d' : '#b86b2b';

    ctx.fillStyle = bg;
    ctx.fillRect(0, 0, w, h);
    ctx.strokeStyle = grid;
    ctx.lineWidth = 1;
    for (let gx = 0; gx <= mx + 0.01; gx += 10) {
      ctx.beginPath(); ctx.moveTo(sx(gx), pad); ctx.lineTo(sx(gx), pad + ph); ctx.stroke();
    }
    for (let gy = 0; gy <= my + 0.01; gy += 10) {
      ctx.beginPath(); ctx.moveTo(pad, sy(gy)); ctx.lineTo(pad + pw, sy(gy)); ctx.stroke();
    }
    ctx.strokeStyle = grid;
    ctx.lineWidth = 1.5;
    ctx.strokeRect(pad, pad, pw, ph);

    const tl = 10;
    ctx.strokeStyle = tick;
    ctx.lineWidth = 2;
    ctx.beginPath();
    ctx.moveTo(pad, pad + tl); ctx.lineTo(pad, pad); ctx.lineTo(pad + tl, pad);
    ctx.moveTo(pad + pw - tl, pad); ctx.lineTo(pad + pw, pad); ctx.lineTo(pad + pw, pad + tl);
    ctx.moveTo(pad, pad + ph - tl); ctx.lineTo(pad, pad + ph); ctx.lineTo(pad + tl, pad + ph);
    ctx.moveTo(pad + pw - tl, pad + ph); ctx.lineTo(pad + pw, pad + ph); ctx.lineTo(pad + pw, pad + ph - tl);
    ctx.stroke();

    for (const s of strokes) {
      if (s.penDown) {
        const p = Math.min(1, Math.max(0, -s.zMm));
        ctx.strokeStyle = p > 0.35 ? inkHeavy : ink;
        ctx.lineWidth = 1.6 + p * 2.2;
        ctx.setLineDash([]);
        ctx.beginPath(); ctx.moveTo(sx(s.x1Mm), sy(s.y1Mm)); ctx.lineTo(sx(s.x2Mm), sy(s.y2Mm)); ctx.stroke();
      } else if (showTravel) {
        ctx.strokeStyle = travel;
        ctx.lineWidth = 1.2;
        ctx.setLineDash([5, 4]);
        ctx.beginPath(); ctx.moveTo(sx(s.x1Mm), sy(s.y1Mm)); ctx.lineTo(sx(s.x2Mm), sy(s.y2Mm)); ctx.stroke();
      }
    }
    ctx.setLineDash([]);

    if (showBacklash) {
      ctx.fillStyle = tick;
      for (const b of backlash) {
        ctx.beginPath(); ctx.arc(sx(b.xMm), sy(b.yMm), 2.5, 0, Math.PI * 2); ctx.fill();
      }
    }

    const px = sx(Math.min(mx, Math.max(0, snap.xMm)));
    const py = sy(Math.min(my, Math.max(0, snap.yMm)));
    const col = snap.penDown ? penDownCol : penUpCol;
    ctx.strokeStyle = col;
    ctx.lineWidth = 1.5;
    ctx.beginPath(); ctx.moveTo(px - 10, py); ctx.lineTo(px + 10, py); ctx.moveTo(px, py - 10); ctx.lineTo(px, py + 10); ctx.stroke();
    ctx.fillStyle = col;
    ctx.beginPath(); ctx.arc(px, py, 5, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = '#fff';
    ctx.beginPath(); ctx.arc(px, py, 2, 0, Math.PI * 2); ctx.fill();
  }, [snap, strokes, backlash, showTravel, showBacklash, isDark]);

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