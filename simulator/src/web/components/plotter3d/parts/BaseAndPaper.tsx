/**
 * MDF Baseplate, Cream Mounting Board, Ruled Notebook Sheet & Live Incremental Ink Layer.
 *
 * Uses a single high-resolution 1024x1024 CanvasTexture updated incrementally as new
 * strokes arrive (zero lag, maintains silky 60 fps instead of thousands of Three.js Line meshes).
 */
import * as THREE from 'three';
import type { BacklashMarker, StrokeRecord } from '../../../types';
import { BED_CONFIG } from '../geometryConfig';
import { createCreamBoardTexture, createMdfTextures } from './textures';

export interface BaseAndPaperHandle {
  group: THREE.Group;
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

export function createBaseAndPaper(maxAnisotropy = 4): BaseAndPaperHandle {
  const group = new THREE.Group();
  group.name = 'base_and_paper';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // --- 1. Raw warm-tan MDF structural baseplate ---
  const mdfTex = createMdfTextures();
  track(mdfTex.map);
  track(mdfTex.bump);
  mdfTex.map.anisotropy = maxAnisotropy;
  const mdfW = BED_CONFIG.mdfMaxX - BED_CONFIG.mdfMinX;
  const mdfD = BED_CONFIG.mdfMaxZ - BED_CONFIG.mdfMinZ;
  const mdfGeo = track(new THREE.BoxGeometry(mdfW, BED_CONFIG.mdfThicknessMm, mdfD));
  const mdfMat = track(
    new THREE.MeshStandardMaterial({
      map: mdfTex.map,
      bumpMap: mdfTex.bump,
      bumpScale: 0.25,
      color: 0xffffff,
      roughness: 0.88,
      metalness: 0.02,
    })
  );
  const mdf = new THREE.Mesh(mdfGeo, mdfMat);
  mdf.position.set(
    (BED_CONFIG.mdfMinX + BED_CONFIG.mdfMaxX) / 2,
    BED_CONFIG.paperTopY - BED_CONFIG.paperThicknessMm - BED_CONFIG.creamThicknessMm - BED_CONFIG.mdfThicknessMm / 2,
    (BED_CONFIG.mdfMinZ + BED_CONFIG.mdfMaxZ) / 2
  );
  mdf.receiveShadow = true;
  mdf.castShadow = true;
  group.add(mdf);

  // Subtle rubber feet beneath MDF so the slab feels grounded
  const footGeo = track(new THREE.CylinderGeometry(8, 9, 2.5, 16));
  const footMat = track(new THREE.MeshStandardMaterial({ color: 0x1a1c20, roughness: 0.9, metalness: 0.05 }));
  const footY = mdf.position.y - BED_CONFIG.mdfThicknessMm / 2 - 1.25;
  for (const fx of [BED_CONFIG.mdfMinX + 18, BED_CONFIG.mdfMaxX - 18]) {
    for (const fz of [BED_CONFIG.mdfMinZ + 18, BED_CONFIG.mdfMaxZ - 18]) {
      const f = new THREE.Mesh(footGeo, footMat);
      f.position.set(fx, footY, fz);
      group.add(f);
    }
  }

  // --- 2. Light cream painted mounting board ---
  const creamTex = track(createCreamBoardTexture());
  creamTex.anisotropy = maxAnisotropy;
  const creamW = BED_CONFIG.creamMaxX - BED_CONFIG.creamMinX;
  const creamD = BED_CONFIG.creamMaxZ - BED_CONFIG.creamMinZ;
  const creamGeo = track(new THREE.BoxGeometry(creamW, BED_CONFIG.creamThicknessMm, creamD));
  const creamMat = track(
    new THREE.MeshStandardMaterial({
      map: creamTex,
      color: 0xffffff,
      roughness: 0.78,
      metalness: 0.02,
    })
  );
  const cream = new THREE.Mesh(creamGeo, creamMat);
  cream.position.set(
    (BED_CONFIG.creamMinX + BED_CONFIG.creamMaxX) / 2,
    BED_CONFIG.paperTopY - BED_CONFIG.paperThicknessMm - BED_CONFIG.creamThicknessMm / 2,
    (BED_CONFIG.creamMinZ + BED_CONFIG.creamMaxZ) / 2
  );
  cream.receiveShadow = true;
  cream.castShadow = true;
  group.add(cream);

  // --- 3. Ruled loose-leaf notebook drawing sheet (paper top sits exactly at Y = 0) ---
  const paperW = BED_CONFIG.paperMaxX - BED_CONFIG.paperMinX;
  const paperD = BED_CONFIG.paperMaxZ - BED_CONFIG.paperMinZ;

  // Dynamic canvas covering the whole physical sheet (including margins & punched holes)
  const paperCanvas = document.createElement('canvas');
  paperCanvas.width = INK_TEX_SIZE;
  paperCanvas.height = INK_TEX_SIZE;
  const paperCtx = paperCanvas.getContext('2d')!;

  const paperTex = track(new THREE.CanvasTexture(paperCanvas));
  paperTex.colorSpace = THREE.SRGBColorSpace;
  paperTex.anisotropy = maxAnisotropy;

  const paperGeo = track(new THREE.BoxGeometry(paperW, BED_CONFIG.paperThicknessMm, paperD));
  const paperEdgeMat = track(new THREE.MeshStandardMaterial({ color: 0xdedad0, roughness: 0.92, metalness: 0.0 }));
  const paperTopMat = track(
    new THREE.MeshStandardMaterial({
      map: paperTex,
      color: 0xffffff,
      roughness: 0.86,
      metalness: 0.0,
      polygonOffset: true,
      polygonOffsetFactor: -1,
      polygonOffsetUnits: -1,
    })
  );
  const paperMesh = new THREE.Mesh(paperGeo, [
    paperEdgeMat, paperEdgeMat, paperTopMat, paperEdgeMat, paperEdgeMat, paperEdgeMat,
  ]);
  paperMesh.position.set(
    (BED_CONFIG.paperMinX + BED_CONFIG.paperMaxX) / 2,
    BED_CONFIG.paperTopY - BED_CONFIG.paperThicknessMm / 2,
    (BED_CONFIG.paperMinZ + BED_CONFIG.paperMaxZ) / 2
  );
  paperMesh.receiveShadow = true;
  paperMesh.userData.partId = 'paper_bed';
  group.add(paperMesh);

  // Offscreen static background cache (ruled lines, binder holes, 10mm grid, brass ticks, planned overlay)
  const baseCache = document.createElement('canvas');
  baseCache.width = INK_TEX_SIZE;
  baseCache.height = INK_TEX_SIZE;
  const baseCtx = baseCache.getContext('2d')!;

  // Track incremental redraw state
  let lastBaseSig = '';
  let lastStrokeCount = 0;
  let lastBacklashCount = 0;
  let lastPlannedRef: StrokeRecord[] | null = null;

  const worldToCanvasX = (wx: number) =>
    ((wx - BED_CONFIG.paperMinX) / paperW) * INK_TEX_SIZE;
  const worldToCanvasY = (wz: number) =>
    ((wz - BED_CONFIG.paperMinZ) / paperD) * INK_TEX_SIZE;

  const redrawStaticPaper = (
    showGrid: boolean,
    isDark: boolean,
    bedMaxXMm: number,
    bedMaxYMm: number,
    plannedStrokes: StrokeRecord[],
    showPlanned: boolean
  ) => {
    const ctx = baseCtx;
    // Soft natural ruled notebook sheet so royal-blue ink reads crisply under studio lighting
    ctx.fillStyle = isDark ? '#e6e2da' : '#f1ede4';
    ctx.fillRect(0, 0, INK_TEX_SIZE, INK_TEX_SIZE);

    // Subtle ruled notebook horizontal lines matching photo 4!
    ctx.strokeStyle = 'rgba(116, 152, 186, 0.24)';
    ctx.lineWidth = 1.6;
    for (let wz = BED_CONFIG.paperMinZ + 8; wz < BED_CONFIG.paperMaxZ - 4; wz += 7.0) {
      const cy = worldToCanvasY(wz);
      ctx.beginPath();
      ctx.moveTo(0, cy);
      ctx.lineTo(worldToCanvasX(101), cy);
      ctx.stroke();
    }

    // Subtle vertical red margin line near left edge
    ctx.strokeStyle = 'rgba(204, 102, 102, 0.28)';
    ctx.lineWidth = 1.8;
    const mx = worldToCanvasX(-5);
    ctx.beginPath();
    ctx.moveTo(mx, 0);
    ctx.lineTo(mx, INK_TEX_SIZE);
    ctx.stroke();

    // Loose-leaf punched binder holes along the right edge near Y rail (photo 4!)
    const holeX = worldToCanvasX(BED_CONFIG.punchHoleX);
    for (let wz = BED_CONFIG.paperMinZ + 6; wz < BED_CONFIG.paperMaxZ - 4; wz += BED_CONFIG.punchHoleSpacingMm) {
      const hy = worldToCanvasY(wz);
      ctx.fillStyle = '#d3cdc0';
      ctx.beginPath();
      ctx.arc(holeX, hy, 18, 0, Math.PI * 2);
      ctx.fill();
      ctx.fillStyle = isDark ? '#8b7b6a' : '#b7afa2';
      ctx.beginPath();
      ctx.arc(holeX, hy, 14, 0, Math.PI * 2);
      ctx.fill();
    }

    // Drawable bed coordinate frame bounds
    const bx0 = worldToCanvasX(0);
    const bz0 = worldToCanvasY(0);
    const bx1 = worldToCanvasX(bedMaxXMm);
    const bz1 = worldToCanvasY(bedMaxYMm);

    // Optional 10 mm grid
    if (showGrid) {
      ctx.strokeStyle = 'rgba(30, 41, 59, 0.14)';
      ctx.lineWidth = 1.2;
      for (let gx = 0; gx <= bedMaxXMm + 0.01; gx += 10) {
        const cx = worldToCanvasX(gx);
        ctx.beginPath();
        ctx.moveTo(cx, bz0);
        ctx.lineTo(cx, bz1);
        ctx.stroke();
      }
      for (let gy = 0; gy <= bedMaxYMm + 0.01; gy += 10) {
        const cz = worldToCanvasY(bedMaxYMm - gy);
        ctx.beginPath();
        ctx.moveTo(bx0, cz);
        ctx.lineTo(bx1, cz);
        ctx.stroke();
      }
    }

    // Fine border around drawable bed
    ctx.strokeStyle = 'rgba(140, 102, 43, 0.35)';
    ctx.lineWidth = 1.6;
    ctx.strokeRect(bx0, bz0, bx1 - bx0, bz1 - bz0);

    // Subtle brass/gold corner registration ticks
    const tickPx = 42;
    ctx.strokeStyle = '#ae7e3a';
    ctx.lineWidth = 5;
    ctx.beginPath();
    // top-left (0, 100)
    ctx.moveTo(bx0, bz0 + tickPx); ctx.lineTo(bx0, bz0); ctx.lineTo(bx0 + tickPx, bz0);
    // top-right (100, 100)
    ctx.moveTo(bx1 - tickPx, bz0); ctx.lineTo(bx1, bz0); ctx.lineTo(bx1, bz0 + tickPx);
    // bottom-left (0, 0)
    ctx.moveTo(bx0, bz1 - tickPx); ctx.lineTo(bx0, bz1); ctx.lineTo(bx0 + tickPx, bz1);
    // bottom-right (100, 0)
    ctx.moveTo(bx1 - tickPx, bz1); ctx.lineTo(bx1, bz1); ctx.lineTo(bx1, bz1 - tickPx);
    ctx.stroke();

    // Small origin label "(0,0)"
    ctx.fillStyle = '#8c662b';
    ctx.font = 'bold 18px ui-monospace, Menlo, monospace';
    ctx.fillText('(0,0)', bx0 + 8, bz1 - 12);
    ctx.fillText(`(${bedMaxXMm},${bedMaxYMm})`, bx1 - 92, bz0 + 24);

    // Planned overlay ghost preview
    if (showPlanned && plannedStrokes.length > 0) {
      ctx.strokeStyle = 'rgba(27, 94, 82, 0.22)';
      ctx.lineWidth = 2.0;
      ctx.lineCap = 'round';
      ctx.setLineDash([]);
      ctx.beginPath();
      for (const s of plannedStrokes) {
        if (!s.penDown) continue;
        ctx.moveTo(worldToCanvasX(s.x1Mm), worldToCanvasY(bedMaxYMm - s.y1Mm));
        ctx.lineTo(worldToCanvasX(s.x2Mm), worldToCanvasY(bedMaxYMm - s.y2Mm));
      }
      ctx.stroke();
    }
  };

  const drawStrokeSegment = (
    ctx: CanvasRenderingContext2D,
    s: StrokeRecord,
    bedMaxYMm: number,
    showTravel: boolean
  ) => {
    const x1 = worldToCanvasX(s.x1Mm);
    const y1 = worldToCanvasY(bedMaxYMm - s.y1Mm);
    const x2 = worldToCanvasX(s.x2Mm);
    const y2 = worldToCanvasY(bedMaxYMm - s.y2Mm);

    if (s.penDown) {
      // Dark blue SGP-102 0.7mm gel pen ink on paper; deeper & slightly wider under pressure
      const pressure = Math.min(1, Math.max(0, -s.zMm));
      ctx.strokeStyle = pressure > 0.35 ? '#091648' : '#122c7c';
      ctx.lineWidth = 3.1 + pressure * 2.2;
      ctx.lineCap = 'round';
      ctx.setLineDash([]);
      ctx.beginPath();
      ctx.moveTo(x1, y1);
      ctx.lineTo(x2, y2);
      ctx.stroke();
    } else if (showTravel) {
      ctx.strokeStyle = 'rgba(184, 107, 43, 0.42)';
      ctx.lineWidth = 1.6;
      ctx.setLineDash([7, 6]);
      ctx.beginPath();
      ctx.moveTo(x1, y1);
      ctx.lineTo(x2, y2);
      ctx.stroke();
      ctx.setLineDash([]);
    }
  };

  const drawBacklashDot = (
    ctx: CanvasRenderingContext2D,
    b: BacklashMarker,
    bedMaxYMm: number
  ) => {
    const x = worldToCanvasX(b.xMm);
    const y = worldToCanvasY(bedMaxYMm - b.yMm);
    ctx.fillStyle = b.axis === 'X' ? '#d8a85c' : '#e0944d';
    ctx.beginPath();
    ctx.arc(x, y, 4.2, 0, Math.PI * 2);
    ctx.fill();
    ctx.strokeStyle = 'rgba(27, 22, 19, 0.55)';
    ctx.lineWidth = 1;
    ctx.stroke();
  };

  const updateInk: BaseAndPaperHandle['updateInk'] = ({
    strokes,
    backlash,
    plannedStrokes,
    showTravel,
    showBacklash,
    showPlanned,
    showGrid,
    isDark,
    bedMaxXMm,
    bedMaxYMm,
    forceFullRedraw,
  }) => {
    const baseSig = `${showGrid}|${showTravel}|${showBacklash}|${showPlanned}|${isDark}|${bedMaxXMm}|${bedMaxYMm}|${plannedStrokes.length}`;
    const needsFull =
      forceFullRedraw ||
      baseSig !== lastBaseSig ||
      plannedStrokes !== lastPlannedRef ||
      strokes.length < lastStrokeCount ||
      backlash.length < lastBacklashCount;

    if (needsFull) {
      lastBaseSig = baseSig;
      lastPlannedRef = plannedStrokes;
      redrawStaticPaper(showGrid, isDark, bedMaxXMm, bedMaxYMm, plannedStrokes, showPlanned);
      paperCtx.drawImage(baseCache, 0, 0);
      for (let i = 0; i < strokes.length; i++) {
        drawStrokeSegment(paperCtx, strokes[i], bedMaxYMm, showTravel);
      }
      if (showBacklash) {
        for (let i = 0; i < backlash.length; i++) {
          drawBacklashDot(paperCtx, backlash[i], bedMaxYMm);
        }
      }
      lastStrokeCount = strokes.length;
      lastBacklashCount = backlash.length;
      paperTex.needsUpdate = true;
      return;
    }

    let dirty = false;
    if (strokes.length > lastStrokeCount) {
      for (let i = lastStrokeCount; i < strokes.length; i++) {
        drawStrokeSegment(paperCtx, strokes[i], bedMaxYMm, showTravel);
      }
      lastStrokeCount = strokes.length;
      dirty = true;
    }
    if (showBacklash && backlash.length > lastBacklashCount) {
      for (let i = lastBacklashCount; i < backlash.length; i++) {
        drawBacklashDot(paperCtx, backlash[i], bedMaxYMm);
      }
      lastBacklashCount = backlash.length;
      dirty = true;
    }
    if (dirty) {
      paperTex.needsUpdate = true;
    }
  };

  const dispose = () => {
    for (const d of disposables) d.dispose();
  };

  return { group, updateInk, dispose };
}
