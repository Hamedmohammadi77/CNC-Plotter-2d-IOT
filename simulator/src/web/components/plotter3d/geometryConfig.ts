export const KINEMATICS = {
  stepsPerMm: 65.19,
  halfStepsPerRev: 4096,
  backlashSteps: 22,
  pinionPitchRadiusMm: 5.5,
  rackToothPitchMm: 3.2,
  rackToothHeightMm: 2.3,
  rackToothWidthMm: 1.45,
} as const;

export const BED_CONFIG = {
  defaultMaxXMm: 100,
  defaultMaxYMm: 100,
  paperTopY: 0,
  paperThicknessMm: 0.25,
  paperMinX: -18,
  paperMaxX: 112,
  paperMinZ: -12,
  paperMaxZ: 114,
  creamMinX: -28,
  creamMaxX: 232,
  creamMinZ: -136,
  creamMaxZ: 126,
  creamThicknessMm: 1.2,
  mdfMinX: -48,
  mdfMaxX: 250,
  mdfMinZ: -146,
  mdfMaxZ: 136,
  mdfThicknessMm: 8.0,
  punchHoleX: 106.5,
  punchHoleRadiusMm: 2.3,
  punchHoleSpacingMm: 8.2,
} as const;

export const CAL_QR_MARKERS = [
  { corner: 'TL' as const, worldX: -10, worldZ: -10, payload: 'CAL|TL|120x120' },
  { corner: 'TR' as const, worldX: 110, worldZ: -10, payload: 'CAL|TR|120x120' },
  { corner: 'BL' as const, worldX: -10, worldZ: 110, payload: 'CAL|BL|120x120' },
  { corner: 'BR' as const, worldX: 110, worldZ: 110, payload: 'CAL|BR|120x120' },
] as const;

export const GANTRY_CONFIG = {
  yRail: {
    centerX: 135,
    widthMm: 26,
    heightMm: 12,
    minZ: -26,
    maxZ: 120,
    wallHeightMm: 4.5,
    rackOffsetX: -10.5,
    mountEarRadiusMm: 7.5,
    motorX: 139,
    motorZ: 96,
    motorBaseY: 12,
  },
  yCarriage: {
    widthMm: 30,
    depthMm: 32,
    heightMm: 14,
    bottomY: 2.5,
  },
  xRail: {
    leftX: -22,
    rightX: 158,
    widthMm: 22,
    bottomY: 14.5,
    heightMm: 11,
    wallHeightMm: 3.8,
    rackOffsetZ: 8.2,
    overhangTailX: 168,
    motorOffsetX: 128,
    motorOffsetZ: -1,
    motorBaseY: 25.5,
  },
  xCarriage: {
    widthMm: 32,
    depthMm: 26,
    heightMm: 13,
    bottomY: 15.0,
  },
} as const;

export const PEN_ARM_CONFIG = {
  motorHeightAbovePaperY: 27.5,
  motorOffsetZ: 6.5,
  shaftPivotOffsetY: 23.0,
  armTipLengthMm: 31.0,
  downAngleRad: Math.asin(23.0 / 31.0),
  visualLiftPerZMm: 2.9,
  maxVisualLiftY: 24.0,
  maxPressureCompressionMm: 0.45,
  penTotalLengthMm: 108,
  penBarrelRadiusMm: 3.1,
  penGripRadiusMm: 3.6,
  penGripLengthMm: 20,
  penTipConeLengthMm: 9.5,
  penTipPositionAlongAxisFromClampMm: 31.0,
} as const;

export function computePenArmKinematics(xMm: number, yMm: number, zMm: number, bedMaxYMm: number) {
  const L = PEN_ARM_CONFIG.armTipLengthMm;
  const pivotY = PEN_ARM_CONFIG.shaftPivotOffsetY;
  const downTipDx = -Math.sqrt(Math.max(1, L * L - pivotY * pivotY));
  const isContact = zMm <= 0;
  const pressure = zMm < 0 ? Math.min(1, Math.abs(zMm) / 1.0) : 0;
  const targetTipY = isContact
    ? pressure === 0 ? 0 : -pressure * PEN_ARM_CONFIG.maxPressureCompressionMm
    : Math.min(PEN_ARM_CONFIG.maxVisualLiftY, zMm * PEN_ARM_CONFIG.visualLiftPerZMm);
  const sinTheta = Math.max(-0.98, Math.min(0.98, (pivotY - targetTipY) / L));
  const tiltBelowHorizontalRad = Math.asin(sinTheta);
  const pivotWorldX = xMm - downTipDx;
  const worldZ = bedMaxYMm - yMm;
  const penTipWorldZ = worldZ;
  const railCenterWorldZ = penTipWorldZ - (PEN_ARM_CONFIG.motorOffsetZ + 12.5);
  return {
    pivotWorldX,
    pivotWorldY: pivotY,
    penTipWorldZ,
    railCenterWorldZ,
    tiltBelowHorizontalRad,
    targetTipY,
    pressure,
    downTipDx,
  };
}

export const MOTOR_28BYJ48_CONFIG = {
  bodyRadiusMm: 14.0,
  bodyHeightMm: 19.0,
  earWidthMm: 42.0,
  earRadiusMm: 3.5,
  earThicknessMm: 1.5,
  earHoleRadiusMm: 1.75,
  blueBoxWidthMm: 14.6,
  blueBoxDepthMm: 17.5,
  blueBoxHeightMm: 16.0,
  shaftOffsetMm: 8.0,
  shaftRadiusMm: 2.5,
  shaftLengthMm: 9.0,
} as const;

export const ELECTRONICS_CONFIG = {
  deckTopY: -0.2,
  breadboard: {
    centerX: 74,
    centerZ: -86,
    widthMm: 165,
    depthMm: 55,
    heightMm: 9.2,
  },
  ulnBoards: {
    z: { x: 24, z: -40, rotY: 0, label: 'Z' as const, coilBit: 4 },
    y: { x: 74, z: -40, rotY: 0, label: 'Y' as const, coilBit: 2 },
    x: { x: 124, z: -40, rotY: 0, label: 'X' as const, coilBit: 1 },
    widthMm: 35,
    depthMm: 32,
    heightMm: 1.6,
  },
  esp32: {
    centerX: 74,
    centerZ: -108,
    baseY: 9.0,
    widthMm: 62,
    depthMm: 28,
    pcbThicknessMm: 1.6,
  },
  joystick: {
    centerX: -12,
    centerZ: -74,
    baseY: -0.2,
    pcbWidthMm: 34,
    pcbDepthMm: 26,
    rotY: 0,
  },
  keypad: {
    centerX: 196,
    centerZ: -52,
    baseY: -0.2,
    widthMm: 68,
    depthMm: 74,
    tiltX: 0.24,
    rotY: -0.2,
  },
  tft: {
    centerX: 200,
    centerZ: 54,
    baseY: -0.2,
    pcbWidthMm: 46,
    pcbHeightMm: 56,
    pcbThicknessMm: 1.6,
    tiltBackRad: 0.36,
    rotY: -0.34,
  },
  tactilePod: {
    centerX: 196,
    centerZ: 102,
    baseY: -0.2,
  },
  modeButton: {
    centerX: -12,
    centerZ: -44,
    baseY: -0.2,
  },
} as const;

export const CAMERA_PRESETS = {
  threeQuarter: {
    label: '3/4',
    position: [106, 206, 336] as [number, number, number],
    target: [96, 8, -10] as [number, number, number],
  },
  topDown: {
    label: 'Top-Down',
    position: [92, 340, 12] as [number, number, number],
    target: [92, 0, -4] as [number, number, number],
  },
  calQr: {
    label: 'CAL QRs',
    position: [50, 275, 50] as [number, number, number],
    target: [50, 0, 50] as [number, number, number],
  },
  penTip: {
    label: 'Pen Tip',
    position: [64, 42, 126] as [number, number, number],
    target: [46, 9, 46] as [number, number, number],
  },
  electronics: {
    label: 'Electronics',
    position: [92, 134, 18] as [number, number, number],
    target: [78, 10, -76] as [number, number, number],
  },
  tft: {
    label: 'TFT / Keys',
    position: [262, 102, 152] as [number, number, number],
    target: [194, 14, 10] as [number, number, number],
  },
} as const;

export type CameraPresetKey = keyof typeof CAMERA_PRESETS;