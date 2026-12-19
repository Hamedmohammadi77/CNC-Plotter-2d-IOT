/**
 * Rotary Pivot-Arm Z-Axis holding the dark-blue SGP-102 0.7 mm gel pen (photos 5 & 6).
 *
 * CRITICAL REAL-WORLD GEOMETRY:
 *   The 3rd 28BYJ-48 stepper is mounted HORIZONTALLY on the X carriage with its shaft
 *   pointing toward +Z (viewer). A 3D-printed clamp holds the angled dark-blue pen.
 *   Rotating around the shaft's Z axis pivots the pen along a smooth arc so the nib
 *   touches exact world (xMm, 0, worldZ) when zMm <= 0 and lifts clear when zMm > 0.
 */
import * as THREE from 'three';
import { MOTOR_28BYJ48_CONFIG, PEN_ARM_CONFIG } from '../geometryConfig';
import { createStepper28BYJ48, type Stepper28BYJ48Handle } from './Stepper28BYJ48';

export interface RotaryPenArmHandle {
  group: THREE.Group;
  zMotor: Stepper28BYJ48Handle;
  update(params: {
    tiltBelowHorizontalRad: number;
    pressure: number;
    zMm: number;
    penDown: boolean;
  }): void;
  dispose(): void;
}

export function createRotaryPenArm(): RotaryPenArmHandle {
  const group = new THREE.Group();
  group.name = 'rotary_pen_arm';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  const P = PEN_ARM_CONFIG;
  const M = MOTOR_28BYJ48_CONFIG;

  // Mount bracket securing the horizontal Z motor to the front flank of the X carriage
  const bracketMat = track(
    new THREE.MeshStandardMaterial({ color: 0x1d2025, roughness: 0.74, metalness: 0.08 })
  );
  const bracket = new THREE.Mesh(
    track(new THREE.BoxGeometry(28, 20, 14)),
    bracketMat
  );
  bracket.position.set(0, P.shaftPivotOffsetY - 1.5, 4.0);
  bracket.castShadow = true;
  group.add(bracket);

  // Horizontal Z 28BYJ-48 motor (shaft points toward +Z, blue rear housing pointing up -Y/+Z matching photo 5!)
  const zMotor = createStepper28BYJ48({
    serial: '2503169658',
    includePinion: false,
    shaftPointsDown: false,
    partId: 'stepper_z',
  });
  // Rotate so motor's +Y (top label & shaft) faces +Z (front of machine)
  zMotor.group.rotation.set(Math.PI / 2, 0, Math.PI);
  // Since shaft is offset -M.shaftOffsetMm along local Z, after rotation adjust Y so shaft axis sits at exact P.shaftPivotOffsetY!
  zMotor.group.position.set(0, P.shaftPivotOffsetY + M.shaftOffsetMm, -10.5);
  group.add(zMotor.group);

  // Pivoting arm group centered EXACTLY at the motor shaft axis (0, P.shaftPivotOffsetY, penZOffset)
  // Using local coordinate: shaft center = (0, 0, 0), pen tip lies along -X at distance P.armTipLengthMm!
  const armPivotZ = P.motorOffsetZ + 12.5; // matches computePenArmKinematics railCenterWorldZ offset
  const pivotGroup = new THREE.Group();
  pivotGroup.name = 'pen_arm_pivot';
  pivotGroup.position.set(0, P.shaftPivotOffsetY, armPivotZ);
  group.add(pivotGroup);

  // 3D-printed clamp collar + arm connecting shaft to angled SGP-102 pen barrel
  const clampMat = track(
    new THREE.MeshStandardMaterial({ color: 0x22262d, roughness: 0.68, metalness: 0.1 })
  );
  const shaftHub = new THREE.Mesh(
    track(new THREE.CylinderGeometry(5.6, 5.6, 8.5, 16)),
    clampMat
  );
  shaftHub.rotation.x = Math.PI / 2;
  shaftHub.position.set(0, 0, -5.0);
  shaftHub.castShadow = true;
  pivotGroup.add(shaftHub);

  // Coupling arm + machined horn flange reaching from Z motor shaft to pen holder clamp
  const shaftFlange = new THREE.Mesh(
    track(new THREE.CylinderGeometry(7.2, 7.2, 2.4, 20)),
    track(new THREE.MeshStandardMaterial({ color: 0xadb5bf, roughness: 0.28, metalness: 0.85 }))
  );
  shaftFlange.rotation.x = Math.PI / 2;
  shaftFlange.position.set(0, 0, -9.2);
  pivotGroup.add(shaftFlange);

  const armBar = new THREE.Mesh(
    track(new THREE.BoxGeometry(11.0, 9.0, 12.0)),
    clampMat
  );
  armBar.position.set(0, 0, -3.5);
  armBar.castShadow = true;
  pivotGroup.add(armBar);

  // Ring clamp gripping the lower rubber grip of the SGP-102 pen + steel tension screw
  const barrelClamp = new THREE.Mesh(
    track(new THREE.CylinderGeometry(5.5, 5.5, 11.0, 20)),
    clampMat
  );
  barrelClamp.rotation.z = Math.PI / 2;
  barrelClamp.position.set(0, 0, 0);
  barrelClamp.castShadow = true;
  pivotGroup.add(barrelClamp);

  const clampScrew = new THREE.Mesh(
    track(new THREE.CylinderGeometry(1.5, 1.5, 5.4, 10)),
    track(new THREE.MeshStandardMaterial({ color: 0xc8cdd4, roughness: 0.25, metalness: 0.88 }))
  );
  clampScrew.position.set(0, 6.0, 0);
  pivotGroup.add(clampScrew);

  // =========================================================================
  // SGP-102 0.7 mm Dark-Blue Gel Pen (matches photo 5 closely!)
  // Oriented strictly along the pivot's local X axis so its nib tip sits at
  // EXACT local coordinate (-P.armTipLengthMm, 0, 0) !!
  // =========================================================================
  const penGroup = new THREE.Group();
  penGroup.name = 'sgp102_gel_pen';
  penGroup.userData.partId = 'pen_arm';
  // Cylinder default axis is Y; rotating +Z by +PI/2 aligns +Y -> -X (tip pointing toward -X)!
  penGroup.rotation.z = Math.PI / 2;
  pivotGroup.add(penGroup);

  const tipLocalDist = P.armTipLengthMm;

  // Fine metal 0.7 mm ballpoint nib cone (tip sits at exact y = tipLocalDist => local -X = -tipLocalDist!)
  const nibMetalMat = track(
    new THREE.MeshStandardMaterial({ color: 0xd0d5dc, roughness: 0.22, metalness: 0.94 })
  );
  const nibTip = new THREE.Mesh(
    track(new THREE.ConeGeometry(1.2, 4.5, 16)),
    nibMetalMat
  );
  nibTip.position.y = tipLocalDist - 2.25;
  penGroup.add(nibTip);

  // Dark gray/black tapered nose cone
  const coneMat = track(
    new THREE.MeshStandardMaterial({ color: 0x20232a, roughness: 0.42, metalness: 0.15 })
  );
  const noseCone = new THREE.Mesh(
    track(new THREE.CylinderGeometry(1.3, P.penGripRadiusMm - 0.3, P.penTipConeLengthMm, 20)),
    coneMat
  );
  noseCone.position.y = tipLocalDist - 4.5 - P.penTipConeLengthMm / 2;
  noseCone.castShadow = true;
  penGroup.add(noseCone);

  // Matte black rubber finger grip
  const gripMat = track(
    new THREE.MeshStandardMaterial({ color: 0x16181c, roughness: 0.92, metalness: 0.02 })
  );
  const gripY = tipLocalDist - 4.5 - P.penTipConeLengthMm - P.penGripLengthMm / 2;
  const grip = new THREE.Mesh(
    track(new THREE.CylinderGeometry(P.penGripRadiusMm, P.penGripRadiusMm, P.penGripLengthMm, 20)),
    gripMat
  );
  grip.position.y = gripY;
  grip.castShadow = true;
  penGroup.add(grip);

  // Iconic white plastic collar ring (clearly visible in photo 5!)
  const whiteRing = new THREE.Mesh(
    track(new THREE.CylinderGeometry(P.penGripRadiusMm + 0.15, P.penGripRadiusMm + 0.15, 2.8, 20)),
    track(new THREE.MeshStandardMaterial({ color: 0xebeae4, roughness: 0.45, metalness: 0.05 }))
  );
  whiteRing.position.y = gripY - P.penGripLengthMm / 2 - 1.4;
  penGroup.add(whiteRing);

  // Translucent dark-blue SGP-102 barrel extending cleanly behind the clamp
  const barrelLen = 58;
  const barrelMat = track(
    new THREE.MeshPhysicalMaterial({
      color: 0x1d3f8f,
      roughness: 0.24,
      metalness: 0.04,
      clearcoat: 0.65,
      clearcoatRoughness: 0.18,
    })
  );
  const barrelY = gripY - P.penGripLengthMm / 2 - 2.8 - barrelLen / 2;
  const barrel = new THREE.Mesh(
    track(new THREE.CylinderGeometry(P.penBarrelRadiusMm, P.penBarrelRadiusMm, barrelLen, 20)),
    barrelMat
  );
  barrel.position.y = barrelY;
  barrel.castShadow = true;
  barrel.userData.partId = 'pen_arm';
  penGroup.add(barrel);

  // Solid dark-blue rear clicker cap
  const endCap = new THREE.Mesh(
    track(new THREE.CylinderGeometry(P.penBarrelRadiusMm - 0.4, P.penBarrelRadiusMm + 0.1, 10, 20)),
    track(new THREE.MeshStandardMaterial({ color: 0x173275, roughness: 0.36, metalness: 0.08 }))
  );
  endCap.position.y = barrelY - barrelLen / 2 - 5.0;
  endCap.castShadow = true;
  penGroup.add(endCap);

  // Subtle brass contact-pressure indicator halo at nib tip when pressing down on paper (zMm < 0)
  const pressureRingMat = track(
    new THREE.MeshBasicMaterial({
      color: 0x4fbfa7,
      transparent: true,
      opacity: 0,
      depthWrite: false,
      side: THREE.DoubleSide,
    })
  );
  const pressureRing = new THREE.Mesh(
    track(new THREE.RingGeometry(1.4, 3.6, 24)),
    pressureRingMat
  );
  pressureRing.rotation.x = -Math.PI / 2;
  pressureRing.position.set(-tipLocalDist, 0.25, armPivotZ);
  group.add(pressureRing);

  const update: RotaryPenArmHandle['update'] = ({ tiltBelowHorizontalRad, pressure, penDown }) => {
    // Rotating around local +Z by positive angle tilts the -X pen downward toward -Y (paper)!
    pivotGroup.rotation.z = tiltBelowHorizontalRad;
    zMotor.setShaftAngle(tiltBelowHorizontalRad * 2.0);

    // Subtle elastic pen-pressure ring beneath nib when contacting paper
    pressureRing.position.set(
      -Math.cos(tiltBelowHorizontalRad) * tipLocalDist,
      0.3,
      armPivotZ
    );
    if (penDown) {
      pressureRingMat.color.setHex(pressure > 0.3 ? 0xd8a85c : 0x4fbfa7);
      pressureRingMat.opacity = 0.25 + pressure * 0.55;
      const sc = 0.8 + pressure * 0.7;
      pressureRing.scale.set(sc, sc, 1);
    } else {
      pressureRingMat.opacity = 0;
    }
  };

  const dispose = () => {
    zMotor.dispose();
    for (const d of disposables) d.dispose();
  };

  return { group, zMotor, update, dispose };
}
