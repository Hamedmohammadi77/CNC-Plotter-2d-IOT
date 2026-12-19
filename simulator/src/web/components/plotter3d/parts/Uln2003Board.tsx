/**
 * Reusable green ULN2003 Darlington stepper driver PCB matching photos 4, 6 & 7:
 *   - Silkscreened green PCB (`IN1..IN4`, `A B C D`, `5-12V`)
 *   - Black DIP-16 ULN2003A IC chip
 *   - White 5-pin JST-XH motor socket facing the gantry
 *   - 4 animated phase LEDs (A, B, C, D) driven by live 8-step half-stepping sequence
 */
import * as THREE from 'three';
import { ELECTRONICS_CONFIG } from '../geometryConfig';
import { createUln2003PcbTexture } from './textures';

/** Standard 28BYJ-48 8-step half-stepping phase excitation table (bits A,B,C,D). */
export const HALF_STEP_PHASES = [
  0b0001, // 0: A
  0b0011, // 1: A+B
  0b0010, // 2: B
  0b0110, // 3: B+C
  0b0100, // 4: C
  0b1100, // 5: C+D
  0b1000, // 6: D
  0b1001, // 7: D+A
] as const;

export interface Uln2003BoardHandle {
  group: THREE.Group;
  socketLocal: THREE.Vector3;
  headerLocal: THREE.Vector3;
  updatePhaseLeds(energized: boolean, halfStepIndex: number): void;
  dispose(): void;
}

export function createUln2003Board(options: {
  axisLabel: 'X' | 'Y' | 'Z';
  position: [number, number, number];
  maxAnisotropy?: number;
}): Uln2003BoardHandle {
  const cfg = ELECTRONICS_CONFIG.ulnBoards;
  const group = new THREE.Group();
  group.name = `uln2003_${options.axisLabel.toLowerCase()}`;
  group.position.set(options.position[0], options.position[1], options.position[2]);

  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // Green PCB substrate grounded flush at local Y = 0
  const pcbTex = track(createUln2003PcbTexture(options.axisLabel));
  pcbTex.anisotropy = options.maxAnisotropy ?? 4;
  const topMat = track(
    new THREE.MeshStandardMaterial({ map: pcbTex, color: 0xffffff, roughness: 0.45, metalness: 0.08 })
  );
  const edgeMat = track(
    new THREE.MeshStandardMaterial({ color: 0x16522d, roughness: 0.6, metalness: 0.05 })
  );
  const pcbGeo = track(new THREE.BoxGeometry(cfg.widthMm, cfg.heightMm, cfg.depthMm));
  const pcb = new THREE.Mesh(pcbGeo, [edgeMat, edgeMat, topMat, edgeMat, edgeMat, edgeMat]);
  pcb.position.y = cfg.heightMm / 2;
  pcb.castShadow = true;
  pcb.receiveShadow = true;
  pcb.userData.partId = `uln2003_${options.axisLabel.toLowerCase()}`;
  group.add(pcb);

  // Black DIP-16 ULN2003A Darlington array IC
  const icMat = track(new THREE.MeshStandardMaterial({ color: 0x16181c, roughness: 0.58, metalness: 0.1 }));
  const ic = new THREE.Mesh(track(new THREE.BoxGeometry(19, 3.6, 7.6)), icMat);
  ic.position.set(-2.5, cfg.heightMm + 1.8, -0.5);
  ic.castShadow = true;
  ic.userData.partId = `uln2003_${options.axisLabel.toLowerCase()}`;
  group.add(ic);

  // White 5-pin JST-XH motor socket on front edge (+Z facing gantry)
  const jstMat = track(new THREE.MeshStandardMaterial({ color: 0xf1f0ec, roughness: 0.6, metalness: 0.02 }));
  const jst = new THREE.Mesh(track(new THREE.BoxGeometry(15.2, 7.0, 5.8)), jstMat);
  jst.position.set(-1.5, cfg.heightMm + 3.5, cfg.depthMm / 2 - 4.0);
  jst.castShadow = true;
  group.add(jst);

  // IN1..IN4 header block on rear edge (-Z facing breadboard)
  const hdrMat = track(new THREE.MeshStandardMaterial({ color: 0x15171a, roughness: 0.72, metalness: 0.05 }));
  const hdr = new THREE.Mesh(track(new THREE.BoxGeometry(11, 2.5, 2.6)), hdrMat);
  hdr.position.set(-4.5, cfg.heightMm + 1.25, -cfg.depthMm / 2 + 2.8);
  group.add(hdr);

  // 4 Gold header pins inside IN1..IN4
  const goldMat = track(new THREE.MeshStandardMaterial({ color: 0xd9a84e, roughness: 0.25, metalness: 0.92 }));
  const pinGeo = track(new THREE.CylinderGeometry(0.4, 0.4, 8.5, 6));
  for (let i = 0; i < 4; i++) {
    const p = new THREE.Mesh(pinGeo, goldMat);
    p.position.set(-8.2 + i * 2.54, cfg.heightMm + 4.2, -cfg.depthMm / 2 + 2.8);
    group.add(p);
  }

  // 4 Animated phase LEDs (A, B, C, D) along the front side
  const ledGeo = track(new THREE.SphereGeometry(1.45, 12, 10));
  const ledMats: THREE.MeshStandardMaterial[] = [];
  for (let i = 0; i < 4; i++) {
    const mat = track(
      new THREE.MeshStandardMaterial({
        color: 0x5c1a18,
        emissive: 0xff3b2f,
        emissiveIntensity: 0.0,
        roughness: 0.22,
        metalness: 0.05,
      })
    );
    ledMats.push(mat);
    const led = new THREE.Mesh(ledGeo, mat);
    led.position.set(-7.5 + i * 5.0, cfg.heightMm + 1.2, -6.5);
    group.add(led);
  }

  // 5-12V power jumper header
  const pwrCap = new THREE.Mesh(track(new THREE.BoxGeometry(5.5, 5.2, 2.6)), track(new THREE.MeshStandardMaterial({ color: 0xd8a85c, roughness: 0.35, metalness: 0.5 })));
  pwrCap.position.set(10.5, cfg.heightMm + 2.6, -cfg.depthMm / 2 + 2.8);
  group.add(pwrCap);

  const socketLocal = new THREE.Vector3(-1.5, cfg.heightMm + 7.0, cfg.depthMm / 2 - 4.0);
  const headerLocal = new THREE.Vector3(-4.5, cfg.heightMm + 7.5, -cfg.depthMm / 2 + 2.8);

  const updatePhaseLeds = (energized: boolean, halfStepIndex: number) => {
    const idx = ((Math.round(halfStepIndex) % 8) + 8) % 8;
    const mask = energized ? HALF_STEP_PHASES[idx] : 0;
    for (let i = 0; i < 4; i++) {
      const on = (mask & (1 << i)) !== 0;
      ledMats[i].emissiveIntensity = on ? 2.1 : 0.0;
      ledMats[i].color.setHex(on ? 0xff6257 : 0x521c1a);
    }
  };

  const dispose = () => {
    for (const d of disposables) d.dispose();
  };

  return { group, socketLocal, headerLocal, updatePhaseLeds, dispose };
}
