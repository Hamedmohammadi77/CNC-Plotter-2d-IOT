import QRCode from 'qrcode';
import * as THREE from 'three';
import type { BacklashMarker, StrokeRecord } from '../../../types';
import { BED_CONFIG, CAL_QR_MARKERS } from '../geometryConfig';
import { createCreamBoardTexture, createMdfTextures } from './textures';

export interface BaseAndPaperHandle {
  group: THREE.Group;
  setCalQrVisible(visible: boolean): void;
  updateInk(options: {
    strokes: StrokeRecord[];
    backlash: BacklashMarker[];
    plannedStrokes: StrokeRecord[];
    showTravel: boolean;
    showBacklash: boolean;
    showPlanned: boolean;
    showGrid: boolean;
    isDark: boolean;
    bedMaxXMm: number;
    bedMaxYMm: number;
    forceFullRedraw?: boolean;
  }): void;
  dispose(): void;
}

const INK_TEX_SIZE = 1024;

function createCalQrTexture(payload: string, cornerLabel: string): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, 256, 256);
  ctx.strokeStyle = '#111827';
  ctx.lineWidth = 4;
  ctx.strokeRect(4, 4, 248, 248);

  const qr = QRCode.create(payload, { errorCorrectionLevel: 'M' });
  const size = qr.modules.size;
  const pad = 26;
  const cell = (256 - pad * 2) / size;
  ctx.fillStyle = '#000000';
  for (let r = 0; r < size; r++) {
    for (let col = 0; col < size; col++) {
      if (qr.modules.get(r, col)) {
        ctx.fillRect(pad + col * cell, pad + r * cell, Math.ceil(cell), Math.ceil(cell));
      }
    }
  }
  ctx.fillStyle = '#111827';
  ctx.font = 'bold 16px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'center';
  ctx.fillText(cornerLabel, 128, 246);

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  tex.minFilter = THREE.LinearMipmapLinearFilter;
  tex.magFilter = THREE.NearestFilter;
  return tex;
}

export function createBaseAndPaper(maxAnisotropy = 4): BaseAndPaperHandle {
  const group = new THREE.Group();
  group.name = 'base_and_paper';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => { disposables.push(x); return x; };

  const mdfTex = createMdfTextures();
  track(mdfTex.map); track(mdfTex.bump); mdfTex.map.anisotropy = maxAnisotropy;
  const mdfW = BED_CONFIG.mdfMaxX - BED_CONFIG.mdfMinX;
  const mdfD = BED_CONFIG.mdfMaxZ - BED_CONFIG.mdfMinZ;
  const mdf = new THREE.Mesh(
    track(new THREE.BoxGeometry(mdfW, BED_CONFIG.mdfThicknessMm, mdfD)),
    track(new THREE.MeshStandardMaterial({ map: mdfTex.map, bumpMap: mdfTex.bump, bumpScale: 0.25, color: 0xffffff, roughness: 0.88, metalness: 0.02 }))
  );
  mdf.position.set(
    (BED_CONFIG.mdfMinX + BED_CONFIG.mdfMaxX) / 2,
    BED_CONFIG.paperTopY - BED_CONFIG.paperThicknessMm - BED_CONFIG.creamThicknessMm - BED_CONFIG.mdfThicknessMm / 2,
    (BED_CONFIG.mdfMinZ + BED_CONFIG.mdfMaxZ) / 2
  );
  mdf.receiveShadow = true; mdf.castShadow = true;
  group.add(mdf);

  const footGeo = track(new THREE.CylinderGeometry(8, 9, 2.5, 16));
  const footMat = track(new THREE.MeshStandardMaterial({ color: 0x1a1c20, roughness: 0.9, metalness: 0.05 }));
  const footY = mdf.position.y - BED_CONFIG.mdfThicknessMm / 2 - 1.25;
  for (const fx of [BED_CONFIG.mdfMinX + 18, BED_CONFIG.mdfMaxX - 18]) {
    for (const fz of [BED_CONFIG.mdfMinZ + 18, BED_CONFIG.mdfMaxZ - 18]) {
      const f = new THREE.Mesh(footGeo, footMat);
      f.position.set(fx, footY, fz); group.add(f);
    }
  }

  const creamTex = track(createCreamBoardTexture());
  creamTex.anisotropy = maxAnisotropy;
  const creamW = BED_CONFIG.creamMaxX - BED_CONFIG.creamMinX;
  const creamD = BED_CONFIG.creamMaxZ - BED_CONFIG.creamMinZ;
  const cream = new THREE.Mesh(
    track(new THREE.BoxGeometry(creamW, BED_CONFIG.creamThicknessMm, creamD)),
    track(new THREE.MeshStandardMaterial({ map: creamTex, color: 0xffffff, roughness: 0.78, metalness: 0.02 }))
  );
  cream.position.set(
    (BED_CONFIG.creamMinX + BED_CONFIG.creamMaxX) / 2,
    BED_CONFIG.paperTopY - BED_CONFIG.paperThicknessMm - BED_CONFIG.creamThicknessMm / 2,
    (BED_CONFIG.creamMinZ + BED_CONFIG.creamMaxZ) / 2
  );
  cream.receiveShadow = true; cream.castShadow = true;
  group.add(cream);

  const paperW = BED_CONFIG.paperMaxX - BED_CONFIG.paperMinX;
  const paperD = BED_CONFIG.paperMaxZ - BED_CONFIG.paperMinZ;
  const paperCanvas = document.createElement('canvas');
  paperCanvas.width = INK_TEX_SIZE; paperCanvas.height = INK_TEX_SIZE;
  const paperCtx = paperCanvas.getContext('2d')!;
  const paperTex = track(new THREE.CanvasTexture(paperCanvas));
  paperTex.colorSpace = THREE.SRGBColorSpace; paperTex.anisotropy = maxAnisotropy;

  const paperEdgeMat = track(new THREE.MeshStandardMaterial({ color: 0xdedad0, roughness: 0.92, metalness: 0.0 }));
  const paperTopMat = track(new THREE.MeshStandardMaterial({ map: paperTex, color: 0xffffff, roughness: 0.86, metalness: 0.0, polygonOffset: true, polygonOffsetFactor: -1, polygonOffsetUnits: -1 }));
  const paperMesh = new THREE.Mesh(
    track(new THREE.BoxGeometry(paperW, BED_CONFIG.paperThicknessMm, paperD)),
    [paperEdgeMat, paperEdgeMat, paperTopMat, paperEdgeMat, paperEdgeMat, paperEdgeMat]
  );
  paperMesh.position.set((BED_CONFIG.paperMinX + BED_CONFIG.paperMaxX) / 2, BED_CONFIG.paperTopY - BED_CONFIG.paperThicknessMm / 2, (BED_CONFIG.paperMinZ + BED_CONFIG.paperMaxZ) / 2);
  paperMesh.receiveShadow = true; paperMesh.userData.partId = 'paper_bed';
  group.add(paperMesh);

  const calQrGroup = new THREE.Group();
  calQrGroup.name = 'cal_qr_markers';
  const tileGeo = track(new THREE.BoxGeometry(19, 0.35, 19));
  const tileEdgeMat = track(new THREE.MeshBasicMaterial({ color: 0xf8fafc }));
  for (const m of CAL_QR_MARKERS) {
    const tex = track(createCalQrTexture(m.payload, m.corner));
    tex.anisotropy = maxAnisotropy;
    const topMat = track(new THREE.MeshBasicMaterial({ map: tex, toneMapped: false }));
    const tile = new THREE.Mesh(tileGeo, [tileEdgeMat, tileEdgeMat, topMat, tileEdgeMat, tileEdgeMat, tileEdgeMat]);
    tile.position.set(m.worldX, 0.25, m.worldZ);
    tile.userData.partId = 'cal_qr';
    calQrGroup.add(tile);
  }
  group.add(calQrGroup);

  const baseCache = document.createElement('canvas');
  baseCache.width = INK_TEX_SIZE; baseCache.height = INK_TEX_SIZE;
  const baseCtx = baseCache.getContext('2d')!;

  let lastBaseSig = '';
  let lastStrokeCount = 0;
  let lastBacklashCount = 0;
  let lastPlannedRef: StrokeRecord[] | null = null;

  const worldToCanvasX = (wx: number) => ((wx - BED_CONFIG.paperMinX) / paperW) * INK_TEX_SIZE;
  const worldToCanvasY = (wz: number) => ((wz - BED_CONFIG.paperMinZ) / paperD) * INK_TEX_SIZE;

  const redrawStaticPaper = (showGrid: boolean, isDark: boolean, bedMaxXMm: number, bedMaxYMm: number, plannedStrokes: StrokeRecord[], showPlanned: boolean) => {
    const ctx = baseCtx;
    ctx.fillStyle = isDark ? '#e6e2da' : '#f1ede4';
    ctx.fillRect(0, 0, INK_TEX_SIZE, INK_TEX_SIZE);
    ctx.strokeStyle = 'rgba(116, 152, 186, 0.24)'; ctx.lineWidth = 1.6;
    for (let wz = BED_CONFIG.paperMinZ + 8; wz < BED_CONFIG.paperMaxZ - 4; wz += 7.0) {
      const cy = worldToCanvasY(wz);
      ctx.beginPath(); ctx.moveTo(0, cy); ctx.lineTo(worldToCanvasX(101), cy); ctx.stroke();
    }
    ctx.strokeStyle = 'rgba(204, 102, 102, 0.28)'; ctx.lineWidth = 1.8;
    const mx = worldToCanvasX(-5);
    ctx.beginPath(); ctx.moveTo(mx, 0); ctx.lineTo(mx, INK_TEX_SIZE); ctx.stroke();
    const holeX = worldToCanvasX(BED_CONFIG.punchHoleX);
    for (let wz = BED_CONFIG.paperMinZ + 6; wz < BED_CONFIG.paperMaxZ - 4; wz += BED_CONFIG.punchHoleSpacingMm) {
      const hy = worldToCanvasY(wz);
      ctx.fillStyle = '#d3cdc0'; ctx.beginPath(); ctx.arc(holeX, hy, 18, 0, Math.PI * 2); ctx.fill();
      ctx.fillStyle = isDark ? '#8b7b6a' : '#b7afa2'; ctx.beginPath(); ctx.arc(holeX, hy, 14, 0, Math.PI * 2); ctx.fill();
    }
    const bx0 = worldToCanvasX(0); const bz0 = worldToCanvasY(0);
    const bx1 = worldToCanvasX(bedMaxXMm); const bz1 = worldToCanvasY(bedMaxYMm);
    if (showGrid) {
      ctx.strokeStyle = 'rgba(30, 41, 59, 0.14)'; ctx.lineWidth = 1.2;
      for (let gx = 0; gx <= bedMaxXMm + 0.01; gx += 10) {
        const cx = worldToCanvasX(gx); ctx.beginPath(); ctx.moveTo(cx, bz0); ctx.lineTo(cx, bz1); ctx.stroke();
      }
      for (let gy = 0; gy <= bedMaxYMm + 0.01; gy += 10) {
        const cz = worldToCanvasY(bedMaxYMm - gy); ctx.beginPath(); ctx.moveTo(bx0, cz); ctx.lineTo(bx1, cz); ctx.stroke();
      }
    }
    ctx.strokeStyle = 'rgba(140, 102, 43, 0.35)'; ctx.lineWidth = 1.6; ctx.strokeRect(bx0, bz0, bx1 - bx0, bz1 - bz0);
    const tickPx = 42;
    ctx.strokeStyle = '#ae7e3a'; ctx.lineWidth = 5;
    ctx.beginPath();
    ctx.moveTo(bx0, bz0 + tickPx); ctx.lineTo(bx0, bz0); ctx.lineTo(bx0 + tickPx, bz0);
    ctx.moveTo(bx1 - tickPx, bz0); ctx.lineTo(bx1, bz0); ctx.lineTo(bx1, bz0 + tickPx);
    ctx.moveTo(bx0, bz1 - tickPx); ctx.lineTo(bx0, bz1); ctx.lineTo(bx0 + tickPx, bz1);
    ctx.moveTo(bx1 - tickPx, bz1); ctx.lineTo(bx1, bz1); ctx.lineTo(bx1, bz1 - tickPx);
    ctx.stroke();
    ctx.fillStyle = '#8c662b'; ctx.font = 'bold 18px ui-monospace, Menlo, monospace';
    ctx.fillText('(0,0)', bx0 + 8, bz1 - 12); ctx.fillText(`(${bedMaxXMm},${bedMaxYMm})`, bx1 - 92, bz0 + 24);
    if (showPlanned && plannedStrokes.length > 0) {
      ctx.strokeStyle = 'rgba(27, 94, 82, 0.22)'; ctx.lineWidth = 2.0; ctx.lineCap = 'round'; ctx.setLineDash([]);
      ctx.beginPath();
      for (const s of plannedStrokes) {
        if (!s.penDown) continue;
        ctx.moveTo(worldToCanvasX(s.x1Mm), worldToCanvasY(bedMaxYMm - s.y1Mm));
        ctx.lineTo(worldToCanvasX(s.x2Mm), worldToCanvasY(bedMaxYMm - s.y2Mm));
      }
      ctx.stroke();
    }
  };

  const drawStrokeSegment = (ctx: CanvasRenderingContext2D, s: StrokeRecord, bedMaxYMm: number, showTravel: boolean) => {
    const x1 = worldToCanvasX(s.x1Mm); const y1 = worldToCanvasY(bedMaxYMm - s.y1Mm);
    const x2 = worldToCanvasX(s.x2Mm); const y2 = worldToCanvasY(bedMaxYMm - s.y2Mm);
    if (s.penDown) {
      const pressure = Math.min(1, Math.max(0, -s.zMm));
      ctx.strokeStyle = pressure > 0.35 ? '#091648' : '#122c7c';
      ctx.lineWidth = 3.1 + pressure * 2.2; ctx.lineCap = 'round'; ctx.setLineDash([]);
      ctx.beginPath(); ctx.moveTo(x1, y1); ctx.lineTo(x2, y2); ctx.stroke();
    } else if (showTravel) {
      ctx.strokeStyle = 'rgba(184, 107, 43, 0.42)'; ctx.lineWidth = 1.6; ctx.setLineDash([7, 6]);
      ctx.beginPath(); ctx.moveTo(x1, y1); ctx.lineTo(x2, y2); ctx.stroke(); ctx.setLineDash([]);
    }
  };

  const drawBacklashDot = (ctx: CanvasRenderingContext2D, b: BacklashMarker, bedMaxYMm: number) => {
    const x = worldToCanvasX(b.xMm); const y = worldToCanvasY(bedMaxYMm - b.yMm);
    ctx.fillStyle = b.axis === 'X' ? '#d8a85c' : '#e0944d';
    ctx.beginPath(); ctx.arc(x, y, 4.2, 0, Math.PI * 2); ctx.fill();
    ctx.strokeStyle = 'rgba(27, 22, 19, 0.55)'; ctx.lineWidth = 1; ctx.stroke();
  };

  const setCalQrVisible = (visible: boolean) => { calQrGroup.visible = visible; };

  const updateInk: BaseAndPaperHandle['updateInk'] = ({ strokes, backlash, plannedStrokes, showTravel, showBacklash, showPlanned, showGrid, isDark, bedMaxXMm, bedMaxYMm, forceFullRedraw }) => {
    const baseSig = `${showGrid}|${showTravel}|${showBacklash}|${showPlanned}|${isDark}|${bedMaxXMm}|${bedMaxYMm}|${plannedStrokes.length}`;
    const needsFull = forceFullRedraw || baseSig !== lastBaseSig || plannedStrokes !== lastPlannedRef || strokes.length < lastStrokeCount || backlash.length < lastBacklashCount;
    if (needsFull) {
      lastBaseSig = baseSig; lastPlannedRef = plannedStrokes;
      redrawStaticPaper(showGrid, isDark, bedMaxXMm, bedMaxYMm, plannedStrokes, showPlanned);
      paperCtx.drawImage(baseCache, 0, 0);
      for (let i = 0; i < strokes.length; i++) drawStrokeSegment(paperCtx, strokes[i], bedMaxYMm, showTravel);
      if (showBacklash) for (let i = 0; i < backlash.length; i++) drawBacklashDot(paperCtx, backlash[i], bedMaxYMm);
      lastStrokeCount = strokes.length; lastBacklashCount = backlash.length; paperTex.needsUpdate = true;
      return;
    }
    let dirty = false;
    if (strokes.length > lastStrokeCount) {
      for (let i = lastStrokeCount; i < strokes.length; i++) drawStrokeSegment(paperCtx, strokes[i], bedMaxYMm, showTravel);
      lastStrokeCount = strokes.length; dirty = true;
    }
    if (showBacklash && backlash.length > lastBacklashCount) {
      for (let i = lastBacklashCount; i < backlash.length; i++) drawBacklashDot(paperCtx, backlash[i], bedMaxYMm);
      lastBacklashCount = backlash.length; dirty = true;
    }
    if (dirty) paperTex.needsUpdate = true;
  };

  const dispose = () => { for (const d of disposables) d.dispose(); };
  return { group, setCalQrVisible, updateInk, dispose };
}