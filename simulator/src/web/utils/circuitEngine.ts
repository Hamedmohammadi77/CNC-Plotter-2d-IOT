import { MotionCmd, MotionFlags, PROTO } from '../../protocol/constants';
import { encodeDownstream } from '../../protocol/messageCodec';
import { encodePlt } from '../../protocol/pltCodec';
import type { PlotterFrame } from '../../protocol/types';

export type CircuitTopology =
  | 'RC_LOW_PASS'
  | 'RC_HIGH_PASS'
  | 'SERIES_RLC'
  | 'INVERTING_OPAMP'
  | 'NON_INVERTING_OPAMP'
  | 'THEVENIN_MAX_POWER';

export type CircuitPlotKind = 'BODE' | 'STEP' | 'PHASOR';

export interface CircuitParams {
  topology: CircuitTopology;
  plotKind: CircuitPlotKind;
  rOhm: number;
  r2Ohm: number;
  cFarad: number;
  lHenry: number;
  vThevenin: number;
  gbwHz: number;
  probeFreqHz: number;
}

export interface CircuitPlotResult {
  title: string;
  polylines: Array<Array<[number, number]>>;
  xLabel: string;
  yMinLabel: string;
  yMaxLabel: string;
  mag: number;
  phaseDeg: number;
  fcHz: number;
  metricLabel: string;
}

export function defaultCircuitParams(): CircuitParams {
  return {
    topology: 'RC_LOW_PASS',
    plotKind: 'BODE',
    rOhm: 10_000,
    r2Ohm: 100_000,
    cFarad: 100e-9,
    lHenry: 10e-3,
    vThevenin: 5,
    gbwHz: 1_000_000,
    probeFreqHz: 159.2,
  };
}

export function transferComplex(p: CircuitParams, freqHz: number): [number, number] {
  const w = 2 * Math.PI * Math.max(1e-3, freqHz);
  const r = Math.max(1, p.rOhm);
  const r2 = Math.max(1, p.r2Ohm);
  const c = Math.max(1e-12, p.cFarad);
  const l = Math.max(1e-9, p.lHenry);
  switch (p.topology) {
    case 'RC_LOW_PASS': { const d = 1 + (w * r * c) ** 2; return [1 / d, -(w * r * c) / d]; }
    case 'RC_HIGH_PASS': { const x = w * r * c; const d = 1 + x * x; return [(x * x) / d, x / d]; }
    case 'SERIES_RLC': { const imZ = w * l - 1 / (w * c); const d = r * r + imZ * imZ; return [(r * r) / d, (-r * imZ) / d]; }
    case 'INVERTING_OPAMP': { const g = -r2 / r; const fc = Math.max(1, p.gbwHz / (1 + r2 / r)); const x = freqHz / fc; const d = 1 + x * x; return [g / d, (-g * x) / d]; }
    case 'NON_INVERTING_OPAMP': { const g = 1 + r2 / r; const fc = Math.max(1, p.gbwHz / g); const x = freqHz / fc; const d = 1 + x * x; return [g / d, (-g * x) / d]; }
    case 'THEVENIN_MAX_POWER': { const rl = Math.max(1, freqHz); return [(p.vThevenin * p.vThevenin * rl) / (r + rl) ** 2, 0]; }
  }
}

export function solveCircuitPlot(p: CircuitParams): CircuitPlotResult {
  const x0 = 10;
  const y0 = 12;
  const w = 80;
  const h = 76;
  const r = Math.max(1, p.rOhm);
  const r2 = Math.max(1, p.r2Ohm);
  const c = Math.max(1e-12, p.cFarad);
  const l = Math.max(1e-9, p.lHenry);
  const [reP, imP] = transferComplex(p, p.probeFreqHz);
  const mag = Math.hypot(reP, imP);
  const phaseDeg = (Math.atan2(imP, reP) * 180) / Math.PI;
  const fcHz =
    p.topology === 'SERIES_RLC'
      ? 1 / (2 * Math.PI * Math.sqrt(l * c))
      : p.topology === 'INVERTING_OPAMP' || p.topology === 'NON_INVERTING_OPAMP'
        ? Math.max(1, p.gbwHz / (1 + r2 / r))
        : 1 / (2 * Math.PI * r * c);
  const pMaxMw = ((p.vThevenin * p.vThevenin) / (4 * r)) * 1000;
  const metricLabel =
    p.topology === 'THEVENIN_MAX_POWER'
      ? `Ropt=${(r / 1000).toFixed(1)}k Pmax=${pMaxMw.toFixed(2)}mW`
      : `fc=${fcHz.toFixed(1)} Hz`;

  const lines: Array<Array<[number, number]>> = [
    [[x0, y0 + h], [x0, y0], [x0 + w, y0]],
  ];

  if (p.plotKind === 'BODE') {
    const fMin = p.topology === 'THEVENIN_MAX_POWER' ? Math.max(1, r * 0.05) : 10;
    const fMax = p.topology === 'THEVENIN_MAX_POWER' ? r * 20 : 1_000_000;
    const lMin = Math.log10(fMin);
    const lMax = Math.log10(fMax);
    const n = 72;
    const xs: number[] = [];
    const ys: number[] = [];
    for (let i = 0; i <= n; i++) {
      const f = 10 ** (lMin + (i / n) * (lMax - lMin));
      const [re, im] = transferComplex(p, f);
      xs.push(Math.log10(f));
      ys.push(p.topology === 'THEVENIN_MAX_POWER' ? re : 20 * Math.log10(Math.max(1e-4, Math.hypot(re, im))));
    }
    const yMin = Math.min(...ys);
    const rawMax = Math.max(...ys);
    const yMax = rawMax - yMin < 1e-6 ? yMin + 1 : rawMax;
    lines.push(xs.map((xv, i) => [x0 + ((xv - lMin) / (lMax - lMin)) * w, y0 + ((ys[i] - yMin) / (yMax - yMin)) * h]));
    return {
      title: `${p.topology} ${p.topology === 'THEVENIN_MAX_POWER' ? 'POWER SWEEP' : 'BODE'}`,
      polylines: lines,
      xLabel: p.topology === 'THEVENIN_MAX_POWER' ? 'log10(RL Ohm)' : 'log10(f Hz)',
      yMinLabel: Math.abs(yMin) < 0.5 && yMin !== 0 ? yMin.toFixed(4) : yMin.toFixed(1),
      yMaxLabel: Math.abs(yMax) < 0.5 && yMax !== 0 ? yMax.toFixed(4) : yMax.toFixed(1),
      mag,
      phaseDeg,
      fcHz,
      metricLabel,
    };
  }

  if (p.plotKind === 'STEP') {
    const n = 72;
    if (p.topology === 'THEVENIN_MAX_POWER') {
      const ys: number[] = [];
      for (let i = 0; i <= n; i++) {
        const u = (i / n) * 2.0; // RL/Rth in [0..2], peak at u=1.0 (center)
        ys.push((p.vThevenin * p.vThevenin * u) / (r * (1 + u) ** 2));
      }
      const yMax = Math.max(1e-6, Math.max(...ys));
      lines.push(ys.map((y, i) => [x0 + (i / n) * w, y0 + (y / yMax) * h]));
      return {
        title: 'THEVENIN_MAX_POWER (RL/Rth)',
        polylines: lines,
        xLabel: 'RL / Rth (0..2, peak=1.0)',
        yMinLabel: '0.000W',
        yMaxLabel: `${yMax.toFixed(4)}W`,
        mag,
        phaseDeg,
        fcHz,
        metricLabel,
      };
    }

    const opAmpTau = 1 / (2 * Math.PI * fcHz);
    const tau = p.topology === 'INVERTING_OPAMP' || p.topology === 'NON_INVERTING_OPAMP'
      ? Math.max(1e-9, opAmpTau)
      : Math.max(1e-7, r * c);
    const wn = 1 / Math.sqrt(l * c);
    const zeta = (r / 2) * Math.sqrt(c / l);
    const tMax = p.topology === 'SERIES_RLC'
      ? zeta < 0.999 ? 6 * ((2 * l) / r) : zeta <= 1.001 ? 6 / wn : 5 / Math.max(1e-3, wn * (zeta - Math.sqrt(zeta * zeta - 1)))
      : 5 * tau;
    const ys: number[] = [];
    for (let i = 0; i <= n; i++) {
      const t = tMax * (i / n);
      let y = 0;
      if (p.topology === 'RC_LOW_PASS') y = 1 - Math.exp(-t / tau);
      else if (p.topology === 'RC_HIGH_PASS') y = Math.exp(-t / tau);
      else if (p.topology === 'SERIES_RLC') {
        if (zeta < 0.999) {
          const wd = wn * Math.sqrt(1 - zeta * zeta);
          y = 1 - Math.exp(-zeta * wn * t) * (Math.cos(wd * t) + (zeta / Math.sqrt(1 - zeta * zeta)) * Math.sin(wd * t));
        } else if (zeta <= 1.001) {
          y = 1 - Math.exp(-wn * t) * (1 + wn * t);
        } else {
          const sq = Math.sqrt(zeta * zeta - 1);
          const s1 = -wn * (zeta - sq);
          const s2 = -wn * (zeta + sq);
          y = 1 + (s2 * Math.exp(s1 * t) - s1 * Math.exp(s2 * t)) / (s1 - s2);
        }
      } else if (p.topology === 'INVERTING_OPAMP') y = (-r2 / r) * (1 - Math.exp(-t / tau));
      else y = (1 + r2 / r) * (1 - Math.exp(-t / tau));
      ys.push(y);
    }
    const yMin = Math.min(...ys);
    const rawMax = Math.max(...ys);
    const yMax = rawMax - yMin < 0.1 ? yMin + 1 : rawMax;
    lines.push(ys.map((y, i) => [x0 + (i / n) * w, y0 + ((y - yMin) / (yMax - yMin)) * h]));
    return { title: `${p.topology} STEP`, polylines: lines, xLabel: `Time (0..${tMax.toExponential(1)}s)`, yMinLabel: yMin.toFixed(2), yMaxLabel: yMax.toFixed(2), mag, phaseDeg, fcHz, metricLabel };
  }

  if (p.topology === 'THEVENIN_MAX_POWER') {
    const pMaxW = Math.max(1e-9, (p.vThevenin * p.vThevenin) / (4 * r));
    const norm = Math.max(0.02, Math.min(1, mag / pMaxW));
    const barY = y0 + h * 0.5;
    return {
      title: 'THEVENIN POWER BAR (Real W)',
      polylines: [
        [[x0, barY - 6], [x0 + w, barY - 6], [x0 + w, barY + 6], [x0, barY + 6], [x0, barY - 6]],
        [[x0, barY], [x0 + w * norm, barY]],
      ],
      xLabel: 'Real Power Ratio (RL=probe)',
      yMinLabel: '0W',
      yMaxLabel: `${pMaxW.toFixed(4)}W`,
      mag,
      phaseDeg: 0,
      fcHz,
      metricLabel,
    };
  }

  const cx = x0 + w * 0.5;
  const cy = y0 + h * 0.5;
  const rad = Math.min(w, h) * 0.42;
  const ang = (phaseDeg * Math.PI) / 180;
  const circle: Array<[number, number]> = Array.from({ length: 37 }, (_, i) => {
    const a = (2 * Math.PI * i) / 36;
    return [cx + rad * Math.cos(a), cy + rad * Math.sin(a)];
  });
  const maxRef =
    p.topology === 'INVERTING_OPAMP'
      ? Math.max(1, r2 / r)
      : p.topology === 'NON_INVERTING_OPAMP'
        ? Math.max(1, 1 + r2 / r)
        : 1;
  const normMag = Math.max(0.08, Math.min(1, mag / maxRef));
  const vx = cx + rad * 0.9 * normMag * Math.cos(ang);
  const vy = cy + rad * 0.9 * normMag * Math.sin(ang);
  const phasorPolys: Array<Array<[number, number]>> = [
    [[cx - rad, cy], [cx + rad, cy]],
    [[cx, cy - rad], [cx, cy + rad]],
    circle,
    [[cx, cy], [vx, vy]],
  ];
  return { title: `${p.topology} PHASOR`, polylines: phasorPolys, xLabel: 'Re', yMinLabel: '-1', yMaxLabel: '+1', mag, phaseDeg, fcHz, metricLabel };
}

export function polylinesToPlt(polylines: Array<Array<[number, number]>>): Uint8Array {
  const frames: PlotterFrame[] = [];
  let seq = 1;
  let maxX = 0;
  let maxY = 0;

  const pushMotion = (cmd: number, flags: number, xMm: number, yMm: number, zMm: number) => {
    const tx = Math.max(0, Math.min(10000, Math.round(xMm * 100)));
    const ty = Math.max(0, Math.min(10000, Math.round(yMm * 100)));
    const tz = Math.round(zMm * 100);
    maxX = Math.max(maxX, tx);
    maxY = Math.max(maxY, ty);
    const raw = encodeDownstream({
      kind: 'motion',
      payload: { seqId: seq++, cmd, flags, targetX: tx, targetY: ty, targetZ: tz, stepDelayUs: cmd === MotionCmd.RAPID_MOVE ? 1000 : 1500 },
    });
    frames.push({ magic: PROTO.MAGIC_DOWN, msgType: raw[2], payload: raw.slice(4, raw.length - 1) });
  };

  for (let pi = 0; pi < polylines.length; pi++) {
    const poly = polylines[pi];
    if (poly.length < 2) continue;
    pushMotion(MotionCmd.RAPID_MOVE, 0, poly[0][0], poly[0][1], 5);
    pushMotion(MotionCmd.PEN_DOWN, 0, poly[0][0], poly[0][1], 0);
    for (let i = 1; i < poly.length; i++) {
      const isEnd = pi === polylines.length - 1 && i === poly.length - 1;
      pushMotion(MotionCmd.LINEAR_MOVE, isEnd ? MotionFlags.END_JOB : 0, poly[i][0], poly[i][1], 0);
    }
  }
  return encodePlt(frames, maxX, maxY);
}

export const ADC_KEYPAD_WINDOWS: Array<{ min: number; max: number; key: string; ideal: number }> = [
  { min: 100, max: 250, key: '1', ideal: 175 }, { min: 251, max: 450, key: '2', ideal: 350 },
  { min: 451, max: 650, key: '3', ideal: 550 }, { min: 651, max: 850, key: 'A', ideal: 750 },
  { min: 851, max: 1050, key: '4', ideal: 950 }, { min: 1051, max: 1250, key: '5', ideal: 1150 },
  { min: 1251, max: 1450, key: '6', ideal: 1350 }, { min: 1451, max: 1650, key: 'B', ideal: 1550 },
  { min: 1651, max: 1850, key: '7', ideal: 1750 }, { min: 1851, max: 2050, key: '8', ideal: 1950 },
  { min: 2051, max: 2250, key: '9', ideal: 2150 }, { min: 2251, max: 2450, key: 'C', ideal: 2350 },
  { min: 2451, max: 2650, key: '*', ideal: 2550 }, { min: 2651, max: 2850, key: '0', ideal: 2750 },
  { min: 2851, max: 3050, key: '#', ideal: 2950 }, { min: 3051, max: 3350, key: 'D', ideal: 3200 },
];

export function decodeAdcKey(adcCount: number): string {
  for (const w of ADC_KEYPAD_WINDOWS) {
    if (adcCount >= w.min && adcCount <= w.max) return w.key;
  }
  return '?';
}

export function simulateDecouplingDroop(capUf: number, surgeMa: number, durationMs = 2.0): {
  minRail5V: number;
  ldoOut3V3: number;
  brownout: boolean;
  samplesV: number[];
} {
  const cFarad = Math.max(1e-6, capUf * 1e-6);
  const iAmps = surgeMa / 1000;
  const rPsu = 1.6;
  const tau = rPsu * cFarad;
  const pulseSec = 0.0008;
  const peakDroop = iAmps * rPsu * (1 - Math.exp(-pulseSec / tau));
  const samplesV: number[] = [];
  let minV = 5.0;
  const steps = 20;
  for (let i = 0; i <= steps; i++) {
    const t = (durationMs / 1000) * (i / steps);
    const droop = t <= pulseSec
      ? iAmps * rPsu * (1 - Math.exp(-t / tau))
      : peakDroop * Math.exp(-(t - pulseSec) / Math.max(0.0002, tau));
    const v5 = Math.max(1.2, 5.0 - droop);
    if (v5 < minV) minV = v5;
    samplesV.push(v5);
  }
  const ldoOut3V3 = Math.min(3.3, Math.max(0.8, minV - 1.0));
  return { minRail5V: minV, ldoOut3V3, brownout: ldoOut3V3 < 2.85, samplesV };
}
