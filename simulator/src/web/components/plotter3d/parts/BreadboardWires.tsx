/**
 * White full-size 830-tie-point breadboard + dynamic curved rainbow ribbon cables
 * anchored directly to each 28BYJ-48 blue coil housing + arched DuPont jumper wires
 * connecting ESP32-S3, ULN2003 boards, HW-504 joystick, and 4x4 keypad.
 */
import * as THREE from 'three';
import { ELECTRONICS_CONFIG } from '../geometryConfig';
import { createBreadboardTopTexture } from './textures';

export interface BreadboardWiresHandle {
  group: THREE.Group;
  updateMotorRibbons(params: {
    yExitWorld: THREE.Vector3;
    xExitWorld: THREE.Vector3;
    zExitWorld: THREE.Vector3;
  }): void;
  dispose(): void;
}

const RIBBON_5_COLORS = [0x3b82f6, 0xec6f86, 0xfacc15, 0xf97316, 0x8b5cf6];
const JUMPER_COLORS = [0xf97316, 0xfacc15, 0x4fbfa7, 0x3b82f6, 0x8b5cf6, 0xef4444, 0xd8a85c, 0x94a3b8];

interface DynamicRibbon {
  meshes: THREE.Mesh[];
  lastTarget: THREE.Vector3;
  from: THREE.Vector3;
  axis: 'x' | 'y' | 'z';
}

export function createBreadboardWires(options: {
  maxAnisotropy?: number;
  ulnSockets: { x: THREE.Vector3; y: THREE.Vector3; z: THREE.Vector3 };
  ulnHeaders: { x: THREE.Vector3; y: THREE.Vector3; z: THREE.Vector3 };
}): BreadboardWiresHandle {
  const group = new THREE.Group();
  group.name = 'breadboard_and_wires';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // --- 1. White 830-tie-point breadboard ---
  const bb = ELECTRONICS_CONFIG.breadboard;
  const bbTex = track(createBreadboardTopTexture());
  bbTex.anisotropy = options.maxAnisotropy ?? 4;
  const bbTopMat = track(
    new THREE.MeshStandardMaterial({ map: bbTex, color: 0xffffff, roughness: 0.62, metalness: 0.02 })
  );
  const bbSideMat = track(
    new THREE.MeshStandardMaterial({ color: 0xe6e4dd, roughness: 0.68, metalness: 0.02 })
  );
  const bbMesh = new THREE.Mesh(
    track(new THREE.BoxGeometry(bb.widthMm, bb.heightMm, bb.depthMm)),
    [bbSideMat, bbSideMat, bbTopMat, bbSideMat, bbSideMat, bbSideMat]
  );
  bbMesh.position.set(bb.centerX, ELECTRONICS_CONFIG.deckTopY + bb.heightMm / 2, bb.centerZ);
  bbMesh.castShadow = true;
  bbMesh.receiveShadow = true;
  bbMesh.userData.partId = 'breadboard';
  group.add(bbMesh);

  // Small breadboard side dovetail locking tabs
  const tabGeo = track(new THREE.BoxGeometry(3.2, 5.2, 5.0));
  for (const tx of [-bb.widthMm / 2 + 18, 0, bb.widthMm / 2 - 18]) {
    const tab = new THREE.Mesh(tabGeo, bbSideMat);
    tab.position.set(bb.centerX + tx, ELECTRONICS_CONFIG.deckTopY + 2.6, bb.centerZ + bb.depthMm / 2 + 1.8);
    group.add(tab);
  }

  // --- 2. Shared materials for the 5-wire rainbow harnesses ---
  const ribbonMats = RIBBON_5_COLORS.map((hex) =>
    track(new THREE.MeshStandardMaterial({ color: hex, roughness: 0.56, metalness: 0.04 }))
  );

  const createDynamicRibbon = (axis: 'x' | 'y' | 'z', from: THREE.Vector3): DynamicRibbon => {
    const meshes: THREE.Mesh[] = [];
    for (let i = 0; i < 5; i++) {
      const m = new THREE.Mesh(new THREE.BufferGeometry(), ribbonMats[i]);
      m.castShadow = false;
      group.add(m);
      meshes.push(m);
    }
    return {
      meshes,
      lastTarget: new THREE.Vector3(Infinity, Infinity, Infinity),
      from: from.clone(),
      axis,
    };
  };

  const rebuildRibbon = (r: DynamicRibbon, to: THREE.Vector3, force = false) => {
    if (!force && r.lastTarget.distanceToSquared(to) < 1.0) return;
    r.lastTarget.copy(to);

    let midA: THREE.Vector3;
    let midB: THREE.Vector3;

    if (r.axis === 'y') {
      // Sweeps neatly along outer-right edge of Y rail straight into stationary Y motor blue box,
      // staying far left of ST7735 display (x ~ 200) and keypad (x ~ 196).
      midA = new THREE.Vector3(148, 22, -16);
      midB = new THREE.Vector3(160, 20, Math.max(12, to.z * 0.55));
    } else if (r.axis === 'x') {
      // Loops cleanly above the rear of the X/Y junction to follow sliding X stepper blue box
      midA = new THREE.Vector3(Math.min(148, (r.from.x + to.x) * 0.5 + 8), 38, (r.from.z + to.z) * 0.35 - 10);
      midB = new THREE.Vector3(to.x + 8, Math.max(38, to.y + 16), to.z - 14);
    } else {
      // Z ribbon gracefully drapes from left ULN2003 board behind the X carriage to Z stepper blue box
      midA = new THREE.Vector3(Math.max(4, r.from.x - 10), 34, (r.from.z + to.z) * 0.3 - 8);
      midB = new THREE.Vector3(to.x - 12, Math.max(42, to.y + 18), to.z - 18);
    }

    for (let i = 0; i < 5; i++) {
      const off = (i - 2) * 1.4;
      const curve = new THREE.CatmullRomCurve3([
        new THREE.Vector3(r.from.x + off, r.from.y, r.from.z),
        new THREE.Vector3(midA.x + off * 0.9, midA.y, midA.z),
        new THREE.Vector3(midB.x + off * 0.8, midB.y, midB.z),
        new THREE.Vector3(to.x + off * 0.65, to.y, to.z),
      ]);
      const oldGeo = r.meshes[i].geometry;
      r.meshes[i].geometry = new THREE.TubeGeometry(curve, 16, 0.58, 5, false);
      oldGeo.dispose();
    }
  };

  const yRibbon = createDynamicRibbon('y', options.ulnSockets.y);
  const xRibbon = createDynamicRibbon('x', options.ulnSockets.x);
  const zRibbon = createDynamicRibbon('z', options.ulnSockets.z);

  const updateMotorRibbons: BreadboardWiresHandle['updateMotorRibbons'] = ({
    yExitWorld,
    xExitWorld,
    zExitWorld,
  }) => {
    rebuildRibbon(yRibbon, yExitWorld);
    rebuildRibbon(xRibbon, xExitWorld);
    rebuildRibbon(zRibbon, zExitWorld);
  };

  // --- 3. Arched DuPont jumper wires connecting ESP32-S3 headers to each ULN2003 IN1..IN4 ---
  const espPos = ELECTRONICS_CONFIG.esp32;
  const espHeaderFrontZ = espPos.centerZ + espPos.depthMm / 2 - 2.0;
  const espHeaderTopY = espPos.baseY + 6.5;

  const connectDriver = (target: THREE.Vector3, espStartX: number, arcHeight: number, colorOffset: number) => {
    for (let i = 0; i < 4; i++) {
      const start = new THREE.Vector3(espStartX + i * 2.8, espHeaderTopY, espHeaderFrontZ);
      const end = new THREE.Vector3(target.x - 3.6 + i * 2.54, target.y, target.z);
      const mid1 = new THREE.Vector3(
        start.x + (end.x - start.x) * 0.25,
        arcHeight + (i % 2) * 3.0,
        start.z + (end.z - start.z) * 0.35
      );
      const mid2 = new THREE.Vector3(
        start.x + (end.x - start.x) * 0.72,
        arcHeight - 4 + (i % 2) * 2.2,
        start.z + (end.z - start.z) * 0.78
      );
      const curve = new THREE.CatmullRomCurve3([start, mid1, mid2, end]);
      const mat = track(
        new THREE.MeshStandardMaterial({
          color: JUMPER_COLORS[(i + colorOffset) % JUMPER_COLORS.length],
          roughness: 0.55,
          metalness: 0.04,
        })
      );
      const tube = new THREE.Mesh(track(new THREE.TubeGeometry(curve, 14, 0.55, 6, false)), mat);
      group.add(tube);
    }
  };

  connectDriver(options.ulnHeaders.z, 54, 32, 0);
  connectDriver(options.ulnHeaders.y, 70, 36, 2);
  connectDriver(options.ulnHeaders.x, 86, 33, 4);

  // --- 4. Jumper wires to HW-504 joystick on left edge ---
  const joy = ELECTRONICS_CONFIG.joystick;
  for (let i = 0; i < 5; i++) {
    const start = new THREE.Vector3(joy.centerX + 16.5, 4.2, joy.centerZ - 6 + i * 3.0);
    const end = new THREE.Vector3(bb.centerX - bb.widthMm / 2 + 10 + i * 3.2, bb.heightMm + 1.0, bb.centerZ + 12);
    const mid = new THREE.Vector3((start.x + end.x) / 2, 17 + (i % 2) * 2.5, (start.z + end.z) / 2);
    const curve = new THREE.CatmullRomCurve3([start, mid, end]);
    const mat = track(new THREE.MeshStandardMaterial({ color: JUMPER_COLORS[i], roughness: 0.55 }));
    group.add(new THREE.Mesh(track(new THREE.TubeGeometry(curve, 12, 0.52, 6, false)), mat));
  }

  // --- 5. Clean bus jumpers from right side of breadboard to left wall of 4x4 keypad ---
  const kp = ELECTRONICS_CONFIG.keypad;
  for (let i = 0; i < 4; i++) {
    const start = new THREE.Vector3(bb.centerX + bb.widthMm / 2 - 4, bb.heightMm + 1.0, bb.centerZ + 6 + i * 4.5);
    const end = new THREE.Vector3(kp.centerX - kp.widthMm / 2 + 1.5, 5.5, kp.centerZ - 16 + i * 4.5);
    const mid = new THREE.Vector3((start.x + end.x) / 2, 14 + i * 1.1, (start.z + end.z) / 2);
    const curve = new THREE.CatmullRomCurve3([start, mid, end]);
    const mat = track(new THREE.MeshStandardMaterial({ color: JUMPER_COLORS[(i + 3) % JUMPER_COLORS.length], roughness: 0.55 }));
    group.add(new THREE.Mesh(track(new THREE.TubeGeometry(curve, 12, 0.52, 6, false)), mat));
  }

  const dispose = () => {
    for (const r of [yRibbon, xRibbon, zRibbon]) {
      for (const m of r.meshes) m.geometry.dispose();
    }
    for (const d of disposables) d.dispose();
  };

  return { group, updateMotorRibbons, dispose };
}
