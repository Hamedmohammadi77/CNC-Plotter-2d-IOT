export interface IrDoc {
  id: string;
  title: string;
  body: string;
  tags: string[];
}

export interface IrHit {
  id: string;
  score: number;
  vecX: number;
  vecY: number;
}

export const STOP_WORDS = new Set([
  'a', 'an', 'and', 'are', 'as', 'at', 'be', 'by', 'for', 'from',
  'in', 'is', 'it', 'not', 'of', 'on', 'or', 'that', 'the', 'to', 'with',
]);

function isCons(s: string, i: number): boolean {
  const ch = s[i];
  if (ch === 'a' || ch === 'e' || ch === 'i' || ch === 'o' || ch === 'u') return false;
  if (ch === 'y') return i === 0 || !isCons(s, i - 1);
  return true;
}

function hasVowel(s: string): boolean {
  for (let i = 0; i < s.length; i++) if (!isCons(s, i)) return true;
  return false;
}

function measure(s: string): number {
  let m = 0;
  let i = 0;
  while (i < s.length && isCons(s, i)) i++;
  while (i < s.length) {
    while (i < s.length && !isCons(s, i)) i++;
    if (i >= s.length) break;
    while (i < s.length && isCons(s, i)) i++;
    m++;
  }
  return m;
}

function endsCvc(s: string): boolean {
  const n = s.length;
  return n >= 3 && isCons(s, n - 1) && !isCons(s, n - 2) && isCons(s, n - 3) && !'wxy'.includes(s[n - 1]);
}

function clean1b(b: string): string {
  if (b.endsWith('at') || b.endsWith('bl') || b.endsWith('iz')) return b + 'e';
  if (b.length >= 2 && b[b.length - 1] === b[b.length - 2] && isCons(b, b.length - 1) && !'lsz'.includes(b[b.length - 1])) {
    return b.slice(0, -1);
  }
  return measure(b) === 1 && endsCvc(b) ? b + 'e' : b;
}

export function porterStem(raw: string): string {
  if (raw.length <= 2) return raw;
  let s = raw;
  if (s.endsWith('sses') || s.endsWith('ies')) s = s.slice(0, -2);
  else if (!s.endsWith('ss') && s.endsWith('s')) s = s.slice(0, -1);

  if (s.endsWith('eed')) { if (measure(s.slice(0, -3)) > 0) s = s.slice(0, -1); }
  else if (s.endsWith('ed') && hasVowel(s.slice(0, -2))) s = clean1b(s.slice(0, -2));
  else if (s.endsWith('ing') && hasVowel(s.slice(0, -3))) s = clean1b(s.slice(0, -3));

  if (s.endsWith('y') && hasVowel(s.slice(0, -1))) s = s.slice(0, -1) + 'i';

  const step2: Array<[string, string]> = [
    ['ational', 'ate'], ['tional', 'tion'], ['enci', 'ence'], ['anci', 'ance'],
    ['izer', 'ize'], ['ation', 'ate'], ['ator', 'ate'], ['alism', 'al'],
    ['iveness', 'ive'], ['fulness', 'ful'], ['ousness', 'ous'], ['aliti', 'al'],
    ['iviti', 'ive'], ['biliti', 'ble'],
  ];
  for (const [suf, rep] of step2) {
    if (s.endsWith(suf)) {
      const b = s.slice(0, -suf.length);
      if (measure(b) > 0) s = b + rep;
      break;
    }
  }
  for (const [suf, rep] of [['icate', 'ic'], ['ative', ''], ['alize', 'al'], ['iciti', 'ic'], ['ical', 'ic'], ['ful', ''], ['ness', '']] as const) {
    if (s.endsWith(suf)) {
      const b = s.slice(0, -suf.length);
      if (measure(b) > 0) s = b + rep;
      break;
    }
  }
  for (const suf of ['al', 'ance', 'ence', 'er', 'ic', 'able', 'ible', 'ant', 'ement', 'ment', 'ent', 'ion', 'ou', 'ism', 'ate', 'iti', 'ous', 'ive', 'ize']) {
    if (s.endsWith(suf)) {
      const b = s.slice(0, -suf.length);
      if (measure(b) > 1 && (suf !== 'ion' || b.endsWith('s') || b.endsWith('t'))) s = b;
      break;
    }
  }
  if (s.endsWith('e')) {
    const b = s.slice(0, -1);
    if (measure(b) > 1 || (measure(b) === 1 && !endsCvc(b))) s = b;
  }
  if (s.endsWith('ll') && measure(s.slice(0, -1)) > 1) s = s.slice(0, -1);
  return s;
}

export function preprocessTokens(text: string): { raw: string[]; noStop: string[]; stems: string[] } {
  const raw = text.toLowerCase().split(/[^a-z0-9]+/).filter((t) => t.length > 0);
  const noStop = raw.filter((t) => t.length >= 2 && !STOP_WORDS.has(t));
  const stems = noStop.map(porterStem);
  return { raw, noStop, stems };
}

export function encodeGaps(sortedIds: number[]): number[] {
  let prev = 0;
  return sortedIds.map((id) => { const g = id - prev; prev = id; return g; });
}

export function decodeGaps(gaps: number[]): number[] {
  let acc = 0;
  return gaps.map((g) => { acc += g; return acc; });
}

export function levenshteinMatrix(a: string, b: string): number[][] {
  const dp: number[][] = Array.from({ length: a.length + 1 }, () => Array(b.length + 1).fill(0));
  for (let i = 0; i <= a.length; i++) dp[i][0] = i;
  for (let j = 0; j <= b.length; j++) dp[0][j] = j;
  for (let i = 1; i <= a.length; i++) {
    for (let j = 1; j <= b.length; j++) {
      dp[i][j] = Math.min(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
    }
  }
  return dp;
}

export function levenshteinDistance(a: string, b: string): number {
  return levenshteinMatrix(a, b)[a.length][b.length];
}

export class IrIndexEngine {
  readonly docs: IrDoc[];
  readonly postings: Record<string, number[]> = {};
  readonly gapIndex: Record<string, number[]> = {};
  readonly idf: Record<string, number> = {};
  readonly tfVectors: Array<Record<string, number>> = [];
  readonly tfNorms: number[] = [];
  readonly vocab: string[];
  readonly stemToDisplay: Record<string, string> = {};

  constructor(docs: IrDoc[]) {
    this.docs = docs;
    const rawPost: Record<string, number[]> = {};
    const termFreqs: Array<Record<string, number>> = [];
    for (let idx = 0; idx < docs.length; idx++) {
      const tf: Record<string, number> = {};
      const { noStop } = preprocessTokens(`${docs[idx].title} ${docs[idx].body} ${docs[idx].tags.join(' ')}`);
      for (const w of noStop) {
        const term = porterStem(w);
        tf[term] = (tf[term] ?? 0) + 1;
        const prev = this.stemToDisplay[term];
        if (!prev || w.length < prev.length) this.stemToDisplay[term] = w;
      }
      termFreqs.push(tf);
      for (const term of Object.keys(tf)) {
        if (!rawPost[term]) rawPost[term] = [];
        rawPost[term].push(idx);
      }
    }
    const n = Math.max(1, docs.length);
    for (const [term, ids] of Object.entries(rawPost)) {
      this.postings[term] = ids;
      this.gapIndex[term] = encodeGaps(ids);
      this.idf[term] = Math.log((n + 1) / (ids.length + 1)) + 1;
    }
    for (let idx = 0; idx < docs.length; idx++) {
      const vec: Record<string, number> = {};
      let sumSq = 0;
      for (const [t, c] of Object.entries(termFreqs[idx])) {
        const w = (1 + Math.log(c)) * (this.idf[t] ?? 1);
        vec[t] = w;
        sumSq += w * w;
      }
      this.tfVectors.push(vec);
      this.tfNorms.push(Math.sqrt(sumSq));
    }
    this.vocab = Object.keys(this.postings).sort();
  }

  evaluateBoolean(query: string): Set<number> {
    const tokens = query.replace(/\(/g, ' ( ').replace(/\)/g, ' ) ').split(/\s+/).filter(Boolean);
    const allIds = new Set(this.docs.map((_, i) => i));
    let pos = 0;
    const posting = (word: string) => {
      const st = porterStem(word.toLowerCase().replace(/[^a-z0-9]/g, ''));
      const gaps = this.gapIndex[st];
      return new Set(gaps ? decodeGaps(gaps) : []);
    };
    const parseAtom = (): Set<number> => {
      if (pos >= tokens.length) return new Set();
      const tok = tokens[pos++];
      if (tok === '(') {
        const r = parseOr();
        if (pos < tokens.length && tokens[pos] === ')') pos++;
        return r;
      }
      return posting(tok);
    };
    const parseNot = (): Set<number> => {
      if (pos < tokens.length && tokens[pos].toUpperCase() === 'NOT') {
        pos++;
        const inner = parseNot();
        return new Set([...allIds].filter((id) => !inner.has(id)));
      }
      return parseAtom();
    };
    const parseAnd = (): Set<number> => {
      let l = parseNot();
      while (pos < tokens.length) {
        const next = tokens[pos];
        if (next === 'AND') { pos++; const r = parseNot(); l = new Set([...l].filter((x) => r.has(x))); }
        else if (next !== 'OR' && next !== ')') { const r = parseNot(); l = new Set([...l].filter((x) => r.has(x))); }
        else break;
      }
      return l;
    };
    const parseOr = (): Set<number> => {
      let l = parseAnd();
      while (pos < tokens.length && tokens[pos] === 'OR') {
        pos++;
        const r = parseAnd();
        l = new Set([...l, ...r]);
      }
      return l;
    };
    return parseOr();
  }

  search(rawQuery: string, axisTermA = 'resistor', axisTermB = 'capacitor'): {
    hits: IrHit[];
    suggestion: string | null;
    qVecX: number;
    qVecY: number;
  } {
    const trimmed = rawQuery.trim();
    const axA = porterStem(axisTermA.toLowerCase());
    const axB = porterStem(axisTermB.toLowerCase());
    if (!trimmed) {
      return {
        hits: this.docs.map((d, i) => ({ id: d.id, score: 1, vecX: this.tfVectors[i][axA] ?? 0, vecY: this.tfVectors[i][axB] ?? 0 })),
        suggestion: null,
        qVecX: 0,
        qVecY: 0,
      };
    }
    const isBool = /\b(AND|OR|NOT|not)\b/.test(trimmed);
    const candidates = isBool
      ? this.evaluateBoolean(trimmed)
      : (() => {
          const set = new Set<number>();
          for (const t of preprocessTokens(trimmed).stems) {
            const gaps = this.gapIndex[t];
            if (gaps) for (const id of decodeGaps(gaps)) set.add(id);
          }
          return set;
        })();

    const qTerms = preprocessTokens(trimmed.replace(/\b(AND|OR|NOT|not)\b/g, ' ')).stems;
    const qCounts: Record<string, number> = {};
    for (const t of qTerms) qCounts[t] = (qCounts[t] ?? 0) + 1;
    const qVec: Record<string, number> = {};
    let qSq = 0;
    for (const [t, c] of Object.entries(qCounts)) {
      const w = (1 + Math.log(c)) * (this.idf[t] ?? 1);
      qVec[t] = w;
      qSq += w * w;
    }
    const qNorm = Math.max(1e-6, Math.sqrt(qSq));
    const hits = [...candidates].map((idx) => {
      const dVec = this.tfVectors[idx];
      const dNorm = Math.max(1e-6, this.tfNorms[idx]);
      let dot = 0;
      for (const [t, qw] of Object.entries(qVec)) dot += qw * (dVec[t] ?? 0);
      return {
        id: this.docs[idx].id,
        score: qTerms.length === 0 ? 1 : Math.min(1, Math.max(0, dot / (qNorm * dNorm))),
        vecX: dVec[axA] ?? 0,
        vecY: dVec[axB] ?? 0,
      };
    }).sort((a, b) => b.score - a.score);

    const suggestion = this.didYouMean(trimmed);
    return { hits, suggestion, qVecX: qVec[axA] ?? 0, qVecY: qVec[axB] ?? 0 };
  }

  didYouMean(rawQuery: string): string | null {
    const raw = rawQuery.toLowerCase().split(/[^a-z0-9]+/).filter((t) => t.length > 0 && !STOP_WORDS.has(t));
    if (raw.length === 0) return null;
    let changed = false;
    const fixed = raw.map((tok) => {
      const st = porterStem(tok);
      if (this.gapIndex[st]) return tok;
      let best: string | null = null;
      let bestD = 3;
      for (const v of this.vocab) {
        const d = levenshteinDistance(st, v);
        if (d >= 1 && d < bestD) { bestD = d; best = v; }
      }
      if (best) { changed = true; return this.stemToDisplay[best] ?? best; }
      return tok;
    });
    return changed ? fixed.join(' ') : null;
  }
}

export interface RankerWeights {
  fidelity: number;
  edges: number;
  liftEfficiency: number;
  speed: number;
  inkEconomy: number;
  smudgeSafety: number;
}

export const RANKER_PRESETS: Record<string, { label: string; weights: RankerWeights }> = {
  BALANCED: { label: 'Balanced', weights: { fidelity: 0.28, edges: 0.22, liftEfficiency: 0.14, speed: 0.14, inkEconomy: 0.10, smudgeSafety: 0.12 } },
  FASTEST: { label: 'Fastest', weights: { fidelity: 0.14, edges: 0.10, liftEfficiency: 0.24, speed: 0.36, inkEconomy: 0.08, smudgeSafety: 0.08 } },
  HIGHEST_DETAIL: { label: 'Highest Detail', weights: { fidelity: 0.38, edges: 0.38, liftEfficiency: 0.05, speed: 0.04, inkEconomy: 0.05, smudgeSafety: 0.10 } },
  ZERO_LIFT: { label: 'Zero-Lift', weights: { fidelity: 0.20, edges: 0.14, liftEfficiency: 0.44, speed: 0.10, inkEconomy: 0.04, smudgeSafety: 0.08 } },
  MINIMAL_INK: { label: 'Minimal Ink', weights: { fidelity: 0.16, edges: 0.16, liftEfficiency: 0.10, speed: 0.12, inkEconomy: 0.34, smudgeSafety: 0.12 } },
};

export interface RankerFeatures {
  fidelity: number;
  edges: number;
  liftEfficiency: number;
  speed: number;
  inkEconomy: number;
  smudgeSafety: number;
}

export interface RankedPluginOutput {
  id: string;
  name: string;
  lines: Array<Array<[number, number]>>;
  lifts: number;
  estSec: number;
  features: RankerFeatures;
  score: number;
}

export function buildSampleLuminanceGrid(kind: 'portrait' | 'circuit' | 'ring', size = 48): Float32Array {
  const g = new Float32Array(size * size);
  for (let y = 0; y < size; y++) {
    for (let x = 0; x < size; x++) {
      const u = x / (size - 1) - 0.5;
      const v = y / (size - 1) - 0.5;
      const r = Math.hypot(u, v);
      let lum = 0.92;
      if (kind === 'portrait') {
        const face = r < 0.36 ? 0.35 + 0.4 * Math.cos(r * 6) : 0.88;
        const eyes = (Math.hypot(u + 0.11, v + 0.08) < 0.06 || Math.hypot(u - 0.11, v + 0.08) < 0.06) ? 0.1 : 1;
        lum = Math.min(face, eyes);
      } else if (kind === 'circuit') {
        const ring = Math.abs(r - 0.3) < 0.05 ? 0.12 : 0.9;
        const cross = (Math.abs(u) < 0.04 || Math.abs(v) < 0.04) ? 0.2 : 1;
        lum = Math.min(ring, cross);
      } else {
        lum = 0.5 + 0.45 * Math.sin(r * 28);
      }
      g[y * size + x] = Math.max(0.02, Math.min(1, lum));
    }
  }
  return g;
}

export function weightedScore(f: RankerFeatures, w: RankerWeights): number {
  const denom = Math.max(1e-4, w.fidelity + w.edges + w.liftEfficiency + w.speed + w.inkEconomy + w.smudgeSafety);
  return Math.max(0, Math.min(1,
    (f.fidelity * w.fidelity + f.edges * w.edges + f.liftEfficiency * w.liftEfficiency + f.speed * w.speed + f.inkEconomy * w.inkEconomy + f.smudgeSafety * w.smudgeSafety) / denom
  ));
}

export function evaluateEightEngines(grid: Float32Array, size: number, weights: RankerWeights): RankedPluginOutput[] {
  const at = (u: number, v: number) => {
    const gx = Math.max(0, Math.min(size - 1, Math.round(u * (size - 1))));
    const gy = Math.max(0, Math.min(size - 1, Math.round(v * (size - 1))));
    return grid[gy * size + gx];
  };

  const squiggleLines: Array<Array<[number, number]>> = [[]];
  for (let row = 0; row < 12; row++) {
    const y = 8 + row * 7;
    const pts = row % 2 === 0 ? Array.from({ length: 30 }, (_, i) => i) : Array.from({ length: 30 }, (_, i) => 29 - i);
    for (const i of pts) {
      const x = 8 + (i / 29) * 84;
      const dark = 1 - at(x / 100, 1 - y / 100);
      squiggleLines[0].push([x, y + Math.sin(i * 1.6) * dark * 3.1]);
    }
  }

  const tspPts: Array<[number, number]> = [];
  for (let y = 10; y <= 90; y += 8) {
    for (let x = 10; x <= 90; x += 8) {
      if (at(x / 100, 1 - y / 100) < 0.65) tspPts.push([x, y]);
    }
  }
  const tspLines: Array<Array<[number, number]>> = tspPts.length >= 2 ? [tspPts] : [[[20, 20], [80, 80]]];

  const fdogLines: Array<Array<[number, number]>> = [];
  const hedcutLines: Array<Array<[number, number]>> = [];
  const fmmLines: Array<Array<[number, number]>> = [];
  const flowLines: Array<Array<[number, number]>> = [];
  const stringLines: Array<Array<[number, number]>> = [];
  const darkLines: Array<Array<[number, number]>> = [[]];

  for (let y = 14; y < 86; y += 8) {
    for (let x = 14; x < 86; x += 8) {
      const v0 = at(x / 100, 1 - y / 100);
      const vx = at((x + 4) / 100, 1 - y / 100);
      const vy = at(x / 100, 1 - (y + 4) / 100);
      const gx = vx - v0;
      const gy = vy - v0;
      const gmag = Math.hypot(gx, gy);
      if (gmag > 0.14) {
        const tx = -gy / gmag;
        const ty = gx / gmag;
        fdogLines.push([[x - tx * 3, y - ty * 3], [x + tx * 3, y + ty * 3]]);
      }
      if (v0 < 0.62) {
        const ang = Math.atan2(gy, gx) + Math.PI / 2;
        const len = 1.6 + (0.62 - v0) * 4;
        hedcutLines.push([[x - Math.cos(ang) * len, y - Math.sin(ang) * len], [x + Math.cos(ang) * len, y + Math.sin(ang) * len]]);
        flowLines.push([[x, y], [x + Math.cos(ang) * 5.5, y + Math.sin(ang) * 5.5]]);
        darkLines[0].push([x, y]);
      }
    }
  }
  for (let r = 10; r <= 40; r += 6) {
    const ring: Array<[number, number]> = [];
    for (let a = 0; a <= 24; a++) {
      const th = (a / 24) * Math.PI * 2;
      const mod = 1 - at((50 + Math.cos(th) * r) / 100, 1 - (50 + Math.sin(th) * r) / 100);
      const rr = Math.max(4, Math.min(46, r + mod * 3.5));
      ring.push([50 + Math.cos(th) * rr, 50 + Math.sin(th) * rr]);
    }
    fmmLines.push(ring);
  }
  const pinCount = 24;
  const pins: Array<[number, number]> = Array.from({ length: pinCount }, (_, i) => {
    const a = (i / pinCount) * Math.PI * 2;
    return [50 + Math.cos(a) * 40, 50 + Math.sin(a) * 40];
  });
  let curPin = 0;
  for (let c = 0; c < 18; c++) {
    let bestPin = (curPin + 7) % pinCount;
    let bestDark = -1;
    for (let p = 0; p < pinCount; p++) {
      const dist = Math.abs(p - curPin);
      if (dist < 4 || pinCount - dist < 4) continue;
      let sum = 0;
      for (let k = 0; k <= 8; k++) {
        const t = k / 8;
        const px = pins[curPin][0] + (pins[p][0] - pins[curPin][0]) * t;
        const py = pins[curPin][1] + (pins[p][1] - pins[curPin][1]) * t;
        sum += 1 - at(px / 100, 1 - py / 100);
      }
      const avg = sum / 9;
      if (avg > bestDark) { bestDark = avg; bestPin = p; }
    }
    stringLines.push([pins[curPin], pins[bestPin]]);
    curPin = bestPin;
  }
  if (fdogLines.length === 0) fdogLines.push([[20, 20], [80, 20], [80, 80], [20, 80], [20, 20]]);
  if (hedcutLines.length === 0) hedcutLines.push([[30, 50], [70, 50]]);
  if (flowLines.length === 0) flowLines.push([[20, 30], [80, 70]]);
  if (darkLines[0].length < 2) darkLines[0].push([25, 25], [75, 75]);

  const evalN = 24;
  const targetDark = new Float32Array(evalN * evalN);
  const targetEdges = new Float32Array(evalN * evalN);
  for (let y = 0; y < evalN; y++) {
    for (let x = 0; x < evalN; x++) {
      targetDark[y * evalN + x] = Math.max(0, Math.min(1, 1 - at(x / (evalN - 1), 1 - y / (evalN - 1))));
    }
  }
  let maxG = 1e-4;
  for (let y = 1; y < evalN - 1; y++) {
    for (let x = 1; x < evalN - 1; x++) {
      const g = Math.hypot(
        targetDark[y * evalN + x + 1] - targetDark[y * evalN + x - 1],
        targetDark[(y + 1) * evalN + x] - targetDark[(y - 1) * evalN + x]
      );
      targetEdges[y * evalN + x] = g;
      if (g > maxG) maxG = g;
    }
  }
  for (let i = 0; i < targetEdges.length; i++) targetEdges[i] /= maxG;

  const cosine = (a: Float32Array, b: Float32Array): number => {
    let dot = 0, na = 0, nb = 0;
    for (let i = 0; i < a.length; i++) { dot += a[i] * b[i]; na += a[i] * a[i]; nb += b[i] * b[i]; }
    const d = Math.sqrt(na * nb);
    return d < 1e-6 ? 0 : Math.max(0, Math.min(1, dot / d));
  };

  const analyze = (lines: Array<Array<[number, number]>>): { features: RankerFeatures; estSec: number; lifts: number } => {
    const ink = new Float32Array(evalN * evalN);
    let drawMm = 0;
    let travelMm = 0;
    let prevX = 0, prevY = 0;
    let segs = 0;
    for (const poly of lines) {
      if (poly.length < 2) continue;
      travelMm += Math.hypot(poly[0][0] - prevX, poly[0][1] - prevY);
      for (let i = 0; i < poly.length - 1; i++) {
        const a = poly[i], b = poly[i + 1];
        const len = Math.hypot(b[0] - a[0], b[1] - a[1]);
        drawMm += len;
        segs++;
        const steps = Math.max(1, Math.round(len / 2.2));
        for (let s = 0; s <= steps; s++) {
          const t = s / steps;
          const gx = Math.max(0, Math.min(evalN - 1, Math.round(((a[0] + (b[0] - a[0]) * t) / 100) * (evalN - 1))));
          const gy = Math.max(0, Math.min(evalN - 1, Math.round(((a[1] + (b[1] - a[1]) * t) / 100) * (evalN - 1))));
          const idx = gy * evalN + gx;
          ink[idx] = Math.min(1, ink[idx] + 0.35);
        }
      }
      prevX = poly[poly.length - 1][0];
      prevY = poly[poly.length - 1][1];
    }
    let covered = 0, dense = 0;
    for (let i = 0; i < ink.length; i++) {
      if (ink[i] > 0.05) covered++;
      if (ink[i] >= 0.99) dense++;
    }
    const lifts = Math.max(0, lines.length - 1);
    const estSec = Math.max(1, Math.round((drawMm * 65.19 * 0.0015) + (travelMm * 65.19 * 0.001) + lifts * 0.35 + segs * 0.01));
    const covFrac = covered / ink.length;
    const smudgeRisk = covered === 0 ? 0 : dense / covered;
    return {
      lifts,
      estSec,
      features: {
        fidelity: cosine(ink, targetDark),
        edges: cosine(ink, targetEdges),
        liftEfficiency: Math.max(0, Math.min(1, 1 / (1 + lifts / 25))),
        speed: Math.max(0, Math.min(1, 1 / (1 + estSec / 60))),
        inkEconomy: Math.max(0, Math.min(1, 1 - covFrac)),
        smudgeSafety: Math.max(0, Math.min(1, 1 - smudgeRisk)),
      },
    };
  };

  const candidates: Array<{ id: string; name: string; lines: Array<Array<[number, number]>> }> = [
    { id: 'art_squiggle', name: 'AM/FM Squiggle', lines: squiggleLines },
    { id: 'art_tsp', name: 'TSP Single-Line', lines: tspLines },
    { id: 'art_fdog', name: 'FDoG Contour', lines: fdogLines },
    { id: 'p4_fmm', name: 'FMM Topo', lines: fmmLines },
    { id: 'p4_hedcut', name: 'Hedcut Stipple', lines: hedcutLines },
    { id: 'p4_string_art', name: 'String Art', lines: stringLines },
    { id: 'p4_flow_field', name: 'Flow Field', lines: flowLines },
    { id: 'p4_darkest_trace', name: 'Darkest Trace', lines: darkLines },
  ];

  return candidates.map((c) => {
    const stats = analyze(c.lines);
    return {
      ...c,
      lifts: stats.lifts,
      estSec: stats.estSec,
      features: stats.features,
      score: weightedScore(stats.features, weights),
    };
  }).sort((a, b) => b.score - a.score);
}