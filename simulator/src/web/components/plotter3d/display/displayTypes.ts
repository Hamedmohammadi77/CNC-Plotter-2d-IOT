import type { CalibrationFaultConfig } from '../../../../machine/mechanics';
import type { DebugTelemPayload } from '../../../../protocol/types';
import type { StoredPltEntry } from '../../../types';

export type St7735PageId = 0 | 1 | 2 | 3 | 4 | 5;

export const ST7735_PAGE_NAMES = [
  'Live HUD',
  'Manual Jog',
  'Offline .plt',
  'Calibration',
  'Wi-Fi / Pairing',
  'Diagnostics',
] as const;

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
  paired: boolean;
  authorized: boolean;
  qrPayload: string;
  qrDataUrl?: string;
  penDown: boolean;
  dryRun: boolean;
  zeroed: boolean;
  page: St7735PageId;
  joyMode: 'JOG' | 'MENU';
  menuCursor: number;
  jogStepMm: number;
  files: StoredPltEntry[];
  debugTelem: DebugTelemPayload;
  calFaults: CalibrationFaultConfig;
  coilMask: number;
  bedMaxXMm: number;
  bedMaxYMm: number;
}

export interface St7735Config {
  nativeWidth: number;
  nativeHeight: number;
  scaleFactor: number;
  pcbWidthMm: number;
  pcbHeightMm: number;
  pcbThicknessMm: number;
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