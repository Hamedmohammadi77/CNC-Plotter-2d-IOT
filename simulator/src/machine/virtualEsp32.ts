import { parseHexSecret } from '../protocol/auth.ts';
import {
  AuthStatus,
  ConfigFlags,
  ErrorCode,
  FeatureFlags,
  MsgType,
  PROTO,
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
import type { ConfigPayload, DownstreamMessage, UpstreamMessage } from '../protocol/types.ts';
import { VirtualAuthSession } from './authSession.ts';
import { sanitizeConfig, VirtualMechanics } from './mechanics.ts';
import { VirtualMotionEngine } from './motionEngine.ts';
import { VirtualStorage } from './storage.ts';
import type { FirmwareProfile, HttpResponse, MachineEvent, SimulatorSettings, WireTapFn } from './types.ts';

export function defaultSettings(ipAddress = '127.0.0.1'): SimulatorSettings {
  return {
    profile: 'CORE',
    deviceName: 'cnc-plotter',
    fwVersion: 0x00020000,
    ipAddress,
    port: PROTO.DEFAULT_PORT,
    secretHex: 'A8F4B92C11E03D7A9C44B20F6E81A5C3',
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
  private commClockMs = 0;
  private lastActivityMs = 0;
  private lastTelemetryMs = 0;
  private pendingWifiReconnectAt: number | null = null;
  private wireTap?: WireTapFn;

  constructor(settings: SimulatorSettings = defaultSettings(), wireTap?: WireTapFn, challengeGen?: () => bigint) {
    this.settings = { ...settings };
    this.persistedConfig = sanitizeConfig(defaultConfig());
    this.mechanics = new VirtualMechanics(this.persistedConfig);
    this.motion = new VirtualMotionEngine(this.mechanics);
    this.storage = new VirtualStorage(settings.fsCapacityBytes);
    this.auth = new VirtualAuthSession(challengeGen);
    this.bootId = settings.initialBootId || 1;
    this.wireTap = wireTap;
    this.motion.recordChiptune(0, 0);
  }

  get authRequired(): boolean { return this.settings.profile === 'FULL'; }
  get secretBytes(): Uint8Array { return parseHexSecret(this.settings.secretHex)!; }
  get pairingQr(): string { return formatPairingQr(this.settings.ipAddress, this.settings.port, this.secretBytes); }

  featureFlags(): number {
    let f = FeatureFlags.FW_BACKLASH | FeatureFlags.WIFI_PROV | FeatureFlags.CHIPTUNE | FeatureFlags.LITTLEFS;
    if (this.authRequired) f |= FeatureFlags.AUTH_REQUIRED | FeatureFlags.TFT_HUD | FeatureFlags.KEYPAD;
    if (this.settings.enableBiArc) f |= FeatureFlags.BI_ARC;
    return f;
  }

  setProfile(profile: FirmwareProfile): void {
    this.settings.profile = profile;
    if (!this.isClientConnected) this.auth.onDisconnect(this.authRequired);
  }

  onClientConnect(): MachineEvent[] {
    const out: MachineEvent[] = [];
    const activeBlocking =
      this.isClientConnected &&
      (!this.authRequired || this.auth.isAuthorized) &&
      this.commClockMs - this.lastActivityMs <= PROTO.COMM_TIMEOUT_MS;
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
    this.lastActivityMs = this.commClockMs;
    this.lastTelemetryMs = this.uptimeMs;
    const ch = this.auth.onConnect(this.authRequired, this.commClockMs);
    if (ch) {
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
    this.pendingWifiReconnectAt = null;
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
      this.lastActivityMs = this.commClockMs;
      this.auth.refreshLease(this.authRequired, this.commClockMs);
      if (this.authRequired && !this.auth.isAuthorized && !this.auth.isPreAuthAllowed(f.msgType)) {
        this.wireTap?.('RX', f.msgType, `BLOCKED_AUTH 0x${f.msgType.toString(16)}`, f.payload, true);
        out.push(this.emitUp(this.ack(0, f.msgType, ErrorCode.AUTH_REQUIRED)));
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
        }
        return;
      case 'ping':
        out.push(this.emitUp({ kind: 'pong', payload: { pingId: msg.payload.pingId, clientTimeMs: msg.payload.clientTimeMs, serverUptimeMs: BigInt(this.uptimeMs) } }));
        return;
      case 'auth_handshake':
        if (!this.authRequired) {
          out.push(this.emitUp({ kind: 'auth_result', payload: { status: AuthStatus.OK, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: VirtualAuthSession.SESSION_TTL_S } }));
          return;
        }
        {
          const ev = this.auth.evaluate(msg.payload, this.secretBytes, this.commClockMs);
          out.push(this.emitUp({ kind: 'auth_result', payload: ev.result }));
          if (ev.result.status === AuthStatus.OK) {
            this.configSent = true;
            this.lastTelemetryMs = this.uptimeMs;
            out.push(this.emitUp(this.configReport()));
            out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(true) }));
          } else if (ev.close) {
            this.isClientConnected = false;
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

    if (this.pendingWifiReconnectAt !== null && this.commClockMs >= this.pendingWifiReconnectAt) {
      this.pendingWifiReconnectAt = null;
      if (this.isClientConnected) {
        this.isClientConnected = false;
        this.auth.onDisconnect(this.authRequired);
        return [{ kind: 'close', code: 1001, reason: 'wifi_reconnect' }];
      }
    }
    if (this.auth.isTimedOut(this.authRequired, this.isClientConnected, this.commClockMs)) {
      this.isClientConnected = false;
      this.auth.onDisconnect(this.authRequired);
      return [{ kind: 'close', code: 1000, reason: 'auth_timeout' }];
    }
    if (this.isClientConnected && this.commClockMs - this.lastActivityMs > PROTO.COMM_TIMEOUT_MS) {
      this.motion.triggerCommTimeoutPause(this.uptimeMs);
    }
    if (this.isClientConnected && (!this.authRequired || this.auth.isAuthorized)) {
      if (this.motion.state !== prev || this.uptimeMs - this.lastTelemetryMs >= 50) {
        this.lastTelemetryMs = this.uptimeMs;
        out.push(this.emitUp({ kind: 'telemetry', payload: this.motion.telemetry(this.auth.isAuthorized) }));
      }
    }
    return out;
  }

  injectBrownout(): MachineEvent[] {
    const was = this.isClientConnected;
    this.isClientConnected = false;
    this.configSent = false;
    this.pendingWifiReconnectAt = null;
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

  httpGetInfo(): HttpResponse {
    return {
      status: 200,
      body: JSON.stringify({
        name: this.settings.deviceName,
        fw_version: this.settings.fwVersion,
        protocol_version: PROTO.VERSION,
        boot_id: this.bootId,
        auth_required: this.authRequired,
        wifi_mode: this.wifiMode,
        ip: this.settings.ipAddress,
        free_heap: this.settings.freeHeapBytes,
        fs_free_bytes: this.storage.freeBytes
      })
    };
  }

  httpGoto(xRaw: string | null, yRaw: string | null, authHeader?: string): HttpResponse {
    if (!this.storage.isAuthorized(this.authRequired, authHeader, this.secretBytes)) {
      return { status: 401, body: '{"error":"unauthorized"}' };
    }
    if (xRaw === null || yRaw === null || Number.isNaN(Number(xRaw)) || Number.isNaN(Number(yRaw))) {
      return { status: 400, body: '{"error":"missing_xy"}' };
    }
    if (!this.motion.requestGotoMm(Number(xRaw), Number(yRaw))) {
      return { status: 409, body: '{"error":"busy_or_invalid_state"}' };
    }
    return { status: 200, body: '{"ok":true}' };
  }

  httpListFiles(authHeader?: string): HttpResponse {
    return this.storage.listFiles(this.authRequired, authHeader, this.secretBytes);
  }

  httpUploadFile(name: string | null, body: Uint8Array, authHeader?: string) {
    return this.storage.uploadFile(name, body, this.motion.state, this.authRequired, authHeader, this.secretBytes, this.settings.strictUploadValidation);
  }

  httpDeleteFile(name: string | null, authHeader?: string) {
    return this.storage.deleteFile(name, this.motion.state, this.authRequired, authHeader, this.secretBytes);
  }

  httpRunFile(name: string | null, authHeader?: string): HttpResponse {
    const cfg = this.mechanics.config;
    const res = this.storage.loadForRun(name, this.motion.state, cfg.maxTravelX, cfg.maxTravelY, this.authRequired, authHeader, this.secretBytes);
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
    return {
      kind: 'config_report',
      payload: {
        protocolVersion: PROTO.VERSION,
        ringBufferCapacity: PROTO.RING_CAP,
        featureFlags: this.featureFlags(),
        fwVersion: this.settings.fwVersion,
        bootId: this.bootId,
        config: this.mechanics.config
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