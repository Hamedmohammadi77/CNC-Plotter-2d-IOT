import QRCode from 'qrcode';
import { DEFAULT_ST7735_CONFIG, ST7735_PAGE_NAMES, type St7735Config, type St7735DisplayState } from './displayTypes';

export class St7735Renderer {
  readonly canvas: HTMLCanvasElement;
  readonly ctx: CanvasRenderingContext2D;
  private readonly cfg: St7735Config;
  private cachedQrPayload = '';
  private cachedQrCanvas: HTMLCanvasElement | null = null;
  private lastSignature = '';

  constructor(cfg: St7735Config = DEFAULT_ST7735_CONFIG) {
    this.cfg = cfg;
    this.canvas = document.createElement('canvas');
    this.canvas.width = cfg.nativeWidth * cfg.scaleFactor;
    this.canvas.height = cfg.nativeHeight * cfg.scaleFactor;
    const context = this.canvas.getContext('2d');
    if (!context) throw new Error('Could not acquire 2D context for ST7735 display canvas');
    this.ctx = context;
    this.ctx.imageSmoothingEnabled = false;
  }

  private ensureQrCanvas(payload: string): HTMLCanvasElement | null {
    if (!payload) return null;
    if (this.cachedQrPayload === payload && this.cachedQrCanvas) return this.cachedQrCanvas;
    this.cachedQrPayload = payload;
    try {
      const qr = QRCode.create(payload, { errorCorrectionLevel: 'L' });
      const modules = qr.modules;
      const size = modules.size;
      const quiet = 2;
      const total = size + quiet * 2;
      const c = document.createElement('canvas');
      c.width = total;
      c.height = total;
      const qctx = c.getContext('2d');
      if (qctx) {
        qctx.fillStyle = '#ffffff';
        qctx.fillRect(0, 0, total, total);
        qctx.fillStyle = '#000000';
        for (let r = 0; r < size; r++) {
          for (let col = 0; col < size; col++) {
            if (modules.get(r, col)) qctx.fillRect(col + quiet, r + quiet, 1, 1);
          }
        }
      }
      this.cachedQrCanvas = c;
      return c;
    } catch {
      this.cachedQrCanvas = null;
      return null;
    }
  }

  render(state: St7735DisplayState): boolean {
    const used = Math.max(0, Math.min(32, 32 - state.freeSlots));
    const sig = [
      state.page, state.joyMode, state.menuCursor, state.jogStepMm,
      state.ip, state.port, state.xMm.toFixed(2), state.yMm.toFixed(2), state.zMm.toFixed(2),
      used, state.stateCode, state.errorName, state.lastAckSeq,
      state.offlineActive, state.offlineQueued, state.offlineTotal,
      state.bootIdHex, state.authRequired, state.paired, state.authorized,
      state.qrPayload, state.penDown, state.dryRun, state.zeroed,
      state.files.length, state.debugTelem.freeHeap, state.debugTelem.chipTempX10C,
      state.debugTelem.rssiDbm, state.debugTelem.coilPhaseXy, state.debugTelem.coilPhaseZ,
      state.calFaults.stepsScaleX, state.calFaults.fakeBacklashX, state.calFaults.fakeMaxTravelXMm
    ].join('|');

    if (sig === this.lastSignature) return false;
    this.lastSignature = sig;

    const ctx = this.ctx;
    const s = this.cfg.scaleFactor;
    const W = this.cfg.nativeWidth;
    const H = this.cfg.nativeHeight;

    ctx.save();
    ctx.setTransform(s, 0, 0, s, 0, 0);

    if (state.page === 4 && state.authRequired && !state.authorized) {
      this.drawQrScreen(ctx, W, H, state);
    } else {
      ctx.fillStyle = '#020408';
      ctx.fillRect(0, 0, W, H);
      this.drawHeader(ctx, W, state);
      switch (state.page) {
        case 0: this.drawHudPage(ctx, W, state, used); break;
        case 1: this.drawJogPage(ctx, W, state); break;
        case 2: this.drawFilesPage(ctx, W, state); break;
        case 3: this.drawCalPage(ctx, W, state); break;
        case 4: this.drawWifiPage(ctx, W, state); break;
        case 5: this.drawDiagPage(ctx, W, state); break;
      }
      this.drawFooter(ctx, W, H, state);
    }

    ctx.restore();
    return true;
  }

  private drawHeader(ctx: CanvasRenderingContext2D, W: number, state: St7735DisplayState): void {
    ctx.fillStyle = '#0d1b24';
    ctx.fillRect(0, 0, W, 18);
    ctx.textAlign = 'left';
    ctx.textBaseline = 'middle';
    ctx.fillStyle = '#d8a85c';
    ctx.font = 'bold 7.5px ui-monospace, Menlo, monospace';
    ctx.fillText(`P${state.page + 1}/6 ${ST7735_PAGE_NAMES[state.page]}`, 4, 9);
    ctx.textAlign = 'right';
    ctx.fillStyle = state.joyMode === 'MENU' ? '#4fbfa7' : '#38bdf8';
    ctx.fillText(state.joyMode, W - 4, 9);
    ctx.textAlign = 'left';
    ctx.textBaseline = 'top';
  }

  private drawFooter(ctx: CanvasRenderingContext2D, W: number, H: number, state: St7735DisplayState): void {
    ctx.fillStyle = '#0a1017';
    ctx.fillRect(0, H - 14, W, 14);
    ctx.fillStyle = '#94a3b8';
    ctx.font = '6.5px ui-monospace, Menlo, monospace';
    ctx.fillText(`SIM/FUT · ${state.paired ? 'TOFU:OK' : 'UNPAIRED'}`, 4, H - 10);
  }

  private drawQrScreen(ctx: CanvasRenderingContext2D, W: number, H: number, state: St7735DisplayState): void {
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, W, H);
    ctx.fillStyle = '#0f172a';
    ctx.fillRect(0, 0, W, 18);
    ctx.fillStyle = '#4fbfa7';
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText('PLT1 FALLBACK QR', W / 2, 9.5);
    const qrCanvas = this.ensureQrCanvas(state.qrPayload);
    const boxSize = 108;
    const qx = Math.floor((W - boxSize) / 2);
    if (qrCanvas) {
      ctx.imageSmoothingEnabled = false;
      ctx.drawImage(qrCanvas, qx, 22, boxSize, boxSize);
    }
    ctx.fillStyle = '#000000';
    ctx.font = 'bold 7.5px ui-monospace, Menlo, monospace';
    ctx.fillText(state.paired ? 'PAIRED OWNER QR' : 'TOFU READY', W / 2, 138);
    ctx.fillStyle = '#334155';
    ctx.font = '7px ui-monospace, Menlo, monospace';
    ctx.fillText(`${state.ip}:${state.port}`, W / 2, 149);
  }

  private drawHudPage(ctx: CanvasRenderingContext2D, W: number, state: St7735DisplayState, used: number): void {
    ctx.fillStyle = '#22c55e';
    ctx.font = 'bold 7.5px ui-monospace, Menlo, monospace';
    ctx.fillText(`${state.ip}:${state.port}`, 4, 21);
    ctx.strokeStyle = '#e2e8f0';
    ctx.strokeRect(4, 32, W - 8, 48);
    ctx.fillStyle = '#38bdf8';
    ctx.font = 'bold 9.5px ui-monospace, Menlo, monospace';
    ctx.fillText(`X:${state.xMm.toFixed(2).padStart(6, ' ')}mm`, 8, 36);
    ctx.fillText(`Y:${state.yMm.toFixed(2).padStart(6, ' ')}mm`, 8, 50);
    ctx.fillStyle = state.penDown ? '#4fbfa7' : '#fbbf24';
    ctx.fillText(`Z:${(state.zMm >= 0 ? '+' : '') + state.zMm.toFixed(2)}mm`, 8, 64);
    ctx.fillStyle = '#f59e0b';
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    ctx.fillText(`BUF: ${used}/32`, 4, 84);
    ctx.strokeStyle = '#cbd5e1';
    ctx.strokeRect(4, 95, W - 8, 8);
    const barW = Math.round((used / 32) * (W - 12));
    if (barW > 0) {
      ctx.fillStyle = used > 24 ? '#ef4444' : '#f59e0b';
      ctx.fillRect(6, 97, barW, 4);
    }
    ctx.fillStyle = state.stateCode === 6 ? '#ef4444' : state.stateCode === 2 ? '#22c55e' : '#e2e8f0';
    ctx.font = 'bold 8.5px ui-monospace, Menlo, monospace';
    ctx.fillText(`STATE:${state.stateName}`, 4, 108);
    ctx.fillStyle = '#cbd5e1';
    ctx.font = '8px ui-monospace, Menlo, monospace';
    ctx.fillText(state.offlineActive ? `PLT:${state.offlineQueued}/${state.offlineTotal}` : `SEQ:${state.lastAckSeq}`, 4, 121);
    if (state.errorName !== 'NONE') {
      ctx.fillStyle = '#f87171';
      ctx.fillText(`ERR:${state.errorName.slice(0, 15)}`, 4, 133);
    } else {
      ctx.fillStyle = state.dryRun ? '#fbbf24' : '#d8a85c';
      ctx.fillText(`${state.penDown ? 'PEN:DN' : 'PEN:UP'} ${state.zeroed ? 'ZERO' : ''}`, 4, 133);
    }
  }

  private drawJogPage(ctx: CanvasRenderingContext2D, W: number, state: St7735DisplayState): void {
    const items = [
      `Step: ${state.jogStepMm.toFixed(1)} mm`,
      `Pen: ${state.penDown ? 'DOWN' : 'UP'} (SW)`,
      'Home X/Y -> 0,0',
      'Set Work Zero',
    ];
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    items.forEach((lbl, idx) => {
      const sel = (state.menuCursor % items.length) === idx;
      if (sel) {
        ctx.fillStyle = '#1e3a38';
        ctx.fillRect(4, 24 + idx * 24, W - 8, 20);
      }
      ctx.fillStyle = sel ? '#4fbfa7' : '#cbd5e1';
      ctx.fillText(`${sel ? '>' : ' '} ${lbl}`, 8, 29 + idx * 24);
    });
    ctx.fillStyle = '#38bdf8';
    ctx.fillText(`Pos (${state.xMm.toFixed(1)}, ${state.yMm.toFixed(1)})`, 8, 126);
  }

  private drawFilesPage(ctx: CanvasRenderingContext2D, W: number, state: St7735DisplayState): void {
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    if (state.files.length === 0) {
      ctx.fillStyle = '#94a3b8';
      ctx.fillText('No .plt files', 8, 34);
      return;
    }
    const selIdx = state.menuCursor % state.files.length;
    const windowStart = Math.max(0, Math.min(state.files.length - 5, selIdx - 2));
    state.files.slice(windowStart, windowStart + 5).forEach((f, row) => {
      const idx = windowStart + row;
      const sel = idx === selIdx;
      if (sel) {
        ctx.fillStyle = '#292214';
        ctx.fillRect(4, 24 + row * 22, W - 8, 18);
      }
      ctx.fillStyle = sel ? '#d8a85c' : '#e2e8f0';
      ctx.fillText(`${sel ? '>' : ' '}${f.name.slice(0, 14)}`, 6, 28 + row * 22);
    });
    ctx.fillStyle = '#4fbfa7';
    ctx.fillText('SW: Run Selected', 8, 134);
  }

  private drawCalPage(ctx: CanvasRenderingContext2D, _W: number, state: St7735DisplayState): void {
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    ctx.fillStyle = '#e2e8f0';
    ctx.fillText(`Bed: ${state.bedMaxXMm}x${state.bedMaxYMm}mm`, 6, 24);
    ctx.fillText(`Scale X:${state.calFaults.stepsScaleX.toFixed(2)}`, 6, 38);
    ctx.fillText(`Scale Y:${state.calFaults.stepsScaleY.toFixed(2)}`, 6, 52);
    ctx.fillStyle = '#f59e0b';
    ctx.fillText(`FakeBL: ${state.calFaults.fakeBacklashX}/${state.calFaults.fakeBacklashY}`, 6, 68);
    ctx.fillText(`WallX: ${state.calFaults.fakeMaxTravelXMm ?? 'none'}`, 6, 82);
    ctx.fillText(`WallY: ${state.calFaults.fakeMaxTravelYMm ?? 'none'}`, 6, 96);
    ctx.fillStyle = '#38bdf8';
    ctx.fillText(`CalSeq: ${state.debugTelem.calStepSeq}`, 6, 114);
  }

  private drawWifiPage(ctx: CanvasRenderingContext2D, _W: number, state: St7735DisplayState): void {
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    ctx.fillStyle = '#22c55e';
    ctx.fillText(`IP: ${state.ip}`, 6, 24);
    ctx.fillText(`Port: ${state.port}`, 6, 38);
    ctx.fillStyle = state.paired ? '#4fbfa7' : '#38bdf8';
    ctx.fillText(`Mode: ${state.authRequired ? (state.paired ? 'TOFU PAIRED' : 'TOFU READY') : 'OPEN'}`, 6, 54);
    ctx.fillStyle = '#e2e8f0';
    ctx.fillText(`Client: ${state.authorized ? 'AUTH OK' : 'WAIT'}`, 6, 68);
    ctx.fillText(`RSSI: ${state.debugTelem.rssiDbm} dBm`, 6, 84);
    ctx.fillStyle = '#f59e0b';
    ctx.fillText('SW: Reset Pairing', 6, 108);
  }

  private drawDiagPage(ctx: CanvasRenderingContext2D, _W: number, state: St7735DisplayState): void {
    const d = state.debugTelem;
    ctx.font = 'bold 8px ui-monospace, Menlo, monospace';
    ctx.fillStyle = '#38bdf8';
    ctx.fillText(`Heap: ${Math.round(d.freeHeap / 1024)} KB`, 6, 24);
    ctx.fillText(`Temp: ${(d.chipTempX10C / 10).toFixed(1)} C`, 6, 38);
    ctx.fillText(`Jitt: ${d.maxStepJitterUs} us`, 6, 52);
    ctx.fillText(`QHWM: ${d.queueHighWater}/32`, 6, 66);
    const px = d.coilPhaseXy & 0x0f;
    const py = (d.coilPhaseXy >> 4) & 0x0f;
    ctx.fillStyle = '#4fbfa7';
    ctx.fillText(`X:${px.toString(2).padStart(4, '0')} Y:${py.toString(2).padStart(4, '0')}`, 6, 84);
    ctx.fillText(`Z:${d.coilPhaseZ.toString(2).padStart(4, '0')} Btn:${d.buttonMask}`, 6, 98);
    ctx.fillStyle = '#cbd5e1';
    ctx.fillText(`Boot:${state.bootIdHex}`, 6, 114);
  }
}