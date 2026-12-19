/**
 * Cantilevered Black 3D-Printed FDM Rack-and-Pinion X/Y Gantry (matches photos 4, 5 & 6).
 *   - Fixed Y rail along right edge of bed with InstancedMesh rack teeth
 *   - Stationary Y 28BYJ-48 motor + rotating pinion proportional to yMm
 *   - Sliding Y carriage carrying cantilevered X rail over paper
 *   - X 28BYJ-48 motor near X/Y junction + rotating pinion proportional to xMm
 *   - Sliding X carriage supporting the horizontal rotary Z pen arm
 *   - Visual backlash reversal pulse indicator ring on gear direction reversals
 */
import * as THREE from 'three';
import { GANTRY_CONFIG, KINEMATICS } from '../geometryConfig';
import { createStepper28BYJ48, type Stepper28BYJ48Handle } from './Stepper28BYJ48';
import { createFdmBumpTexture } from './textures';

export interface RackRailGantryHandle {
  group: THREE.Group;
  xCarriageMount: THREE.Group; // attach RotaryPenArm here in X-rail space
  yMotor: Stepper28BYJ48Handle;
  xMotor: Stepper28BYJ48Handle;
  yWireAnchor: THREE.Vector3;
  xWireAnchor: THREE.Vector3;
  updatePositions(params: {
    pivotWorldX: number;
    railCenterWorldZ: number;
    xMm: number;
    yMm: number;
    backlashPulseX: number; // 0..1 visual highlight pulse
    backlashPulseY: number;
  }): void;
  dispose(): void;
}

export function createRackRailGantry(maxAnisotropy = 4): RackRailGantryHandle {
  const group = new THREE.Group();
  group.name = 'rack_rail_gantry';
  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // Matte black 3D-printed FDM plastic with subtle horizontal layer-line bump texture
  const fdmBump = track(createFdmBumpTexture());
  fdmBump.anisotropy = maxAnisotropy;
  const fdmMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x1d2025,
      bumpMap: fdmBump,
      bumpScale: 0.22,
      roughness: 0.72,
      metalness: 0.08,
    })
  );
  const fdmTrimMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x262a31,
      bumpMap: fdmBump,
      bumpScale: 0.14,
      roughness: 0.56,
      metalness: 0.12,
    })
  );
  const backlashMatX = track(
    new THREE.MeshStandardMaterial({
      color: 0xd8a85c,
      emissive: 0xd8a85c,
      emissiveIntensity: 0,
      transparent: true,
      opacity: 0,
      roughness: 0.35,
    })
  );
  const backlashMatY = track(
    new THREE.MeshStandardMaterial({
      color: 0xe0944d,
      emissive: 0xe0944d,
      emissiveIntensity: 0,
      transparent: true,
      opacity: 0,
      roughness: 0.35,
    })
  );

  // =========================================================================
  // 1. FIXED Y RAIL (runs along right edge of the paper bed)
  // =========================================================================
  const yr = GANTRY_CONFIG.yRail;
  const yLen = yr.maxZ - yr.minZ;
  const yCenterZ = (yr.minZ + yr.maxZ) / 2;

  const yRailBase = new THREE.Mesh(
    track(new THREE.BoxGeometry(yr.widthMm, 4.0, yLen)),
    fdmMat
  );
  yRailBase.position.set(yr.centerX, 2.0, yCenterZ);
  yRailBase.castShadow = true;
  yRailBase.receiveShadow = true;
  yRailBase.userData.partId = 'y_rail';
  group.add(yRailBase);

  // Side guide walls along Y rail
  const yWallGeo = track(new THREE.BoxGeometry(4.2, yr.heightMm - 4.0, yLen));
  for (const s of [-1, 1]) {
    const w = new THREE.Mesh(yWallGeo, fdmTrimMat);
    w.position.set(yr.centerX + s * (yr.widthMm / 2 - 2.1), 4.0 + (yr.heightMm - 4.0) / 2, yCenterZ);
    w.castShadow = true;
    w.receiveShadow = true;
    group.add(w);
  }

  // Y rail mounting ears with screw heads (matches rounded black tabs in photo 4!)
  const earCylGeo = track(new THREE.CylinderGeometry(yr.mountEarRadiusMm, yr.mountEarRadiusMm, 3.6, 16));
  const screwGeo = track(new THREE.CylinderGeometry(2.1, 2.1, 1.4, 12));
  const screwMat = track(new THREE.MeshStandardMaterial({ color: 0xb6bec8, roughness: 0.25, metalness: 0.88 }));
  for (const mz of [yr.minZ + 6, yr.maxZ - 6]) {
    const ear = new THREE.Mesh(earCylGeo, fdmMat);
    ear.position.set(yr.centerX + yr.widthMm / 2 + 2.5, 1.8, mz);
    ear.castShadow = true;
    group.add(ear);
    const sc = new THREE.Mesh(screwGeo, screwMat);
    sc.position.set(ear.position.x, 4.2, mz);
    group.add(sc);
  }

  // Integrated Y rack teeth using InstancedMesh
  const yToothCount = Math.floor((yLen - 10) / KINEMATICS.rackToothPitchMm);
  const toothGeo = track(
    new THREE.BoxGeometry(KINEMATICS.rackToothHeightMm * 1.4, 5.2, KINEMATICS.rackToothWidthMm)
  );
  const yRackInst = new THREE.InstancedMesh(toothGeo, fdmMat, yToothCount);
  const dummy = new THREE.Object3D();
  for (let i = 0; i < yToothCount; i++) {
    dummy.position.set(
      yr.centerX + yr.rackOffsetX - 1.2,
      7.2,
      yr.minZ + 6 + i * KINEMATICS.rackToothPitchMm
    );
    dummy.rotation.set(0, 0, 0);
    dummy.scale.set(1, 1, 1);
    dummy.updateMatrix();
    yRackInst.setMatrixAt(i, dummy.matrix);
  }
  yRackInst.instanceMatrix.needsUpdate = true;
  yRackInst.computeBoundingSphere();
  group.add(yRackInst);

  // Stationary Y 28BYJ-48 stepper motor mounted near bottom-right of Y rail (photo 4!)
  const yMotor = createStepper28BYJ48({
    serial: '2311229714',
    includePinion: true,
    shaftPointsDown: true,
    partId: 'stepper_y',
  });
  yMotor.group.position.set(yr.motorX, yr.motorBaseY, yr.motorZ);
  yMotor.group.rotation.y = Math.PI / 2;
  group.add(yMotor.group);

  // Y backlash visual pulse ring around Y motor shaft
  const blRingGeo = track(new THREE.TorusGeometry(9.0, 1.0, 8, 24));
  const blRingY = new THREE.Mesh(blRingGeo, backlashMatY);
  blRingY.rotation.x = Math.PI / 2;
  blRingY.position.set(yr.motorX, yr.motorBaseY + 0.8, yr.motorZ);
  group.add(blRingY);

  // =========================================================================
  // 2. MOVING Y CARRIAGE + CANTILEVERED X RAIL
  // =========================================================================
  const yCarriageGroup = new THREE.Group();
  yCarriageGroup.name = 'y_carriage_and_x_rail';
  group.add(yCarriageGroup);

  const yc = GANTRY_CONFIG.yCarriage;
  const yBlock = new THREE.Mesh(
    track(new THREE.BoxGeometry(yc.widthMm, yc.heightMm, yc.depthMm)),
    fdmTrimMat
  );
  yBlock.position.set(yr.centerX, yc.bottomY + yc.heightMm / 2, 0);
  yBlock.castShadow = true;
  yBlock.receiveShadow = true;
  yCarriageGroup.add(yBlock);

  // Cantilevered X rail extending left (-X) over the paper bed
  const xr = GANTRY_CONFIG.xRail;
  const xLen = xr.rightX - xr.leftX;
  const xCenter = (xr.leftX + xr.rightX) / 2;

  const xRailBase = new THREE.Mesh(
    track(new THREE.BoxGeometry(xLen, 4.0, xr.widthMm)),
    fdmMat
  );
  xRailBase.position.set(xCenter, xr.bottomY + 2.0, 0);
  xRailBase.castShadow = true;
  xRailBase.receiveShadow = true;
  xRailBase.userData.partId = 'x_rail';
  yCarriageGroup.add(xRailBase);

  // Front & rear guide walls along X rail
  const xWallGeo = track(new THREE.BoxGeometry(xLen, xr.heightMm - 4.0, 3.6));
  for (const s of [-1, 1]) {
    const w = new THREE.Mesh(xWallGeo, fdmTrimMat);
    w.position.set(xCenter, xr.bottomY + 4.0 + (xr.heightMm - 4.0) / 2, s * (xr.widthMm / 2 - 1.8));
    w.castShadow = true;
    w.receiveShadow = true;
    yCarriageGroup.add(w);
  }

  // Overhanging rack tail strip on right edge (seen in photo 5!)
  const tailGeo = track(new THREE.BoxGeometry(16, 4.0, 6.2));
  const tail = new THREE.Mesh(tailGeo, fdmMat);
  tail.position.set(xr.rightX + 6, xr.bottomY + 2.0, xr.rackOffsetZ);
  tail.castShadow = true;
  yCarriageGroup.add(tail);

  // Integrated X rack teeth via InstancedMesh
  const xToothCount = Math.floor((xLen + 6) / KINEMATICS.rackToothPitchMm);
  const xToothGeo = track(
    new THREE.BoxGeometry(KINEMATICS.rackToothWidthMm, 4.8, KINEMATICS.rackToothHeightMm * 1.4)
  );
  const xRackInst = new THREE.InstancedMesh(xToothGeo, fdmMat, xToothCount);
  for (let i = 0; i < xToothCount; i++) {
    dummy.position.set(
      xr.leftX + 4 + i * KINEMATICS.rackToothPitchMm,
      xr.bottomY + 6.4,
      xr.rackOffsetZ + 1.0
    );
    dummy.rotation.set(0, 0, 0);
    dummy.scale.set(1, 1, 1);
    dummy.updateMatrix();
    xRackInst.setMatrixAt(i, dummy.matrix);
  }
  xRackInst.instanceMatrix.needsUpdate = true;
  xRackInst.computeBoundingSphere();
  yCarriageGroup.add(xRackInst);

  // X 28BYJ-48 stepper motor riding near the X/Y junction (photos 4 & 5!)
  const xMotor = createStepper28BYJ48({
    serial: '2503153985',
    includePinion: true,
    shaftPointsDown: true,
    partId: 'stepper_x',
  });
  xMotor.group.position.set(xr.motorOffsetX, xr.motorBaseY, xr.motorOffsetZ);
  yCarriageGroup.add(xMotor.group);

  const blRingX = new THREE.Mesh(blRingGeo, backlashMatX);
  blRingX.rotation.x = Math.PI / 2;
  blRingX.position.set(xr.motorOffsetX, xr.motorBaseY + 0.8, xr.motorOffsetZ);
  yCarriageGroup.add(blRingX);

  // =========================================================================
  // 3. MOVING X CARRIAGE (slides left/right along X rail, holds horizontal Z motor)
  // =========================================================================
  const xCarriageMount = new THREE.Group();
  xCarriageMount.name = 'x_carriage_mount';
  yCarriageGroup.add(xCarriageMount);

  const xc = GANTRY_CONFIG.xCarriage;
  const xSled = new THREE.Mesh(
    track(new THREE.BoxGeometry(xc.widthMm, xc.heightMm, xc.depthMm)),
    fdmTrimMat
  );
  xSled.position.set(0, xc.bottomY + xc.heightMm / 2, 0);
  xSled.castShadow = true;
  xSled.receiveShadow = true;
  xSled.userData.partId = 'x_carriage';
  xCarriageMount.add(xSled);

  const yWireAnchor = new THREE.Vector3(yr.motorX + 14, yr.motorBaseY + 12, yr.motorZ);
  const xWireAnchor = new THREE.Vector3(xr.motorOffsetX + 4, xr.motorBaseY + 12, 50);

  const updatePositions: RackRailGantryHandle['updatePositions'] = ({
    pivotWorldX,
    railCenterWorldZ,
    xMm,
    yMm,
    backlashPulseX,
    backlashPulseY,
  }) => {
    yCarriageGroup.position.z = railCenterWorldZ;
    xCarriageMount.position.x = pivotWorldX;

    // Proportional pinion rotation tied to 65.19 half-steps/mm
    const yAngle = (yMm * KINEMATICS.stepsPerMm * (Math.PI * 2)) / KINEMATICS.halfStepsPerRev;
    const xAngle = (xMm * KINEMATICS.stepsPerMm * (Math.PI * 2)) / KINEMATICS.halfStepsPerRev;
    // Also visually scale angle so every mm clearly spins the pinion gear tooth-by-tooth
    const yGearRad = yMm / KINEMATICS.pinionPitchRadiusMm;
    const xGearRad = xMm / KINEMATICS.pinionPitchRadiusMm;
    yMotor.setShaftAngle(-(yGearRad + yAngle * 0.1));
    xMotor.setShaftAngle(xGearRad + xAngle * 0.1);

    // Update wire anchor tracking X motor
    xWireAnchor.set(xr.motorOffsetX + 4, xr.motorBaseY + 14, railCenterWorldZ - 4);

    // Subtle backlash reversal pulse ring glow
    backlashMatX.emissiveIntensity = backlashPulseX * 1.4;
    backlashMatX.opacity = backlashPulseX * 0.85;
    backlashMatY.emissiveIntensity = backlashPulseY * 1.4;
    backlashMatY.opacity = backlashPulseY * 0.85;
  };

  const dispose = () => {
    yMotor.dispose();
    xMotor.dispose();
    for (const d of disposables) d.dispose();
  };

  return {
    group,
    xCarriageMount,
    yMotor,
    xMotor,
    yWireAnchor,
    xWireAnchor,
    updatePositions,
    dispose,
  };
}
