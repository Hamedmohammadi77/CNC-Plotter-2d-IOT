/**
 * Reusable realistic 28BYJ-48 5V stepper motor assembly matching photos 4, 5, 6 & 7:
 *   - Brushed silver cylindrical gear-motor can with stamped top label
 *   - Two stamped mounting ears with M3 screw heads
 *   - Iconic blue plastic rear coil/gear housing box
 *   - Offset brass/steel D-shaft with optional rotating toothed pinion gear
 */
import * as THREE from 'three';
import { MOTOR_28BYJ48_CONFIG } from '../geometryConfig';
import { createStepperTopLabelTexture } from './textures';

export interface Stepper28BYJ48Handle {
  group: THREE.Group;
  shaftGroup: THREE.Group;
  /** World-space approximation offset of the blue coil box wire exit in local coords */
  wireExitLocal: THREE.Vector3;
  setShaftAngle(angleRad: number): void;
  dispose(): void;
}

export function createStepper28BYJ48(options: {
  serial: string;
  includePinion?: boolean;
  shaftPointsDown?: boolean;
  partId?: string;
}): Stepper28BYJ48Handle {
  const M = MOTOR_28BYJ48_CONFIG;
  const group = new THREE.Group();
  group.name = options.partId ?? `stepper_${options.serial}`;
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // Materials
  const silverSideMat = track(
    new THREE.MeshStandardMaterial({
      color: 0xc2c8d0,
      roughness: 0.28,
      metalness: 0.88,
    })
  );
  const topLabelTex = track(createStepperTopLabelTexture(options.serial));
  const silverTopMat = track(
    new THREE.MeshStandardMaterial({
      map: topLabelTex,
      color: 0xffffff,
      roughness: 0.34,
      metalness: 0.72,
    })
  );
  const bluePlasticMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x1d5fd1,
      roughness: 0.42,
      metalness: 0.05,
    })
  );
  const brassMat = track(
    new THREE.MeshStandardMaterial({
      color: 0xd4a652,
      roughness: 0.25,
      metalness: 0.9,
    })
  );
  const darkSteelMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x333840,
      roughness: 0.48,
      metalness: 0.75,
    })
  );

  // Silver cylindrical motor body (local origin at base center Y = 0)
  const canGeo = track(new THREE.CylinderGeometry(M.bodyRadiusMm, M.bodyRadiusMm, M.bodyHeightMm, 28));
  const can = new THREE.Mesh(canGeo, [silverSideMat, silverTopMat, silverSideMat]);
  can.position.y = M.bodyHeightMm / 2;
  can.castShadow = true;
  can.receiveShadow = true;
  if (options.partId) can.userData.partId = options.partId;
  group.add(can);

  // Stamped mounting ears (left/right flanges)
  const earShape = new THREE.Shape();
  earShape.absarc(0, 0, M.earRadiusMm, -Math.PI / 2, Math.PI / 2, false);
  earShape.lineTo(-9, M.earRadiusMm);
  earShape.lineTo(-9, -M.earRadiusMm);
  earShape.closePath();
  const earHole = new THREE.Path();
  earHole.absarc(0, 0, M.earHoleRadiusMm, 0, Math.PI * 2, true);
  earShape.holes.push(earHole);
  const earGeo = track(
    new THREE.ExtrudeGeometry(earShape, { depth: M.earThicknessMm, bevelEnabled: false })
  );

  const screwHeadGeo = track(new THREE.CylinderGeometry(2.4, 2.4, 1.8, 12));
  for (const side of [-1, 1]) {
    const ear = new THREE.Mesh(earGeo, silverSideMat);
    ear.rotation.x = Math.PI / 2;
    if (side === -1) ear.rotation.z = Math.PI;
    ear.position.set(side * (M.earWidthMm / 2 - M.earRadiusMm), 1.6, 0);
    ear.castShadow = true;
    group.add(ear);

    const screw = new THREE.Mesh(screwHeadGeo, darkSteelMat);
    screw.position.set(side * (M.earWidthMm / 2 - M.earRadiusMm), 2.5, 0);
    group.add(screw);
  }

  // Iconic blue plastic coil housing protruding from rear (+Z side)
  const blueGeo = track(new THREE.BoxGeometry(M.blueBoxWidthMm, M.blueBoxHeightMm, M.blueBoxDepthMm));
  const blueBox = new THREE.Mesh(blueGeo, bluePlasticMat);
  blueBox.position.set(0, M.blueBoxHeightMm / 2 + 0.5, M.bodyRadiusMm * 0.62);
  blueBox.castShadow = true;
  if (options.partId) blueBox.userData.partId = options.partId;
  group.add(blueBox);

  // Subtle rounded cap over top of blue wire exit
  const blueLipGeo = track(new THREE.BoxGeometry(M.blueBoxWidthMm - 2.4, 3.0, 5.2));
  const blueLip = new THREE.Mesh(blueLipGeo, bluePlasticMat);
  blueLip.position.set(0, M.blueBoxHeightMm + 1.0, M.bodyRadiusMm * 0.62 + 2.0);
  group.add(blueLip);

  // Offset output shaft group (rotates cleanly with motor steps!)
  const shaftGroup = new THREE.Group();
  const shaftY = options.shaftPointsDown ? -0.5 : M.bodyHeightMm;
  shaftGroup.position.set(0, shaftY, -M.shaftOffsetMm);
  group.add(shaftGroup);

  const collarGeo = track(new THREE.CylinderGeometry(4.5, 4.5, 2.2, 16));
  const collar = new THREE.Mesh(collarGeo, brassMat);
  collar.position.y = options.shaftPointsDown ? -0.5 : 1.0;
  shaftGroup.add(collar);

  const shaftGeo = track(new THREE.CylinderGeometry(M.shaftRadiusMm, M.shaftRadiusMm, M.shaftLengthMm, 16));
  const shaft = new THREE.Mesh(shaftGeo, brassMat);
  shaft.position.y = options.shaftPointsDown ? -M.shaftLengthMm / 2 : M.shaftLengthMm / 2;
  shaftGroup.add(shaft);

  // Optional toothed black pinion gear meshing with rail rack
  if (options.includePinion) {
    const teeth = 11;
    const gearShape = new THREE.Shape();
    const outerR = 6.8;
    const rootR = 4.6;
    for (let i = 0; i < teeth; i++) {
      const a0 = (i / teeth) * Math.PI * 2;
      const a1 = ((i + 0.25) / teeth) * Math.PI * 2;
      const a2 = ((i + 0.5) / teeth) * Math.PI * 2;
      const a3 = ((i + 0.75) / teeth) * Math.PI * 2;
      if (i === 0) gearShape.moveTo(Math.cos(a0) * rootR, Math.sin(a0) * rootR);
      else gearShape.lineTo(Math.cos(a0) * rootR, Math.sin(a0) * rootR);
      gearShape.lineTo(Math.cos(a1) * outerR, Math.sin(a1) * outerR);
      gearShape.lineTo(Math.cos(a2) * outerR, Math.sin(a2) * outerR);
      gearShape.lineTo(Math.cos(a3) * rootR, Math.sin(a3) * rootR);
    }
    gearShape.closePath();
    const gearGeo = track(
      new THREE.ExtrudeGeometry(gearShape, { depth: 5.0, bevelEnabled: false })
    );
    const gearMat = track(new THREE.MeshStandardMaterial({ color: 0x1a1d21, roughness: 0.65, metalness: 0.08 }));
    const gear = new THREE.Mesh(gearGeo, gearMat);
    gear.rotation.x = Math.PI / 2;
    gear.position.y = options.shaftPointsDown ? -2.0 : 4.5;
    shaftGroup.add(gear);

    // Subtle brass phase index dot so pinion rotation is unmistakably readable!
    const marker = new THREE.Mesh(
      track(new THREE.BoxGeometry(1.6, 1.4, 3.8)),
      brassMat
    );
    marker.position.set(0, options.shaftPointsDown ? -7.2 : 7.0, 2.2);
    shaftGroup.add(marker);
  }

  const wireExitLocal = new THREE.Vector3(0, M.blueBoxHeightMm * 0.75, M.bodyRadiusMm * 0.62 + M.blueBoxDepthMm * 0.45);

  const setShaftAngle = (angleRad: number) => {
    shaftGroup.rotation.y = angleRad;
  };

  const dispose = () => {
    for (const d of disposables) d.dispose();
  };

  return { group, shaftGroup, wireExitLocal, setShaftAngle, dispose };
}
