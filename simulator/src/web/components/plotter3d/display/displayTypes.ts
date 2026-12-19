/**
 * Isolated ST7735 128x160 SPI TFT Display Module Types.
 * Can be edited or swapped independently of the gantry, electronics, or simulator.
 */

export interface St7735DisplayState {
  ip: string;
  port: number;
  xMm: number;
  yMm: number;
  zMm: number;
  freeSlots: number;
  stateName: string;
  stateCode: number;
  errorName: string;
  lastAckSeq: number;
  offlineActive: boolean;
  offlineQueued: number;
  offlineTotal: number;
  bootIdHex: string;
  authRequired: boolean;
  authorized: boolean;
  qrPayload: string;
  qrDataUrl?: string;
  penDown: boolean;
  dryRun: boolean;
  zeroed: boolean;
}

export interface St7735Config {
  /** Native logical ST7735 panel resolution */
  nativeWidth: number;
  nativeHeight: number;
  /** Supersampling factor for razor-sharp 3D texture filtering */
  scaleFactor: number;
  /** PCB physical size in mm */
  pcbWidthMm: number;
  pcbHeightMm: number;
  pcbThicknessMm: number;
  /** Active glass panel size in mm */
  screenWidthMm: number;
  screenHeightMm: number;
}

export const DEFAULT_ST7735_CONFIG: St7735Config = {
  nativeWidth: 128,
  nativeHeight: 160,
  scaleFactor: 2,
  pcbWidthMm: 46,
  pcbHeightMm: 56,
  pcbThicknessMm: 1.6,
  screenWidthMm: 35,
  screenHeightMm: 43,
};
