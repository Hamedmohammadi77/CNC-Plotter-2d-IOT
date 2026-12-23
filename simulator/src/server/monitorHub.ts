import QRCode from 'qrcode';
import { WebSocketServer, WebSocket } from 'ws';
import { ERROR_NAMES, STATE_NAMES } from '../protocol/constants.ts';
import type { BacklashMarker, StrokeRecord, WireLogEntry } from '../machine/types.ts';
import type { VirtualEsp32Machine } from '../machine/virtualEsp32.ts';
import type { MonitorCommand, MonitorSnapshot } from '../web/types.ts';

export function isAllowedMonitorOrigin(origin: string | undefined, vulnerableMode: boolean): boolean {
  if (vulnerableMode) return true;
  if (!origin) return false;
  return /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(origin.trim());
}

export class MonitorHub {
  private wss: WebSocketServer;
  private clients = new Set<WebSocket>();
  private wireLog: WireLogEntry[] = [];
  private wireSeq = 1;
  private lastStrokeRev = -1;
  private lastStrokeCount = 0;
  private lastBacklashCount = 0;
  private lastQr = '';
  private qrDataUrl = '';
  private speed: 1 | 10 | 200 = 1;
  cswshVulnerable = false;
  private onCommand: (cmd: MonitorCommand) => void;
  private getHostChoices: () => string[];

  constructor(
    port: number,
    private machine: VirtualEsp32Machine,
    getHostChoices: () => string[],
    onCommand: (cmd: MonitorCommand) => void
  ) {
    this.getHostChoices = getHostChoices;
    this.onCommand = onCommand;
    this.wss = new WebSocketServer({
      host: '127.0.0.1',
      port,
      verifyClient: (info, done) => {
        const ok = isAllowedMonitorOrigin(info.origin, this.cswshVulnerable);
        done(ok, ok ? undefined : 403, ok ? undefined : 'Forbidden Origin');
      }
    });
    this.wss.on('connection', async (ws) => {
      this.clients.add(ws);
      ws.on('close', () => this.clients.delete(ws));
      ws.on('message', (data) => {
        try {
          const cmd = JSON.parse(data.toString()) as MonitorCommand;
          this.onCommand(cmd);
        } catch {
        }
      });
      const snap = await this.buildSnapshot();
      ws.send(JSON.stringify({ type: 'snapshot', data: snap }));
      ws.send(JSON.stringify({ type: 'wire_batch', data: this.wireLog }));
      ws.send(
        JSON.stringify({
          type: 'strokes',
          mode: 'full',
          data: this.machine.motion.strokes,
          backlash: this.machine.motion.backlashMarkers
        })
      );
    });
  }

  setSpeed(speed: 1 | 10 | 200): void { this.speed = speed; }
  getSpeed(): 1 | 10 | 200 { return this.speed; }

  pushWire(dir: 'TX' | 'RX', msgType: number | null, summary: string, hex: string, crcValid: boolean, bytes: number): void {
    const entry: WireLogEntry = { id: this.wireSeq++, ts: Date.now(), dir, msgType, summary, hex, crcValid, bytes };
    this.wireLog.push(entry);
    if (this.wireLog.length > 250) this.wireLog.shift();
    this.broadcast({ type: 'wire', data: entry });
  }

  clearWire(): void {
    this.wireLog = [];
    this.broadcast({ type: 'wire_batch', data: [] });
  }

  async broadcastState(): Promise<void> {
    if (this.clients.size === 0) return;
    const snap = await this.buildSnapshot();
    this.broadcast({ type: 'snapshot', data: snap });
    const mot = this.machine.motion;
    if (mot.currentStrokeRevision !== this.lastStrokeRev) {
      if (mot.strokes.length < this.lastStrokeCount || this.lastStrokeRev === -1) {
        this.broadcast({ type: 'strokes', mode: 'full', data: mot.strokes, backlash: mot.backlashMarkers });
      } else {
        const deltaS: StrokeRecord[] = mot.strokes.slice(this.lastStrokeCount);
        const deltaB: BacklashMarker[] = mot.backlashMarkers.slice(this.lastBacklashCount);
        if (deltaS.length > 0 || deltaB.length > 0) {
          this.broadcast({ type: 'strokes', mode: 'append', data: deltaS, backlash: deltaB });
        }
      }
      this.lastStrokeRev = mot.currentStrokeRevision;
      this.lastStrokeCount = mot.strokes.length;
      this.lastBacklashCount = mot.backlashMarkers.length;
    }
  }

  private async buildSnapshot(): Promise<MonitorSnapshot> {
    const m = this.machine;
    const qr = m.pairingQr;
    if (qr !== this.lastQr) {
      this.lastQr = qr;
      this.qrDataUrl = await QRCode.toDataURL(qr, { errorCorrectionLevel: 'L', margin: 2, width: 200 });
    }
    const telem = m.motion.telemetry(m.auth.isAuthorized);
    const stage = (() => {
      if (telem.errorCode !== 0 && telem.state === 5) return 'FAULT';
      if (telem.state === 6) return 'ESTOP';
      if (telem.state === 7) return 'CALIBRATING';
      if (telem.state === 3) return 'PAUSED';
      if (telem.state === 2) return 'STREAMING';
      if (!m.isClientConnected) return m.motion.lastAckSeq > 0 ? 'COMPLETE' : 'DISCONNECTED';
      if (m.authRequired && !m.auth.isAuthorized) return m.isPaired ? 'AUTH' : 'PAIRING';
      if (m.configSent) return 'READY';
      return 'CONNECTED';
    })();
    return {
      profile: m.settings.profile,
      speed: this.speed,
      forceBusy: m.forceClientBusy,
      strictUpload: m.settings.strictUploadValidation,
      biArc: m.settings.enableBiArc,
      ip: m.settings.ipAddress,
      hostChoices: this.getHostChoices(),
      port: m.settings.port,
      bootIdHex: `0x${m.bootId.toString(16).toUpperCase()}`,
      connected: m.isClientConnected,
      authRequired: m.authRequired,
      paired: m.isPaired,
      authorized: m.auth.isAuthorized,
      configSent: m.configSent,
      secretHex: m.activeSecretHex,
      qrPayload: qr,
      qrDataUrl: this.qrDataUrl,
      stage,
      stateName: STATE_NAMES[telem.state] ?? String(telem.state),
      stateCode: telem.state,
      errorName: ERROR_NAMES[telem.errorCode] ?? String(telem.errorCode),
      xMm: telem.currentX / 100,
      yMm: telem.currentY / 100,
      zMm: telem.currentZ / 100,
      physicalXMm: m.mechanics.physicalXMm,
      physicalYMm: m.mechanics.physicalYMm,
      bedMaxXMm: m.mechanics.config.maxTravelX / 100,
      bedMaxYMm: m.mechanics.config.maxTravelY / 100,
      freeSlots: telem.freeSlots,
      lastAckSeq: telem.lastAckSeq,
      coilMask: m.mechanics.coilMask,
      penDown: m.mechanics.isPenDown,
      zeroed: m.mechanics.isZeroed,
      offlineActive: m.motion.isOfflineJobActive,
      offlineQueued: m.motion.offlineQueued,
      offlineTotal: m.motion.offlineTotal,
      dryRun: m.motion.isDryRunActive,
      backlashCountX: m.mechanics.backlashInjectionsX,
      backlashCountY: m.mechanics.backlashInjectionsY,
      fsFreeBytes: m.storage.freeBytes,
      files: m.storage.entries(true),
      lastChiptune: m.motion.chiptunes[m.motion.chiptunes.length - 1] ?? null,
      debugTelem: m.latestDebugTelemetry(),
      debugStreamOn: m.debugTelemEnabled,
      calFaults: { ...m.mechanics.calFaults },
      cswshVulnerable: this.cswshVulnerable
    };
  }

  private broadcast(payload: unknown): void {
    const text = JSON.stringify(payload);
    for (const c of this.clients) {
      if (c.readyState === WebSocket.OPEN) c.send(text);
    }
  }
}