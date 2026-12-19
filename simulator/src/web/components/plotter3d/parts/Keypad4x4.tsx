/**
 * Interactive 3D 4x4 Tactile Matrix Keypad matching VirtualTft.tsx labels:
 *   1 2 3 A
 *   4 5 6 B
 *   7 8 9 C
 *   * 0 # D  (red-accented `#` E-STOP key)
 */
import * as THREE from 'three';
import { ELECTRONICS_CONFIG } from '../geometryConfig';
import { createKeycapTexture } from './textures';

export const KEYPAD_LABELS = [
  '1', '2', '3', 'A',
  '4', '5', '6', 'B',
  '7', '8', '9', 'C',
  '*', '0', '#', 'D',
] as const;

export interface Keypad4x4Handle {
  group: THREE.Group;
  keyMeshes: THREE.Mesh[];
  pulseKey(label: string): void;
  stepAnimations(dt: number): void;
  dispose(): void;
}

export function createKeypad4x4(maxAnisotropy = 4): Keypad4x4Handle {
  const cfg = ELECTRONICS_CONFIG.keypad;
  const group = new THREE.Group();
  group.name = 'keypad_4x4';
  group.position.set(cfg.centerX, cfg.baseY, cfg.centerZ);
  group.rotation.y = cfg.rotY;

  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // Low-profile sloped desk housing grounded flush at local Y = 0
  const housingMat = track(new THREE.MeshStandardMaterial({ color: 0x1a1d22, roughness: 0.72, metalness: 0.08 }));
  const wedgeShape = new THREE.Shape();
  wedgeShape.moveTo(-cfg.depthMm / 2, 0);
  wedgeShape.lineTo(cfg.depthMm / 2, 0);
  wedgeShape.lineTo(cfg.depthMm / 2, 4.5);
  wedgeShape.lineTo(-cfg.depthMm / 2, 18.0);
  wedgeShape.closePath();
  const wedgeGeo = track(
    new THREE.ExtrudeGeometry(wedgeShape, { depth: cfg.widthMm, bevelEnabled: true, bevelThickness: 0.8, bevelSize: 0.8, bevelSegments: 2 })
  );
  const wedge = new THREE.Mesh(wedgeGeo, housingMat);
  wedge.rotation.y = -Math.PI / 2;
  wedge.position.set(cfg.widthMm / 2, 0.8, 0);
  wedge.castShadow = true;
  wedge.receiveShadow = true;
  wedge.userData.partId = 'keypad_4x4';
  group.add(wedge);

  // Sloped plate holding the 16 tactile keys
  const plate = new THREE.Group();
  plate.position.set(0, 11.4, 0);
  plate.rotation.x = Math.atan2(18.0 - 4.5, cfg.depthMm);
  group.add(plate);

  const keySideMat = track(new THREE.MeshStandardMaterial({ color: 0x20242a, roughness: 0.55, metalness: 0.08 }));
  const keyDangerSideMat = track(new THREE.MeshStandardMaterial({ color: 0x7c1c1c, roughness: 0.5, metalness: 0.08 }));
  const keyGeo = track(new THREE.BoxGeometry(12.8, 4.8, 12.8));

  const keyMeshes: THREE.Mesh[] = [];
  const keyPressDepth = new Map<string, number>();

  for (let r = 0; r < 4; r++) {
    for (let c = 0; c < 4; c++) {
      const label = KEYPAD_LABELS[r * 4 + c];
      const isDanger = label === '#';
      const tex = track(createKeycapTexture(label, isDanger));
      tex.anisotropy = maxAnisotropy;
      const topMat = track(
        new THREE.MeshStandardMaterial({
          map: tex,
          color: 0xffffff,
          roughness: 0.42,
          metalness: 0.06,
        })
      );
      const side = isDanger ? keyDangerSideMat : keySideMat;
      const mesh = new THREE.Mesh(keyGeo, [side, side, topMat, side, side, side]);
      mesh.position.set(-22.5 + c * 15.0, 2.8, -22.5 + r * 15.0);
      mesh.castShadow = true;
      mesh.receiveShadow = true;
      mesh.userData.partId = 'keypad_4x4';
      mesh.userData.keypadKey = label;
      mesh.userData.baseY = 2.8;
      mesh.layers.enable(1);
      plate.add(mesh);
      keyMeshes.push(mesh);
      keyPressDepth.set(label, 0);
    }
  }

  const pulseKey = (label: string) => {
    keyPressDepth.set(label, 1.0);
  };

  const stepAnimations = (dt: number) => {
    for (const mesh of keyMeshes) {
      const label = mesh.userData.keypadKey as string;
      const val = keyPressDepth.get(label) ?? 0;
      if (val > 0.001) {
        const next = Math.max(0, val - dt * 5.2);
        keyPressDepth.set(label, next);
        mesh.position.y = (mesh.userData.baseY as number) - next * 2.2;
      } else if (mesh.position.y !== mesh.userData.baseY) {
        mesh.position.y = mesh.userData.baseY as number;
      }
    }
  };

  const dispose = () => {
    for (const d of disposables) d.dispose();
  };

  return { group, keyMeshes, pulseKey, stepAnimations, dispose };
}
