import { useEffect, useMemo, useRef, useState } from 'react';
import { HALF_STEP_PHASES } from '../components/plotter3d/parts/Uln2003Board';
import { MotionCmd, MotionFlags, MsgType, PROTO } from '../../protocol/constants';
import { toHexUpper } from '../../protocol/crc8';
import { encodeDownstream } from '../../protocol/messageCodec';
import type { MonitorSnapshot, StrokeRecord, WireLogEntry } from '../types';

interface HouseStep {
  seqId: number;
  label: string;
  cmd: number;
  flags: number;
  xMm: number;
  yMm: number;
  zMm: number;
  delayUs: number;
  penDown: boolean;
  dxSteps: number;
  dySteps: number;
  backlashX: boolean;
  backlashY: boolean;
  phaseIdx: number;
  hex: string;
  crcHex: string;
}

const PIPELINE_STAGES = [
  '1. Photo',
  '2. Vector',
  '3. Filters',
  '4. 0.01mm',
  '5. Bin+CRC8',
  '6. 32-Slot Credit',
  '7. Core 0 WS',
  '8. Ring Buf',
  '9. Core 1 Bresh/BL',
  '10. ULN2003',
  '11. Ink',
] as const;

const STEPS_PER_MM = 65.19;

function buildHousePackets(): HouseStep[] {
  const spec: Array<{ label: string; cmd: number; flags: number; x: number; y: number; z: number; delayUs: number; penDown: boolean }> = [
    { label: 'Rapid to Eave (20,55)', cmd: MotionCmd.RAPID_MOVE, flags: 0, x: 20, y: 55, z: 5, delayUs: 1000, penDown: false },
    { label: 'Pen Down (Z=0)', cmd: MotionCmd.PEN_DOWN, flags: 0, x: 20, y: 55, z: 0, delayUs: 2000, penDown: true },
    { label: 'Roof Left -> (45,78)', cmd: MotionCmd.LINEAR_MOVE, flags: 0, x: 45, y: 78, z: 0, delayUs: 1500, penDown: true },
    { label: 'Roof Right -> (70,55)', cmd: MotionCmd.LINEAR_MOVE, flags: 0, x: 70, y: 55, z: 0, delayUs: 1500, penDown: true },
    { label: 'Ceiling Beam -> (20,55)', cmd: MotionCmd.LINEAR_MOVE, flags: 0, x: 20, y: 55, z: 0, delayUs: 1500, penDown: true },
    { label: 'Left Wall -> (20,20)', cmd: MotionCmd.LINEAR_MOVE, flags: 0, x: 20, y: 20, z: 0, delayUs: 1500, penDown: true },
    { label: 'Floor -> (70,20)', cmd: MotionCmd.LINEAR_MOVE, flags: 0, x: 70, y: 20, z: 0, delayUs: 1500, penDown: true },
    { label: 'Right Wall + END_JOB', cmd: MotionCmd.LINEAR_MOVE, flags: MotionFlags.END_JOB, x: 70, y: 55, z: 0, delayUs: 1500, penDown: true },
  ];

  let prevX = 0;
  let prevY = 0;
  let lastDirX = 0;
  let lastDirY = 0;
  let cumSteps = 0;

  return spec.map((s, idx) => {
    const seqId = idx + 1;
    const raw = encodeDownstream({
      kind: 'motion',
      payload: {
        seqId,
        cmd: s.cmd,
        flags: s.flags,
        targetX: Math.round(s.x * 100),
        targetY: Math.round(s.y * 100),
        targetZ: Math.round(s.z * 100),
        stepDelayUs: s.delayUs,
      },
    });
    const dxSteps = Math.round((s.x - prevX) * STEPS_PER_MM);
    const dySteps = Math.round((s.y - prevY) * STEPS_PER_MM);
    const dirX = dxSteps === 0 ? 0 : dxSteps > 0 ? 1 : -1;
    const dirY = dySteps === 0 ? 0 : dySteps > 0 ? 1 : -1;
    const backlashX = dirX !== 0 && lastDirX !== 0 && dirX !== lastDirX;
    const backlashY = dirY !== 0 && lastDirY !== 0 && dirY !== lastDirY;
    if (dirX !== 0) lastDirX = dirX;
    if (dirY !== 0) lastDirY = dirY;
    prevX = s.x;
    prevY = s.y;
    cumSteps += Math.abs(dxSteps) + Math.abs(dySteps) + (backlashX ? 22 : 0) + (backlashY ? 22 : 0);
    const hex = toHexUpper(raw);
    return {
      seqId,
      label: s.label,
      cmd: s.cmd,
      flags: s.flags,
      xMm: s.x,
      yMm: s.y,
      zMm: s.z,
      delayUs: s.delayUs,
      penDown: s.penDown,
      dxSteps,
      dySteps,
      backlashX,
      backlashY,
      phaseIdx: cumSteps & 7,
      hex,
      crcHex: hex.slice(-2),
    };
  });
}

export function PipelinePage({
  snap,
  strokes,
  wireLog,
  isDark,
}: {
  snap: MonitorSnapshot;
  strokes: StrokeRecord[];
  wireLog: WireLogEntry[];
  isDark: boolean;
}) {
  const [mode, setMode] = useState<'house' | 'live'>('house');
  const [playing, setPlaying] = useState(false);
  const [speed, setSpeed] = useState<0.5 | 1 | 3>(1);
  const [stepIdx, setStepIdx] = useState(0);
  const [activeStage, setActiveStage] = useState(0);
  const canvasRef = useRef<HTMLCanvasElement | null>(null);

  const housePackets = useMemo(() => buildHousePackets(), []);
  const liveMotions = useMemo(
    () => wireLog.filter((w) => w.dir === 'RX' && w.msgType === MsgType.MOTION).slice(-24),
    [wireLog]
  );

  useEffect(() => {
    if (mode !== 'house' || !playing) return;
    const ms = Math.round(520 / speed);
    const id = window.setInterval(() => {
      setActiveStage((st) => {
        if (st < PIPELINE_STAGES.length - 1) return st + 1;
        setStepIdx((p) => {
          if (p < housePackets.length - 1) return p + 1;
          setPlaying(false);
          return p;
        });
        return 0;
      });
    }, ms);
    return () => clearInterval(id);
  }, [mode, playing, speed, housePackets.length]);

  const currentHouse = housePackets[stepIdx] ?? housePackets[0];

  useEffect(() => {
    const c = canvasRef.current;
    if (!c) return;
    const ctx = c.getContext('2d');
    if (!ctx) return;
    const w = c.width;
    const h = c.height;
    const pad = 18;
    const pw = w - pad * 2;
    const ph = h - pad * 2;
    const sx = (x: number) => pad + (x / 100) * pw;
    const sy = (y: number) => pad + ph - (y / 100) * ph;

    ctx.fillStyle = isDark ? '#0d1116' : '#faf7f1';
    ctx.fillRect(0, 0, w, h);
    ctx.strokeStyle = isDark ? '#1c252e' : '#e4ddd1';
    ctx.lineWidth = 1;
    for (let g = 0; g <= 100; g += 10) {
      ctx.beginPath(); ctx.moveTo(sx(g), pad); ctx.lineTo(sx(g), pad + ph); ctx.stroke();
      ctx.beginPath(); ctx.moveTo(pad, sy(g)); ctx.lineTo(pad + pw, sy(g)); ctx.stroke();
    }

    if (mode === 'house') {
      let px = 0;
      let py = 0;
      for (let i = 0; i <= stepIdx; i++) {
        const p = housePackets[i];
        const isCurrent = i === stepIdx;
        ctx.strokeStyle = isCurrent ? '#d8a85c' : p.penDown ? (isDark ? '#4fbfa7' : '#1b5e52') : 'rgba(224,148,77,0.5)';
        ctx.lineWidth = isCurrent ? 3.5 : p.penDown ? 2.2 : 1.2;
        ctx.setLineDash(p.penDown ? [] : [5, 4]);
        ctx.beginPath();
        ctx.moveTo(sx(px), sy(py));
        ctx.lineTo(sx(p.xMm), sy(p.yMm));
        ctx.stroke();
        if (p.backlashX || p.backlashY) {
          ctx.fillStyle = '#d8a85c';
          ctx.beginPath();
          ctx.arc(sx(px), sy(py), 4, 0, Math.PI * 2);
          ctx.fill();
        }
        px = p.xMm;
        py = p.yMm;
      }
      ctx.setLineDash([]);
      ctx.fillStyle = '#d8a85c';
      ctx.beginPath();
      ctx.arc(sx(currentHouse.xMm), sy(currentHouse.yMm), 5, 0, Math.PI * 2);
      ctx.fill();
    } else {
      for (const s of strokes) {
        ctx.strokeStyle = s.penDown ? (isDark ? '#4fbfa7' : '#1b5e52') : 'rgba(224,148,77,0.45)';
        ctx.lineWidth = s.penDown ? 2 : 1;
        ctx.setLineDash(s.penDown ? [] : [4, 4]);
        ctx.beginPath();
        ctx.moveTo(sx(s.x1Mm), sy(s.y1Mm));
        ctx.lineTo(sx(s.x2Mm), sy(s.y2Mm));
        ctx.stroke();
      }
      ctx.setLineDash([]);
      ctx.fillStyle = '#38bdf8';
      ctx.beginPath();
      ctx.arc(sx(snap.xMm), sy(snap.yMm), 5, 0, Math.PI * 2);
      ctx.fill();
    }
  }, [mode, stepIdx, housePackets, currentHouse, strokes, snap.xMm, snap.yMm, isDark]);

  const liveStageIdx = !snap.connected
    ? 0
    : snap.stateCode === 2
      ? (snap.coilMask !== 0 ? 9 : snap.freeSlots < 32 ? 8 : 7)
      : snap.stage === 'COMPLETE'
        ? 10
        : snap.stage === 'READY'
          ? 7
          : 6;
  const shownStage = mode === 'house' ? activeStage : liveStageIdx;
  const phaseMask = HALF_STEP_PHASES[currentHouse.phaseIdx];
  const creditUsed = mode === 'house' ? Math.min(PROTO.RING_CAP, stepIdx + 1) : 32 - snap.freeSlots;

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
      <div className="card">
        <h3>
          <span>End-to-End Plotter Pipeline Story</span>
          <span className="row">
            <button className={`btn${mode === 'house' ? ' active' : ''}`} onClick={() => setMode('house')}>Standalone House (8 pkts)</button>
            <button className={`btn${mode === 'live' ? ' active' : ''}`} onClick={() => { setPlaying(false); setMode('live'); }}>Live Android Mode</button>
          </span>
        </h3>

        <div className="stage-bar">
          {PIPELINE_STAGES.map((lbl, idx) => (
            <button
              key={lbl}
              type="button"
              className={`stage${idx === shownStage ? ' on' : ''}`}
              style={{ cursor: 'pointer' }}
              onClick={() => mode === 'house' && setActiveStage(idx)}
            >
              {lbl}
            </button>
          ))}
        </div>

        {mode === 'house' && (
          <div className="row" style={{ justifyContent: 'space-between' }}>
            <div className="row">
              <button className="btn active" onClick={() => setPlaying((p) => !p)}>{playing ? 'Pause' : 'Play'}</button>
              <button className="btn" onClick={() => { setPlaying(false); setStepIdx((i) => Math.max(0, i - 1)); setActiveStage(10); }}>Step -1</button>
              <button className="btn" onClick={() => { setPlaying(false); setStepIdx((i) => Math.min(housePackets.length - 1, i + 1)); setActiveStage(10); }}>Step +1</button>
              <button className="btn" onClick={() => { setPlaying(false); setStepIdx(0); setActiveStage(0); }}>Reset</button>
            </div>
            <div className="row">
              {([0.5, 1, 3] as const).map((sp) => (
                <button key={sp} className={`btn${speed === sp ? ' active' : ''}`} onClick={() => setSpeed(sp)}>{sp}x</button>
              ))}
            </div>
          </div>
        )}
      </div>

      <div className="grid">
        <div className="card">
          <h3>
            <span>{mode === 'house' ? `House Shape Ink (Pkt #${currentHouse.seqId}/${housePackets.length})` : 'Live Android Bed Trace'}</span>
            <span className="mono">Credit Window: {32 - creditUsed}/32 free</span>
          </h3>
          <canvas ref={canvasRef} width={440} height={440} style={{ width: '100%', maxWidth: 440, height: 'auto', margin: '0 auto', borderRadius: 12, border: '1px solid var(--border-mid)' }} />
          <div className="buf"><div style={{ width: `${(creditUsed / 32) * 100}%` }} /></div>
        </div>

        <div className="card">
          <h3>
            <span>{mode === 'house' ? 'Click Any MSG_MOTION Packet' : `Live Motion Frames (${liveMotions.length})`}</span>
          </h3>
          <div className="wire-list">
            {mode === 'house' ? (
              housePackets.map((p, idx) => (
                <div
                  key={p.seqId}
                  className="wire-item"
                  style={{ cursor: 'pointer', borderColor: idx === stepIdx ? 'var(--brass)' : undefined }}
                  onClick={() => { setPlaying(false); setStepIdx(idx); setActiveStage(4); }}
                >
                  <div className="row mono" style={{ justifyContent: 'space-between' }}>
                    <strong style={{ color: idx === stepIdx ? 'var(--brass)' : 'var(--accent)' }}>#{p.seqId} {p.label}</strong>
                    <span>CRC 0x{p.crcHex}</span>
                  </div>
                  <div className="mono" style={{ color: 'var(--muted)' }}>
                    ({Math.round(p.xMm * 100)}, {Math.round(p.yMm * 100)}, {Math.round(p.zMm * 100)}) · dx={p.dxSteps} dy={p.dySteps} st
                  </div>
                </div>
              ))
            ) : liveMotions.length === 0 ? (
              <div className="mono" style={{ color: 'var(--muted)' }}>Stream a job from Android on Page 1 to trace live packets here.</div>
            ) : (
              liveMotions.map((e) => (
                <div key={e.id} className="wire-item">
                  <div className="mono" style={{ color: 'var(--brass)', fontWeight: 700 }}>{e.summary}</div>
                  <div className="mono" style={{ color: 'var(--muted)', wordBreak: 'break-all' }}>{e.hex}</div>
                </div>
              ))
            )}
          </div>
        </div>

        <div className="card">
          <h3><span>Packet X-Ray: Wire, Core 1 &amp; ULN2003</span></h3>
          {mode === 'house' ? (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
              <div className="wire-item mono">
                <div><strong>1. Vector -&gt; 0.01 mm Fixed:</strong></div>
                <div>X={currentHouse.xMm} mm -&gt; {Math.round(currentHouse.xMm * 100)} · Y={currentHouse.yMm} mm -&gt; {Math.round(currentHouse.yMm * 100)} · Z={currentHouse.zMm} mm</div>
              </div>
              <div className="wire-item mono">
                <div><strong>2. Frame (19 B) + CRC-8/SMBUS:</strong></div>
                <div style={{ wordBreak: 'break-all', color: 'var(--brass)' }}>
                  {currentHouse.hex.slice(0, 8)} | {currentHouse.hex.slice(8, -2)} | <strong style={{ color: 'var(--accent)' }}>{currentHouse.crcHex}</strong>
                </div>
              </div>
              <div className="wire-item mono">
                <div><strong>3. Core 0 -&gt; Ring Buf -&gt; Core 1 Bresenham:</strong></div>
                <div>dx={currentHouse.dxSteps} st, dy={currentHouse.dySteps} st</div>
                <div>Backlash: X={currentHouse.backlashX ? '+22 st' : '0'} · Y={currentHouse.backlashY ? '+22 st' : '0'}</div>
              </div>
              <div className="wire-item mono">
                <div><strong>4. ULN2003 Coils (Phase #{currentHouse.phaseIdx}):</strong></div>
                <div className="row">
                  {['A', 'B', 'C', 'D'].map((coil, b) => (
                    <span key={coil} className={`pill${(phaseMask & (1 << b)) !== 0 ? ' ok' : ''}`}>{coil}:{(phaseMask & (1 << b)) !== 0 ? '1' : '0'}</span>
                  ))}
                </div>
              </div>
            </div>
          ) : (
            <div className="wire-item mono" style={{ display: 'flex', flexDirection: 'column', gap: 6 }}>
              <div>State: {snap.stateName} · Seq: {snap.lastAckSeq}</div>
              <div>Pos: ({snap.xMm.toFixed(2)}, {snap.yMm.toFixed(2)}, {snap.zMm.toFixed(2)}) mm</div>
              <div>Backlash Events: X={snap.backlashCountX} Y={snap.backlashCountY}</div>
              <div>Queue Free: {snap.freeSlots}/32 · HWM: {snap.debugTelem.queueHighWater}/32</div>
            </div>
          )}
        </div>
      </div>
    </div>
  );
}