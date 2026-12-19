/**
 * Centralized physical dimensions, offsets, kinematics, and board placements
 * estimated in real-world millimetres (mm) from the 7 prototype photographs.
 *
 * World coordinate convention (Three.js right-handed Y-up, 1 unit = 1 mm):
 *   Paper top surface sits exactly at Y = 0.
 *   Bed (0, 0)         -> World (0, 0, bedMaxYMm)   [bottom-left of drawable bed]
 *   Bed (+X, 0)        -> World (+X, 0, bedMaxYMm)  [right]
 *   Bed (0, +Y)        -> World (0, 0, 0)           [up / rear]
 *   Bed (+Z pen lift)  -> World (+Y)                [up away from paper]
 *
 * Fine-tune any value here to match physical caliper measurements on your build.
 */

export const KINEMATICS = {
  stepsPerMm: 65.19,        // 6519 / 100 half-steps per mm
  halfStepsPerRev: 4096,    // 28BYJ-48 8-step half-stepping (~64:1 gearbox)
  backlashSteps: 22,        // firmware backlash compensation half-steps
  pinionPitchRadiusMm: 5.5, // visual gear pitch radius matching rack tooth pitch
  rackToothPitchMm: 3.2,
  rackToothHeightMm: 2.3,
  rackToothWidthMm: 1.45,
} as const;

export const BED_CONFIG = {
  defaultMaxXMm: 100,
  defaultMaxYMm: 100,
  // Paper top surface sits cleanly at Y = 0
  paperTopY: 0,
  paperThicknessMm: 0.25,
  // Oversized white ruled loose-leaf notebook sheet (matches photo 4)
  paperMinX: -18,
  paperMaxX: 112,
  paperMinZ: -12,
  paperMaxZ: 114,
  // Cream painted mounting board sitting beneath the paper sheet
  creamMinX: -26,
  creamMaxX: 228,
  creamMinZ: -134,
  creamMaxZ: 122,
  creamThicknessMm: 1.2,
  // Raw warm-tan MDF structural baseplate underneath everything
  mdfMinX: -46,
  mdfMaxX: 248,
  mdfMinZ: -144,
  mdfMaxZ: 132,
  mdfThicknessMm: 8.0,
  // Loose-leaf punched binder holes along the right paper edge
  punchHoleX: 106.5,
  punchHoleRadiusMm: 2.3,
  punchHoleSpacingMm: 8.2,
} as const;

export const GANTRY_CONFIG = {
  // Fixed Y-rail along the right edge of the paper bed
  yRail: {
    centerX: 135,
    widthMm: 26,
    heightMm: 12,
    minZ: -26,
    maxZ: 120,
    wallHeightMm: 4.5,
    rackOffsetX: -10.5, // rack strip runs on inner-left side of Y rail
    mountEarRadiusMm: 7.5,
    // Stationary Y 28BYJ-48 stepper mounted near bottom-right of Y rail
    motorX: 139,
    motorZ: 96,
    motorBaseY: 12,
  },
  // Y-carriage block sliding along Y rail
  yCarriage: {
    widthMm: 30,
    depthMm: 32,
    heightMm: 14,
    bottomY: 2.5,
  },
  // Cantilevered X-rail extending left (-X) across the ruled paper bed
  xRail: {
    leftX: -22,
    rightX: 158,
    widthMm: 22,
    bottomY: 14.5,
    heightMm: 11,
    wallHeightMm: 3.8,
    rackOffsetZ: 8.2, // front-edge rack teeth
    overhangTailX: 168,
    // X 28BYJ-48 stepper rides near the X/Y junction
    motorOffsetX: 128,
    motorOffsetZ: -1,
    motorBaseY: 25.5,
  },
  // X-carriage sliding along the cantilevered X-rail
  xCarriage: {
    widthMm: 32,
    depthMm: 26,
    heightMm: 13,
    bottomY: 15.0,
  },
} as const;

/**
 * Rotary Pivot-Arm Z-Axis (CRITICAL: matches real prototype, NOT a vertical leadscrew).
 *
 * The Z 28BYJ-48 motor is mounted horizontally on the X carriage with its shaft
 * pointing along +Z (toward the viewer). Rotating the arm in the X-Y plane arcs the
 * angled SGP-102 0.7 mm gel pen tip down to touch paper at exact (xMm, 0, worldZ).
 */
export const PEN_ARM_CONFIG = {
  // Horizontal Z motor center relative to the X-rail centerline
  motorHeightAbovePaperY: 27.5,
  motorOffsetZ: 6.5,          // sits cleanly on the front flank of the X carriage
  shaftPivotOffsetY: 23.0,    // shaft axis height above paper (28BYJ-48 shaft is offset 8mm from body center)
  // Shorter lever arm: clamp grips lower near the rubber grip so the blue pen barrel sits higher & steeper
  armTipLengthMm: 31.0,
  // Target pen angle below horizontal (-X side) when nib kisses paper at zMm = 0
  // sin(47.9 deg) = 23.0 / 31.0 => tip lands exactly at Y = 0!
  downAngleRad: Math.asin(23.0 / 31.0),
  // Visual arc lift mapping for pen-up clearance (mm lift per mm of command Z)
  visualLiftPerZMm: 2.9,
  maxVisualLiftY: 24.0,
  maxPressureCompressionMm: 0.45,
  // SGP-102 0.7mm gel pen physical dimensions (proportionally sleek next to 100mm bed)
  penTotalLengthMm: 108,
  penBarrelRadiusMm: 3.1,
  penGripRadiusMm: 3.6,
  penGripLengthMm: 20,
  penTipConeLengthMm: 9.5,
  penTipPositionAlongAxisFromClampMm: 31.0, // matches armTipLengthMm
} as const;

/**
 * Exact forward/inverse kinematics for the rotary pen arm so the nib always
 * hits world (xMm, 0, worldZ) at zMm <= 0 without floating or clipping.
 */
export function computePenArmKinematics(xMm: number, yMm: number, zMm: number, bedMaxYMm: number) {
  const L = PEN_ARM_CONFIG.armTipLengthMm;
  const pivotY = PEN_ARM_CONFIG.shaftPivotOffsetY;

  // Horizontal projection of the pen tip relative to the pivot shaft when zMm = 0
  const downTipDx = -Math.sqrt(Math.max(1, L * L - pivotY * pivotY));

  // Target nib height above the paper sheet
  const isContact = zMm <= 0;
  const pressure = zMm < 0 ? Math.min(1, Math.abs(zMm) / 1.0) : 0;
  const targetTipY = isContact
    ? pressure === 0 ? 0 : -pressure * PEN_ARM_CONFIG.maxPressureCompressionMm
    : Math.min(PEN_ARM_CONFIG.maxVisualLiftY, zMm * PEN_ARM_CONFIG.visualLiftPerZMm);

  // Solve pivot angle theta so: pivotY - L * sin(theta) = targetTipY
  // Clamp sin value strictly inside (-0.98, 0.98) for safe asin
  const sinTheta = Math.max(-0.98, Math.min(0.98, (pivotY - targetTipY) / L));
  const tiltBelowHorizontalRad = Math.asin(sinTheta);

  // Pivot X is placed so that at zMm = 0, nib world X equals exact xMm
  const pivotWorldX = xMm - downTipDx;
  const worldZ = bedMaxYMm - yMm;
  // Arm clamp sits on front shaft end; align Z carriage centerline slightly behind nib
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
  deckTopY: -0.2, // top surface of cream mounting board
  // White full-size 830-tie-point breadboard behind the gantry
  breadboard: {
    centerX: 74,
    centerZ: -86,
    widthMm: 165,
    depthMm: 55,
    heightMm: 9.2,
  },
  // 3x green ULN2003 driver PCBs lined up between gantry and breadboard (matches photos 4 & 7)
  ulnBoards: {
    z: { x: 24, z: -40, rotY: 0, label: 'Z' as const, coilBit: 4 },
    y: { x: 74, z: -40, rotY: 0, label: 'Y' as const, coilBit: 2 },
    x: { x: 124, z: -40, rotY: 0, label: 'X' as const, coilBit: 1 },
    widthMm: 35,
    depthMm: 32,
    heightMm: 1.6,
  },
  // ESP32-S3-N16R8 dev board mounted on rear edge of breadboard
  esp32: {
    centerX: 74,
    centerZ: -108,
    baseY: 9.0, // resting atop breadboard via pin headers
    widthMm: 62,
    depthMm: 28,
    pcbThicknessMm: 1.6,
  },
  // HW-504 / KY-023 2-axis analog thumb joystick placed left of breadboard deck
  joystick: {
    centerX: -12,
    centerZ: -74,
    baseY: -0.2,
    pcbWidthMm: 34,
    pcbDepthMm: 26,
    rotY: 0,
  },
  // 4x4 tactile matrix keypad mounted clearly right of breadboard & ULN2003 deck
  keypad: {
    centerX: 196,
    centerZ: -52,
    baseY: -0.2,
    widthMm: 68,
    depthMm: 74,
    tiltX: 0.24, // angled slightly toward viewer
    rotY: -0.2,
  },
  // 1.8" ST7735 128x160 SPI TFT Display Module on angled stand, front-right clear of keypad
  tft: {
    centerX: 200,
    centerZ: 54,
    baseY: -0.2,
    pcbWidthMm: 46,
    pcbHeightMm: 56,
    pcbThicknessMm: 1.6,
    tiltBackRad: 0.36, // tilted back for comfortable 3/4 view readability
    rotY: -0.34,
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
    target: [194, 14, 0] as [number, number, number],
  },
} as const;

export type CameraPresetKey = keyof typeof CAMERA_PRESETS;
