import * as THREE from 'three';
import { ELECTRONICS_CONFIG } from '../geometryConfig';

export type TactileAction = 'ESTOP' | 'PAUSE_RESUME' | 'HOME' | 'PEN_TOGGLE' | 'JOY_MODE';

export interface TactileButtonsHandle {
  group: THREE.Group;
  hitMeshes: THREE.Object3D[];
  pulse(action: TactileAction): void;
  update(joyMode: 'JOG' | 'MENU', dt: number): void;
  dispose(): void;
}

const BUTTON_DEFS: Array<{ id: Exclude<TactileAction, 'JOY_MODE'>; color: number; dx: number; dz: number }> = [
  { id: 'ESTOP', color: 0xef4444, dx: -21, dz: 0 },
  { id: 'PAUSE_RESUME', color: 0xf59e0b, dx: -7, dz: 0 },
  { id: 'HOME', color: 0xd8a85c, dx: 7, dz: 0 },
  { id: 'PEN_TOGGLE', color: 0x4fbfa7, dx: 21, dz: 0 },
];

export function createTactileButtons(): TactileButtonsHandle {
  const group = new THREE.Group();
  group.name = 'future_tactile_controls';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => { disposables.push(x); return x; };

  const podCfg = ELECTRONICS_CONFIG.tactilePod;
  const pod = new THREE.Group();
  pod.position.set(podCfg.centerX, podCfg.baseY, podCfg.centerZ);
  group.add(pod);

  const housingMat = track(new THREE.MeshStandardMaterial({ color: 0x1b1e24, roughness: 0.7, metalness: 0.1 }));
  const basePlate = new THREE.Mesh(track(new THREE.BoxGeometry(62, 4.2, 20)), housingMat);
  basePlate.position.y = 2.1; basePlate.castShadow = true; basePlate.receiveShadow = true;
  basePlate.userData.partId = 'tactile_buttons';
  pod.add(basePlate);

  const hitMeshes: THREE.Object3D[] = [];
  const capMap = new Map<TactileAction, { mesh: THREE.Mesh; baseY: number; depth: number }>();

  for (const b of BUTTON_DEFS) {
    const collar = new THREE.Mesh(track(new THREE.CylinderGeometry(5.2, 5.5, 2.0, 16)), housingMat);
    collar.position.set(b.dx, 5.0, b.dz);
    pod.add(collar);
    const mat = track(new THREE.MeshStandardMaterial({ color: b.color, roughness: 0.35, metalness: 0.08, emissive: b.color, emissiveIntensity: 0.18 }));
    const cap = new THREE.Mesh(track(new THREE.CylinderGeometry(4.1, 4.3, 3.2, 16)), mat);
    cap.position.set(b.dx, 6.8, b.dz);
    cap.castShadow = true;
    cap.userData.partId = 'tactile_buttons';
    cap.userData.tactileAction = b.id;
    cap.layers.enable(1);
    pod.add(cap);
    hitMeshes.push(cap);
    capMap.set(b.id, { mesh: cap, baseY: 6.8, depth: 0 });
  }

  const mCfg = ELECTRONICS_CONFIG.modeButton;
  const modePod = new THREE.Group();
  modePod.position.set(mCfg.centerX, mCfg.baseY, mCfg.centerZ);
  group.add(modePod);

  const modeBase = new THREE.Mesh(track(new THREE.BoxGeometry(22, 3.8, 16)), housingMat);
  modeBase.position.y = 1.9; modeBase.castShadow = true;
  modePod.add(modeBase);

  const modeMat = track(new THREE.MeshStandardMaterial({ color: 0x38bdf8, emissive: 0x38bdf8, emissiveIntensity: 0.35, roughness: 0.35 }));
  const modeCap = new THREE.Mesh(track(new THREE.CylinderGeometry(4.4, 4.6, 3.2, 16)), modeMat);
  modeCap.position.set(0, 5.2, 0);
  modeCap.userData.partId = 'joy_mode_btn';
  modeCap.userData.tactileAction = 'JOY_MODE';
  modeCap.layers.enable(1);
  modePod.add(modeCap);
  hitMeshes.push(modeCap);
  capMap.set('JOY_MODE', { mesh: modeCap, baseY: 5.2, depth: 0 });

  const pulse = (action: TactileAction) => {
    const rec = capMap.get(action);
    if (rec) rec.depth = 1;
  };

  const update = (joyMode: 'JOG' | 'MENU', dt: number) => {
    modeMat.color.setHex(joyMode === 'MENU' ? 0x4fbfa7 : 0x38bdf8);
    modeMat.emissive.setHex(joyMode === 'MENU' ? 0x4fbfa7 : 0x38bdf8);
    for (const rec of capMap.values()) {
      if (rec.depth > 0.001) {
        rec.depth = Math.max(0, rec.depth - dt * 5.0);
        rec.mesh.position.y = rec.baseY - rec.depth * 1.6;
      } else {
        rec.mesh.position.y = rec.baseY;
      }
    }
  };

  const dispose = () => { for (const d of disposables) d.dispose(); };
  return { group, hitMeshes, pulse, update, dispose };
}