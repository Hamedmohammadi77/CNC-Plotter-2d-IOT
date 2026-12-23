import * as THREE from 'three';
import { ELECTRONICS_CONFIG } from '../geometryConfig';

export interface TwinOverlaysHandle {
  group: THREE.Group;
  triggerDataPacket(dir: 'TX' | 'RX'): void;
  update(params: {
    showElec: boolean;
    showData: boolean;
    coilMask: number;
    freeSlots: number;
    connected: boolean;
    stateCode: number;
    timeSec: number;
    dt: number;
    yMotorPos: THREE.Vector3;
    xMotorPos: THREE.Vector3;
    zMotorPos: THREE.Vector3;
    isSoftwareGl: boolean;
  }): boolean;
  dispose(): void;
}

export function createTwinOverlays(isSoftwareGl: boolean): TwinOverlaysHandle {
  const group = new THREE.Group();
  group.name = 'twin_overlays';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => { disposables.push(x); return x; };

  const elecGroup = new THREE.Group();
  const dataGroup = new THREE.Group();
  group.add(elecGroup, dataGroup);

  const uCfg = ELECTRONICS_CONFIG.ulnBoards;
  const espCfg = ELECTRONICS_CONFIG.esp32;

  const coilGlowMats: THREE.MeshBasicMaterial[] = [];
  const coilRings: THREE.Mesh[] = [];
  const flybackMats: THREE.MeshBasicMaterial[] = [];
  const flybackRings: THREE.Mesh[] = [];

  for (let i = 0; i < 3; i++) {
    const cMat = track(new THREE.MeshBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0, side: THREE.DoubleSide, depthWrite: false }));
    const cRing = new THREE.Mesh(track(new THREE.RingGeometry(11, 15.5, 24)), cMat);
    cRing.rotation.x = -Math.PI / 2;
    coilGlowMats.push(cMat);
    coilRings.push(cRing);
    elecGroup.add(cRing);

    const fMat = track(new THREE.MeshBasicMaterial({ color: 0xf59e0b, transparent: true, opacity: 0, side: THREE.DoubleSide, depthWrite: false }));
    const fRing = new THREE.Mesh(track(new THREE.RingGeometry(6, 11, 18)), fMat);
    fRing.rotation.x = -Math.PI / 2;
    const pos = i === 0 ? uCfg.x : i === 1 ? uCfg.y : uCfg.z;
    fRing.position.set(pos.x, ELECTRONICS_CONFIG.deckTopY + 5.0, pos.z);
    flybackMats.push(fMat);
    flybackRings.push(fRing);
    elecGroup.add(fRing);
  }

  const beadsPerAxis = isSoftwareGl ? 1 : 3;
  const elecBeads: Array<{ mesh: THREE.Mesh; axisIdx: number; phase: number; mat: THREE.MeshBasicMaterial }> = [];
  const beadGeo = track(new THREE.SphereGeometry(1.5, 8, 8));
  const ulnOrigins = [
    new THREE.Vector3(uCfg.x.x, ELECTRONICS_CONFIG.deckTopY + 8, uCfg.x.z + 10),
    new THREE.Vector3(uCfg.y.x, ELECTRONICS_CONFIG.deckTopY + 8, uCfg.y.z + 10),
    new THREE.Vector3(uCfg.z.x, ELECTRONICS_CONFIG.deckTopY + 8, uCfg.z.z + 10),
  ];

  for (let a = 0; a < 3; a++) {
    for (let k = 0; k < beadsPerAxis; k++) {
      const mat = track(new THREE.MeshBasicMaterial({ color: 0xfacc15, transparent: true, opacity: 0 }));
      const mesh = new THREE.Mesh(beadGeo, mat);
      elecGroup.add(mesh);
      elecBeads.push({ mesh, axisIdx: a, phase: k / beadsPerAxis, mat });
    }
  }

  const phonePos = new THREE.Vector3(-28, 22, -112);
  const antPos = new THREE.Vector3(espCfg.centerX + 30, espCfg.baseY + 8, espCfg.centerZ);
  const core0Pos = new THREE.Vector3(espCfg.centerX + 8, espCfg.baseY + 11, espCfg.centerZ);
  const bufPos = new THREE.Vector3(espCfg.centerX - 10, espCfg.baseY + 26, espCfg.centerZ);

  const phoneBody = new THREE.Mesh(
    track(new THREE.BoxGeometry(14, 24, 2.5)),
    track(new THREE.MeshStandardMaterial({ color: 0x1e293b, roughness: 0.4, metalness: 0.3 }))
  );
  phoneBody.position.copy(phonePos);
  phoneBody.rotation.y = 0.35;
  const phoneScreen = new THREE.Mesh(
    track(new THREE.PlaneGeometry(11.5, 20.5)),
    track(new THREE.MeshBasicMaterial({ color: 0x4fbfa7 }))
  );
  phoneScreen.position.copy(phonePos).add(new THREE.Vector3(0.5, 0, 1.4));
  phoneScreen.rotation.y = 0.35;
  dataGroup.add(phoneBody, phoneScreen);

  const wifiArcs: THREE.Mesh[] = [];
  const wifiMats: THREE.MeshBasicMaterial[] = [];
  for (let i = 0; i < 3; i++) {
    const mat = track(new THREE.MeshBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0.25, side: THREE.DoubleSide }));
    const ring = new THREE.Mesh(track(new THREE.RingGeometry(4 + i * 4.5, 5.2 + i * 4.5, 20, 1, -0.7, 1.4)), mat);
    ring.position.copy(antPos).add(new THREE.Vector3(6, 5, 0));
    ring.rotation.y = Math.PI / 2;
    wifiMats.push(mat);
    wifiArcs.push(ring);
    dataGroup.add(ring);
  }

  const slotMeshes: THREE.Mesh[] = [];
  const slotMats: THREE.MeshBasicMaterial[] = [];
  const slotGeo = track(new THREE.BoxGeometry(1.1, 4.2, 2.8));
  const slotCount = isSoftwareGl ? 16 : 32;
  for (let i = 0; i < slotCount; i++) {
    const mat = track(new THREE.MeshBasicMaterial({ color: 0x1e293b, transparent: true, opacity: 0.85 }));
    const m = new THREE.Mesh(slotGeo, mat);
    m.position.set(bufPos.x - 18 + i * (36 / slotCount), bufPos.y, bufPos.z);
    slotMats.push(mat);
    slotMeshes.push(m);
    dataGroup.add(m);
  }

  const dataOrbs: Array<{ mesh: THREE.Mesh; mat: THREE.MeshBasicMaterial; dir: 'TX' | 'RX'; t: number }> = [];
  const orbGeo = track(new THREE.SphereGeometry(2.1, 10, 10));
  for (let i = 0; i < (isSoftwareGl ? 4 : 8); i++) {
    const mat = track(new THREE.MeshBasicMaterial({ color: 0x38bdf8, transparent: true, opacity: 0 }));
    const mesh = new THREE.Mesh(orbGeo, mat);
    dataGroup.add(mesh);
    dataOrbs.push({ mesh, mat, dir: i % 2 === 0 ? 'RX' : 'TX', t: -1 });
  }

  let prevCoilMask = 0;
  const lastOnSec = [0, 0, 0];
  const flybackFlash = [0, 0, 0];

  const triggerDataPacket = (dir: 'TX' | 'RX') => {
    const free = dataOrbs.find((o) => o.t < 0 || o.t >= 1);
    if (!free) return;
    free.dir = dir;
    free.t = 0;
    free.mat.color.setHex(dir === 'RX' ? 0xd8a85c : 0x4fbfa7);
  };

  const update: TwinOverlaysHandle['update'] = ({ showElec, showData, coilMask, freeSlots, connected, timeSec, dt, yMotorPos, xMotorPos, zMotorPos }) => {
    elecGroup.visible = showElec;
    dataGroup.visible = showData;
    let animating = false;

    const motorTargets = [xMotorPos, yMotorPos, zMotorPos];
    const bits = [1, 2, 4];

    for (let i = 0; i < 3; i++) {
      const onNow = (coilMask & bits[i]) !== 0;
      const wasOn = (prevCoilMask & bits[i]) !== 0;
      if (onNow) lastOnSec[i] = timeSec;
      if (wasOn && !onNow) flybackFlash[i] = 1.0;
      flybackFlash[i] = Math.max(0, flybackFlash[i] - dt * 3.8);
      const fade500 = onNow ? 1.0 : Math.max(0, 1.0 - (timeSec - lastOnSec[i]) / 0.5);

      if (showElec) {
        coilRings[i].position.set(motorTargets[i].x, motorTargets[i].y + 2.0, motorTargets[i].z);
        coilGlowMats[i].opacity = fade500 * 0.72;
        flybackMats[i].opacity = flybackFlash[i] * 0.9;
        if (fade500 > 0.01 || flybackFlash[i] > 0.01) animating = true;
      }
    }
    prevCoilMask = coilMask;

    if (showElec) {
      for (const b of elecBeads) {
        const onNow = (coilMask & bits[b.axisIdx]) !== 0;
        const fade = onNow ? 1.0 : Math.max(0, 1.0 - (timeSec - lastOnSec[b.axisIdx]) / 0.5);
        if (fade > 0.02) {
          b.phase = (b.phase + dt * (onNow ? 1.6 : 0.4)) % 1;
          const p0 = ulnOrigins[b.axisIdx];
          const p1 = motorTargets[b.axisIdx];
          b.mesh.position.lerpVectors(p0, p1, b.phase);
          b.mesh.position.y += Math.sin(b.phase * Math.PI) * 14;
          b.mat.opacity = fade * 0.92;
          animating = true;
        } else {
          b.mat.opacity = 0;
        }
      }
    }

    if (showData) {
      const used = Math.max(0, Math.min(32, 32 - freeSlots));
      const lit = Math.round((used / 32) * slotCount);
      for (let i = 0; i < slotCount; i++) {
        slotMats[i].color.setHex(i < lit ? (used > 24 ? 0xef4444 : 0xd8a85c) : 0x1e293b);
      }
      for (let i = 0; i < wifiArcs.length; i++) {
        wifiMats[i].opacity = connected ? 0.25 + 0.5 * Math.max(0, Math.sin(timeSec * 5 - i * 1.1)) : 0.08;
      }
      if (connected) animating = true;

      for (const o of dataOrbs) {
        if (o.t >= 0 && o.t < 1) {
          o.t += dt * 1.5;
          const t = Math.min(1, o.t);
          if (o.dir === 'RX') {
            if (t < 0.45) o.mesh.position.lerpVectors(phonePos, antPos, t / 0.45);
            else if (t < 0.7) o.mesh.position.lerpVectors(antPos, bufPos, (t - 0.45) / 0.25);
            else o.mesh.position.lerpVectors(bufPos, xMotorPos, (t - 0.7) / 0.3);
          } else {
            o.mesh.position.lerpVectors(core0Pos, phonePos, t);
          }
          o.mat.opacity = t < 0.95 ? 0.95 : 0;
          if (o.t >= 1) o.t = -1;
          animating = true;
        } else {
          o.mat.opacity = 0;
        }
      }
    }

    return animating;
  };

  const dispose = () => { for (const d of disposables) d.dispose(); };
  return { group, triggerDataPacket, update, dispose };
}