import { toHexUpper } from '../protocol/crc8.ts';
import {
  AuthStatus,
  ButtonMask,
  ConfigFlags,
  ErrorCode,
  FeatureFlags,
  MsgType,
  PROTO,
  PairStatus,
  ReportFlags,
  SystemAction,
  SystemState,
  WifiFlags,
  WifiMode
} from '../protocol/constants.ts';
import { decodeBatch } from '../protocol/frameCodec.ts';
import {
  decodeDownstreamFrame,
  defaultConfig,
  encodeUpstream,
  summarizeDownstream,
  summarizeUpstream
} from '../protocol/messageCodec.ts';
import { formatPairingQr } from '../protocol/qr.ts';
import type { ConfigPayload, DebugTelemPayload, DownstreamMessage, UpstreamMessage } from '../protocol/types.ts';
import { VirtualAuthSession } from './authSession.ts';
import { defaultCalibrationFaults, sanitizeConfig, VirtualMechanics, type CalibrationFaultConfig } from './mechanics.ts';
import { VirtualMotionEngine } from './motionEngine.ts';
import { VirtualStorage } from './storage.ts';
import type { FirmwareProfile, HttpResponse, MachineEvent, SimulatorSettings, WireTapFn } from './types.ts';

export function defaultSettings(ipAddress = '127.0.0.1'): SimulatorSettings {
  return {
    profile: 'FULL',
    deviceName: 'cnc-plotter',
    fwVersion: 0x00020000,
    ipAddress,
    port: PROTO.DEFAULT_PORT,
    secretHex: '00000000000000000000000000000000',
    fsCapacityBytes: 1_048_576,
    freeHeapBytes: 245_760,
    initialBootId: 0x10203040,
    enableBiArc: false,
    strictUploadValidation: true
  };
}

export class VirtualEsp32Machine {
  settings: SimulatorSettings;
  persistedConfig: ConfigPayload;
  mechanics: VirtualMechanics;
  motion: VirtualMotionEngine;
  storage: VirtualStorage;
  auth: VirtualAuthSession;
  bootId: number;
  uptimeMs = 0;
  wifiMode: number = WifiMode.AUTO_FALLBACK;
  wifiSsid = '';
  wifiPassword = '';
  isClientConnected = false;
  configSent = false;
  forceClientBusy = false;
  corruptNextUpstreamCrc = false;
  debugTelemEnabled = false;
  rssiDbm = -54;
  private commClockMs = 0;
  private clientConnectedAtMs = 0;
  private lastActivityMs = 0;
  private lastTelemetryMs = 0;
  private lastDebugTelemMs = 0;
  private pendingWifiReconnectAt: number | null = null;
  private buttonReleaseAtMs: Record<number, number> = {};
  private wireTap?: WireTapFn;

  constructor(
    settings: SimulatorSettings = defaultSettings(),
    wireTap?: WireTapFn,
    challengeGen?: () => bigint,
    secretGen?: () => Uint8Array
  ) {
    this.settings = { ...settings };
    this.persistedConfig = sanitizeConfig(defaultConfig());
    this.mechanics = new VirtualMechanics(this.persistedConfig);
    this.motion = new VirtualMotionEngine(this.mechanics);
    this.storage = new VirtualStorage(settings.fsCapacityBytes);
    this.auth = new VirtualAuthSession(challengeGen, secretGen);
    this.bootId = settings.initialBootId || 1;
    this.wireTap = wireTap;
    this.motion.recordChiptune(0, 0);
  }

  get authRequired(): boolean { return this.settings.profile === 'FULL'; }
  get isPaired(): boolean { return this.auth.paired; }
  get secretBytes(): Uint8Array { return this.auth.ownerSecret; }
  get activeSecretHex(): string { return toHexUpper(this.auth.ownerSecret); }
  get pairingQr(): string { return formatPairingQr(this.settings.ipAddress, this.settings.port, this.secretBytes); }

  featureFlags(): number {
    let f =
      FeatureFlags.FW_BACKLASH |
      FeatureFlags.WIFI_PROV |
      FeatureFlags.CHIPTUNE |
      FeatureFlags.LITTLEFS |
      FeatureFlags.TOFU_PAIRING |
      FeatureFlags.DEBUG_TELEM |
      FeatureFlags.CAL_PROBE |
      FeatureFlags.STATUS_LED;
    if (this.authRequired) f |= FeatureFlags.AUTH_REQUIRED | FeatureFlags.TFT_HUD | FeatureFlags.KEYPAD;
    if (this.settings.enableBiArc) f |= FeatureFlags.BI_ARC;
    return f;
  }

  setProfile(profile: FirmwareProfile): void {
    this.settings.profile = profile;
    if (!this.isClientConnected) this.auth.onDisconnect(this.authRequired);
  }

  setCalFaults(patch: Partial<CalibrationFaultConfig>): void {
    this.mechanics.calFaults = { ...this.mechanics.calFaults, ...patch };
  }

  resetCalFaults(): void {
    this.mechanics.calFaults = defaultCalibrationFaults();
  }

  resetPairing(): MachineEvent[] {
    if (this.motion.state === SystemState.CALIBRATING) {
      this.motion.abortCalNow();
    }
    this.auth.resetPairing(this.authRequired);
    this.debugTelemEnabled = false;
    this.settings.secretHex = '00000000000000000000000000000000';
    if (!this.isClientConnected || !this.authRequired) return [];
    const ch = this.auth.onConnect(this.authRequired, this.commClockMs);
    return [this.emitUp({ kind: 'auth_challenge', payload: ch })];
  }

  pressPhysicalButton(btn: 'ESTOP' | 'PAUSE_RESUME' | 'HOME' | 'PEN_TOGGLE'): void {
    const bit =
      btn === 'ESTOP'
        ? ButtonMask.ESTOP
        : btn === 'PAUSE_RESUME'
          ? ButtonMask.PAUSE_RESUME
          : btn === 'HOME'
            ? ButtonMask.HOME
            : ButtonMask.PEN_TOGGLE;
    this.motion.buttonMask |= bit;
    this.buttonReleaseAtMs[bit] = this.uptimeMs + 250;
    if (btn === 'ESTOP') {
      this.motion.handleSystem(SystemAction.EMERGENCY_STOP, 0, this.uptimeMs);
    } else if (btn === 'PAUSE_RESUME') {
      if (this.motion.state === SystemState.STREAMING) this.motion.handleSystem(SystemAction.PAUSE, 0, this.uptimeMs);
      else if (this.motion.state === SystemState.HOLD_PAUSED) this.motion.handleSystem(SystemAction.RESUME, 0, this.uptimeMs);
    } else if (btn === 'HOME') {
      this.motion.handleSystem(SystemAction.HOME, 0, this.uptimeMs);
    } else if (btn === 'PEN_TOGGLE') {
      this.penToggle();
    }
  }

  latestDebugTelemetry(): DebugTelemPayload {
    return this.motion.debugTelemetry(this.settings.freeHeapBytes, this.isPaired, this.rssiDbm);
  }

  onClientConnect(): MachineEvent[] {
    const out: MachineEvent[] = [];
    const existingUnauth = this.authRequired && !this.auth.isAuthorized;
    const existingUnauthStale =
      existingUnauth &&
      this.commClockMs - this.clientConnectedAtMs > VirtualAuthSession.HANDSHAKE_TIMEOUT_MS;
    const existingAuthStale =
      !existingUnauth &&
      this.commClockMs - this.lastActivityMs > PROTO.COMM_TIMEOUT_MS;
    const activeBlocking = this.isClientConnected && !existingUnauthStale && !existingAuthStale;
    if (this.forceClientBusy || activeBlocking) {
      out.push(this.emitUp(this.ack(0, 0, ErrorCode.CLIENT_BUSY)));
      out.push({ kind: 'close', code: PROTO.WS_CLOSE_BUSY, reason: 'busy' });
      return out;
    }
    if (this.isClientConnected) {
      out.push({ kind: 'close', code: 1001, reason: 'evicted_stale' });
    }
    this.isClientConnected = true;
    this.configSent = false;
    this.debugTelemEnabled = false;
    this.clientConnectedAtMs = this.commClockMs;
    this.lastActivityMs = this.commClockMs;
    this.lastTelemetryMs = this.uptimeMs;
    const ch = this.auth.onConnect(this.authRequired, this.commClockMs);
    if (this.authRequired) {
      out.push(this.emitUp({ kind: 'auth_challenge', payload: ch }));
    } else {
      this.configSent = true;
      out.push(this.emitUp(this.configReport()));
      out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(true) }));
    }
    return out;
  }

  onClientDisconnect(): void {
    if (!this.isClientConnected) return;
    this.isClientConnected = false;
    this.configSent = false;
    this.debugTelemEnabled = false;
    this.pendingWifiReconnectAt = null;
    this.clientConnectedAtMs = 0;
    this.auth.onDisconnect(this.authRequired);
    this.motion.triggerCommTimeoutPause(this.uptimeMs);
  }

  receiveClientBytes(raw: Uint8Array): MachineEvent[] {
    if (!this.isClientConnected) return [];
    const out: MachineEvent[] = [];
    if (raw.length > PROTO.MAX_WS_RX) {
      this.wireTap?.('RX', null, 'FRAME_TOO_LARGE', raw, false);
      out.push(this.emitUp(this.ack(0, 0, ErrorCode.INVALID_FRAME)));
      return out;
    }
    const batch = decodeBatch(raw, PROTO.MAGIC_DOWN);
    if (!batch.ok) {
      this.wireTap?.('RX', null, batch.error === ErrorCode.INVALID_CHECKSUM ? 'INVALID_CHECKSUM' : 'INVALID_FRAME', raw, batch.error !== ErrorCode.INVALID_CHECKSUM);
      out.push(this.emitUp(this.ack(0, 0, batch.error)));
      return out;
    }
    for (const f of batch.frames) {
      if (!this.isClientConnected) break;
      if (!this.authRequired || this.auth.isAuthorized) {
        this.lastActivityMs = this.commClockMs;
        this.auth.refreshLease(this.authRequired, this.commClockMs);
      }
      if (this.authRequired && !this.auth.isAuthorized && !this.auth.isPreAuthAllowed(f.msgType, f.payload)) {
        const err = this.isPaired ? ErrorCode.AUTH_REQUIRED : ErrorCode.UNPAIRED;
        this.wireTap?.('RX', f.msgType, `BLOCKED_AUTH 0x${f.msgType.toString(16)}`, f.payload, true);
        out.push(this.emitUp(this.ack(0, f.msgType, err)));
        continue;
      }
      const dec = decodeDownstreamFrame(f);
      if (!dec.ok) {
        this.wireTap?.('RX', f.msgType, dec.unsupported ? `UNKNOWN 0x${f.msgType.toString(16)}` : 'DECODE_ERR', f.payload, true);
        out.push(this.emitUp(this.ack(0, f.msgType, dec.error)));
        continue;
      }
      this.wireTap?.('RX', f.msgType, summarizeDownstream(dec.msg), f.payload, true);
      this.handleMsg(dec.msg, out);
    }
    return out;
  }

  private handleMsg(msg: DownstreamMessage, out: MachineEvent[]): void {
    switch (msg.kind) {
      case 'motion': {
        const err = this.motion.enqueueMotion(msg.payload);
        if (err !== ErrorCode.NONE) out.push(this.emitUp(this.ack(msg.payload.seqId, MsgType.MOTION, err)));
        return;
      }
      case 'arc': {
        const err = this.settings.enableBiArc ? ErrorCode.NONE : ErrorCode.UNSUPPORTED_MSG;
        out.push(this.emitUp(this.ack(msg.payload.seqId, MsgType.ARC, err)));
        return;
      }
      case 'jog': {
        const err = this.motion.enqueueJog(msg.payload);
        out.push(this.emitUp(this.ack(0, MsgType.JOG, err)));
        return;
      }
      case 'system': {
        if (msg.payload.action === SystemAction.REQUEST_TELEMETRY) {
          this.lastTelemetryMs = this.uptimeMs;
          out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(this.auth.isAuthorized) }));
          return;
        }
        if (msg.payload.action === SystemAction.RESET_PAIRING) {
          if (this.motion.state === SystemState.STREAMING || this.motion.state === SystemState.HOMING) {
            out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, ErrorCode.INVALID_STATE)));
            return;
          }
          out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, ErrorCode.NONE)));
          out.push(...this.resetPairing());
          return;
        }
        if (msg.payload.action === SystemAction.SET_DEBUG_TELEM) {
          if (msg.payload.param === 0) {
            this.debugTelemEnabled = false;
            out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, ErrorCode.NONE)));
          } else if (msg.payload.param === 1) {
            this.debugTelemEnabled = true;
            this.lastDebugTelemMs = 0;
            out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, ErrorCode.NONE)));
          } else if (msg.payload.param === 2) {
            out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, ErrorCode.NONE)));
            out.push(this.emitUp({ kind: 'debug_telem', payload: this.latestDebugTelemetry() }));
          } else {
            out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, ErrorCode.INVALID_FRAME)));
          }
          return;
        }
        const prev = this.motion.state;
        const err = this.motion.handleSystem(msg.payload.action, msg.payload.param, this.uptimeMs);
        out.push(this.emitUp(this.ack(0, MsgType.SYSTEM, err)));
        if (msg.payload.action === SystemAction.EMERGENCY_STOP || this.motion.state !== prev) {
          this.lastTelemetryMs = this.uptimeMs;
          out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(this.auth.isAuthorized) }));
        }
        return;
      }
      case 'config_get':
        this.configSent = true;
        out.push(this.emitUp(this.configReport()));
        return;
      case 'config_set':
        if (this.motion.state !== SystemState.IDLE && this.motion.state !== SystemState.HOLD_PAUSED) {
          out.push(this.emitUp(this.ack(0, MsgType.CONFIG_SET, ErrorCode.INVALID_STATE)));
          return;
        }
        {
          const clean = sanitizeConfig(msg.payload);
          if (msg.payload.flags & ConfigFlags.APPLY_NOW) this.mechanics.applyConfig(clean);
          if (msg.payload.flags & ConfigFlags.PERSIST_NVS) this.persistedConfig = clean;
          out.push(this.emitUp(this.ack(0, MsgType.CONFIG_SET, ErrorCode.NONE)));
          out.push(this.emitUp(this.configReport()));
        }
        return;
      case 'ping':
        out.push(this.emitUp({ kind: 'pong', payload: { pingId: msg.payload.pingId, clientTimeMs: msg.payload.clientTimeMs, serverUptimeMs: BigInt(this.uptimeMs) } }));
        return;
      case 'pair_request':
        {
          const res = this.auth.performTofuPairing(msg.payload, this.authRequired, this.commClockMs);
          out.push(this.emitUp({ kind: 'pair_result', payload: res }));
          if (res.status === PairStatus.OK) {
            this.settings.secretHex = toHexUpper(res.ownerSecret);
            this.configSent = true;
            this.lastActivityMs = this.commClockMs;
            this.lastTelemetryMs = this.uptimeMs;
            out.push(this.emitUp(this.configReport()));
            out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(true) }));
          }
        }
        return;
      case 'auth_handshake':
        {
          const ev = this.auth.evaluate(msg.payload, this.authRequired, this.commClockMs);
          out.push(this.emitUp({ kind: 'auth_result', payload: ev.result }));
          if (ev.result.status === AuthStatus.OK) {
            this.configSent = true;
            this.lastActivityMs = this.commClockMs;
            this.lastTelemetryMs = this.uptimeMs;
            out.push(this.emitUp(this.configReport()));
            out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(true) }));
          } else if (ev.close) {
            this.isClientConnected = false;
            this.clientConnectedAtMs = 0;
            out.push({ kind: 'close', code: 1000, reason: 'auth_expired' });
          }
        }
        return;
      case 'wifi_config':
        if (this.motion.state !== SystemState.IDLE) {
          out.push(this.emitUp(this.ack(0, MsgType.WIFI_CONFIG, ErrorCode.INVALID_STATE)));
          return;
        }
        if (msg.payload.wifiMode === WifiMode.STA_ONLY && msg.payload.ssid.length === 0) {
          out.push(this.emitUp(this.ack(0, MsgType.WIFI_CONFIG, ErrorCode.INVALID_FRAME)));
          return;
        }
        this.wifiMode = msg.payload.wifiMode;
        this.wifiSsid = msg.payload.ssid;
        this.wifiPassword = msg.payload.password;
        out.push(this.emitUp(this.ack(0, MsgType.WIFI_CONFIG, ErrorCode.NONE)));
        if (msg.payload.flags & WifiFlags.RECONNECT_NOW) {
          this.pendingWifiReconnectAt = this.commClockMs + 400;
        }
    }
  }

  advanceMs(deltaMs: number, commElapsedMs = deltaMs): MachineEvent[] {
    const out: MachineEvent[] = [];
    const prev = this.motion.state;
    this.uptimeMs += deltaMs;
    this.commClockMs += commElapsedMs;
    this.motion.tick(deltaMs, this.uptimeMs);

    for (const key of Object.keys(this.buttonReleaseAtMs)) {
      const bit = Number(key);
      if (this.uptimeMs >= this.buttonReleaseAtMs[bit]) {
        this.motion.buttonMask &= ~bit;
        delete this.buttonReleaseAtMs[bit];
      }
    }

    if (this.pendingWifiReconnectAt !== null && this.commClockMs >= this.pendingWifiReconnectAt) {
      this.pendingWifiReconnectAt = null;
      if (this.isClientConnected) {
        this.isClientConnected = false;
        this.clientConnectedAtMs = 0;
        this.auth.onDisconnect(this.authRequired);
        return [{ kind: 'close', code: 1001, reason: 'wifi_reconnect' }];
      }
    }
    if (this.authRequired && !this.auth.isAuthorized && this.motion.state === SystemState.CALIBRATING) {
      this.motion.activeError = ErrorCode.AUTH_REQUIRED;
      this.motion.abortCalNow();
    }
    if (this.auth.isTimedOut(this.authRequired, this.isClientConnected, this.commClockMs)) {
      this.isClientConnected = false;
      this.clientConnectedAtMs = 0;
      this.auth.onDisconnect(this.authRequired);
      return [{ kind: 'close', code: 1000, reason: 'auth_timeout' }];
    }
    if (this.isClientConnected && (!this.authRequired || this.auth.isAuthorized)) {
      if (this.commClockMs - this.lastActivityMs > PROTO.COMM_TIMEOUT_MS) {
        this.motion.triggerCommTimeoutPause(this.uptimeMs);
      }
      if (this.motion.state !== prev || this.uptimeMs - this.lastTelemetryMs >= 50) {
        this.lastTelemetryMs = this.uptimeMs;
        out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(this.auth.isAuthorized) }));
      }
      if (this.debugTelemEnabled && this.uptimeMs - this.lastDebugTelemMs >= PROTO.DEBUG_TELEM_INTERVAL_MS) {
        this.lastDebugTelemMs = this.uptimeMs;
        out.push(this.emitUp({ kind: 'debug_telem', payload: this.latestDebugTelemetry() }));
      }
    }
    return out;
  }

  injectBrownout(): MachineEvent[] {
    const was = this.isClientConnected;
    this.isClientConnected = false;
    this.configSent = false;
    this.debugTelemEnabled = false;
    this.pendingWifiReconnectAt = null;
    this.clientConnectedAtMs = 0;
    this.buttonReleaseAtMs = {};
    this.motion.buttonMask = 0;
    this.auth.onDisconnect(this.authRequired);
    this.bootId = ((this.bootId + 1) >>> 0) || 1;
    this.mechanics.resetAfterReboot(this.persistedConfig);
    this.motion.resetAfterReboot(this.uptimeMs);
    return was ? [{ kind: 'close', code: 1001, reason: 'brownout' }] : [];
  }

  injectDisconnect(): MachineEvent[] {
    if (!this.isClientConnected) return [];
    this.onClientDisconnect();
    return [{ kind: 'close', code: 1001, reason: 'injected_disconnect' }];
  }

  jogXY(dxMm: number, dyMm: number): void {
    this.motion.manualJogXY(dxMm, dyMm, this.uptimeMs);
  }

  penToggle(): void {
    if (this.motion.state !== SystemState.IDLE) return;
    const action = this.mechanics.isPenDown ? SystemAction.PEN_UP : SystemAction.PEN_DOWN;
    this.motion.handleSystem(action, 0, this.uptimeMs);
  }

  pressKeypad(key: string): void {
    const st = this.motion.state;
    if (key === '#') {
      this.motion.handleSystem(SystemAction.EMERGENCY_STOP, 0, this.uptimeMs);
      return;
    }
    if (key === '0') {
      // Matches esp32/firmware/src/display_keypad.cpp (auth-gated E-STOP reset per HANDOFF.md)
      if (st === SystemState.ESTOP_LATCH && this.authRequired && !this.auth.isAuthorized) {
        return;
      }
      this.motion.handleSystem(SystemAction.CLEAR_ERROR, 0, this.uptimeMs);
      return;
    }
    if (st !== SystemState.IDLE) return;
    if (key === 'A') this.motion.enqueueJog({ axis: 1, stepDelta: 65, stepDelayUs: 0, flags: 0 });
    else if (key === 'B') this.motion.enqueueJog({ axis: 1, stepDelta: -65, stepDelayUs: 0, flags: 0 });
    else if (key === 'C') this.motion.enqueueJog({ axis: 0, stepDelta: -65, stepDelayUs: 0, flags: 0 });
    else if (key === 'D') this.motion.enqueueJog({ axis: 0, stepDelta: 65, stepDelayUs: 0, flags: 0 });
    else if (key === '*') this.motion.handleSystem(SystemAction.SET_ZERO, 3, this.uptimeMs);
    else if (key === '1') this.motion.handleSystem(SystemAction.PEN_UP, 0, this.uptimeMs);
    else if (key === '4') this.motion.handleSystem(SystemAction.PEN_DOWN, 0, this.uptimeMs);
    else if (key === '2') this.motion.handleSystem(SystemAction.HOME, 0, this.uptimeMs);
  }

  private checkHttpAuth(authHeader?: string): boolean {
    if (!this.authRequired) return true;
    return this.auth.verifyHttpSecret(authHeader, true, this.commClockMs);
  }

  httpGetInfo(authHeader?: string): HttpResponse {
    const full = !this.authRequired || (authHeader !== undefined && this.checkHttpAuth(authHeader));
    const base: Record<string, unknown> = {
      name: this.settings.deviceName,
      protocol_version: PROTO.VERSION,
      auth_required: this.authRequired,
      paired: this.isPaired
    };
    if (full) {
      base.fw_version = this.settings.fwVersion;
      base.boot_id = this.bootId;
      base.wifi_mode = this.wifiMode;
      base.ip = this.settings.ipAddress;
      base.free_heap = this.settings.freeHeapBytes;
      base.fs_free_bytes = this.storage.freeBytes;
    }
    return { status: 200, body: JSON.stringify(base) };
  }

  httpGoto(xRaw: string | null, yRaw: string | null, authHeader?: string): HttpResponse {
    if (!this.checkHttpAuth(authHeader)) {
      return { status: 401, body: '{"error":"unauthorized"}' };
    }
    if (xRaw === null || yRaw === null) {
      return { status: 400, body: '{"error":"missing_xy"}' };
    }
    const x = Number(xRaw);
    const y = Number(yRaw);
    if (!Number.isFinite(x) || !Number.isFinite(y)) {
      return { status: 400, body: '{"error":"invalid_xy"}' };
    }
    const cfg = this.mechanics.config;
    if (x < 0 || x > cfg.maxTravelX / 100 || y < 0 || y > cfg.maxTravelY / 100) {
      return { status: 400, body: '{"error":"out_of_bounds"}' };
    }
    if (!this.motion.requestGotoMm(x, y)) {
      return { status: 409, body: '{"error":"busy_or_invalid_state"}' };
    }
    return { status: 200, body: '{"ok":true}' };
  }

  httpListFiles(authHeader?: string, includeMeta = false): HttpResponse {
    if (!this.checkHttpAuth(authHeader)) return { status: 401, body: '{"error":"unauthorized"}' };
    return this.storage.listFiles(false, undefined, this.isPaired, this.secretBytes, includeMeta);
  }

  httpUploadFile(name: string | null, body: Uint8Array, authHeader?: string) {
    if (!this.checkHttpAuth(authHeader)) return { res: { status: 401, body: '{"error":"unauthorized"}' } };
    return this.storage.uploadFile(name, body, this.motion.state, false, undefined, this.isPaired, this.secretBytes, this.settings.strictUploadValidation);
  }

  httpUploadMeta(name: string | null, body: Uint8Array, authHeader?: string) {
    if (!this.checkHttpAuth(authHeader)) return { res: { status: 401, body: '{"error":"unauthorized"}' } };
    return this.storage.uploadMeta(name, body, false, undefined, this.isPaired, this.secretBytes);
  }

  httpDeleteFile(name: string | null, authHeader?: string) {
    if (!this.checkHttpAuth(authHeader)) return { res: { status: 401, body: '{"error":"unauthorized"}' }, deleted: false };
    return this.storage.deleteFile(name, this.motion.state, false, undefined, this.isPaired, this.secretBytes);
  }

  httpRunFile(name: string | null, authHeader?: string): HttpResponse {
    if (!this.checkHttpAuth(authHeader)) return { status: 401, body: '{"error":"unauthorized"}' };
    const cfg = this.mechanics.config;
    const res = this.storage.loadForRun(name, this.motion.state, cfg.maxTravelX, cfg.maxTravelY, false, undefined, this.isPaired, this.secretBytes);
    if (!res.ok) {
      if (res.softLimit) this.motion.latchSoftLimitError();
      return res.res;
    }
    return this.motion.startOfflineJob(res.file) ? res.res : { status: 409, body: '{"error":"start_failed"}' };
  }

  private ack(refSeqId: number, ackedMsgType: number, errorCode: number): UpstreamMessage {
    return { kind: 'cmd_ack', payload: { refSeqId, ackedMsgType, errorCode, freeSlots: this.motion.freeSlots, state: this.motion.state } };
  }

  private configReport(): UpstreamMessage {
    let rflags = 0;
    if (this.isPaired) rflags |= ReportFlags.PAIRED;
    if (this.motion.state === SystemState.CALIBRATING) rflags |= ReportFlags.CALIBRATING;
    return {
      kind: 'config_report',
      payload: {
        protocolVersion: PROTO.VERSION,
        ringBufferCapacity: PROTO.RING_CAP,
        featureFlags: this.featureFlags(),
        fwVersion: this.settings.fwVersion,
        bootId: this.bootId,
        config: this.mechanics.config,
        reportFlags: rflags
      }
    };
  }

  private emitUp(msg: UpstreamMessage): MachineEvent {
    const raw = encodeUpstream(msg);
    const corrupted = this.corruptNextUpstreamCrc;
    if (corrupted) {
      this.corruptNextUpstreamCrc = false;
      raw[raw.length - 1] ^= 0x01;
    }
    this.wireTap?.('TX', raw[2], summarizeUpstream(msg), raw, !corrupted);
    return { kind: 'frame', raw };
  }
}
