/**
 * Interactive 3D HW-504 / KY-023 2-Axis Analog Thumb Joystick (matches photo 1 & photo 7).
 *   - Black PCB with silkscreen pads (`GND`, `+5V`, `VRx`, `VRy`, `SW`) & 5 bent pins
 *   - Brushed metal gimbal cage housing
 *   - Sculpted matte black dome thumb cap (LatheGeometry) that visually tilts with drag
 *   - Clicking the thumb cap (`SW`) toggles Pen UP / DOWN
 */
import * as THREE from 'three';
import { ELECTRONICS_CONFIG } from '../geometryConfig';
import { createJoystickPcbTexture } from './textures';

export interface JoystickHw504Handle {
  group: THREE.Group;
  capHitTarget: THREE.Object3D;
  setTilt(normX: number, normY: number, pressed?: boolean): void;
  dispose(): void;
}

export function createJoystickHw504(maxAnisotropy = 4): JoystickHw504Handle {
  const cfg = ELECTRONICS_CONFIG.joystick;
  const group = new THREE.Group();
  group.name = 'joystick_hw504';
  group.position.set(cfg.centerX, cfg.baseY, cfg.centerZ);

  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // Black PCB resting flush on deck
  const pcbTex = track(createJoystickPcbTexture());
  pcbTex.anisotropy = maxAnisotropy;
  const topMat = track(
    new THREE.MeshStandardMaterial({ map: pcbTex, color: 0xffffff, roughness: 0.45, metalness: 0.08 })
  );
  const edgeMat = track(new THREE.MeshStandardMaterial({ color: 0x101216, roughness: 0.65 }));
  const pcb = new THREE.Mesh(
    track(new THREE.BoxGeometry(cfg.pcbWidthMm, 1.6, cfg.pcbDepthMm)),
    [edgeMat, edgeMat, topMat, edgeMat, edgeMat, edgeMat]
  );
  pcb.position.y = 0.8;
  pcb.castShadow = true;
  pcb.receiveShadow = true;
  pcb.userData.partId = 'joystick_hw504';
  group.add(pcb);

  // 5 bent gold header pins on right edge (+X facing breadboard)
  const pinMat = track(new THREE.MeshStandardMaterial({ color: 0xd9a84e, roughness: 0.25, metalness: 0.92 }));
  const pinGeo = track(new THREE.CylinderGeometry(0.45, 0.45, 8.0, 6));
  for (let i = 0; i < 5; i++) {
    const p = new THREE.Mesh(pinGeo, pinMat);
    p.rotation.z = Math.PI / 2;
    p.position.set(cfg.pcbWidthMm / 2 + 2.5, 3.2, -8 + i * 4.0);
    group.add(p);
  }

  // Brushed metal potentiometer gimbal frame
  const metalMat = track(new THREE.MeshStandardMaterial({ color: 0xbac0c8, roughness: 0.28, metalness: 0.85 }));
  const gimbal = new THREE.Mesh(track(new THREE.BoxGeometry(16, 12, 16)), metalMat);
  gimbal.position.set(1.5, 7.6, 0);
  gimbal.castShadow = true;
  gimbal.userData.partId = 'joystick_hw504';
  group.add(gimbal);

  // Side potentiometer trim blocks (dark green/black)
  const potMat = track(new THREE.MeshStandardMaterial({ color: 0x264c3a, roughness: 0.6 }));
  const potX = new THREE.Mesh(track(new THREE.BoxGeometry(4, 10, 11)), potMat);
  potX.position.set(11, 6.8, 0);
  group.add(potX);
  const potZ = new THREE.Mesh(track(new THREE.BoxGeometry(11, 10, 4)), potMat);
  potZ.position.set(1.5, 6.8, 9.8);
  group.add(potZ);

  // Articulated pivot group centered inside gimbal
  const stickPivot = new THREE.Group();
  stickPivot.position.set(1.5, 11.5, 0);
  group.add(stickPivot);

  // Sculpted matte black rubber thumb cap (LatheGeometry matching photo 1 silhouette!)
  const profile: THREE.Vector2[] = [
    new THREE.Vector2(0.0, 0.0),
    new THREE.Vector2(9.2, 0.0),
    new THREE.Vector2(10.2, 3.2),
    new THREE.Vector2(8.0, 7.5),
    new THREE.Vector2(3.8, 9.2),
    new THREE.Vector2(3.6, 12.2),
    new THREE.Vector2(9.2, 13.8),
    new THREE.Vector2(11.2, 15.6),
    new THREE.Vector2(10.4, 17.5),
    new THREE.Vector2(6.5, 18.2),
    new THREE.Vector2(0.0, 17.8),
  ];
  const capGeo = track(new THREE.LatheGeometry(profile, 28));
  const capMat = track(
    new THREE.MeshStandardMaterial({ color: 0x1c1e22, roughness: 0.88, metalness: 0.04 })
  );
  const capMesh = new THREE.Mesh(capGeo, capMat);
  capMesh.position.y = 0.0;
  capMesh.castShadow = true;
  capMesh.receiveShadow = true;
  capMesh.userData.partId = 'joystick_hw504';
  capMesh.userData.interactive = 'joystick';
  stickPivot.add(capMesh);

  // Dedicated raycast hit target (slightly larger than dome for effortless dragging/clicking)
  const capHitTarget = new THREE.Mesh(
    track(new THREE.SphereGeometry(14, 12, 10)),
    track(new THREE.MeshBasicMaterial({ visible: false }))
  );
  capHitTarget.position.set(0, 12, 0);
  capHitTarget.userData.partId = 'joystick_hw504';
  capHitTarget.userData.interactive = 'joystick';
  capHitTarget.layers.enable(1);
  stickPivot.add(capHitTarget);

  const setTilt = (normX: number, normY: number, pressed = false) => {
    const cx = Math.max(-1, Math.min(1, normX));
    const cy = Math.max(-1, Math.min(1, normY));
    const maxTilt = 0.42; // ~24 degrees realistic gimbal travel
    // Tilt X moves stick right/left (rotation.z negative moves top +X)
    stickPivot.rotation.z = -cx * maxTilt;
    // Tilt Y (bed +Y = -Z world) tilts top toward -Z (rotation.x negative)
    stickPivot.rotation.x = -cy * maxTilt;
    stickPivot.position.y = pressed ? 9.8 : 11.5;
  };

  const dispose = () => {
    for (const d of disposables) d.dispose();
  };

  return { group, capHitTarget, setTilt, dispose };
}
