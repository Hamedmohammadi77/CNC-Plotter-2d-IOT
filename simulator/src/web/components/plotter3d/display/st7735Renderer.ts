/**
 * Live 128x160 ST7735 SPI TFT Canvas Renderer (HUD + offline PLT1 QR pairing screen).
 * Renders at 2x supersampled resolution (256x320) for razor-sharp 3D grazing-angle readability.
 */
import QRCode from 'qrcode';
import { DEFAULT_ST7735_CONFIG, type St7735Config, type St7735DisplayState } from './displayTypes';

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
    if (!context) {
      throw new Error('Could not acquire 2D context for ST7735 display canvas');
    }
    this.ctx = context;
    this.ctx.imageSmoothingEnabled = false;
  }

  private ensureQrCanvas(payload: string): HTMLCanvasElement | null {
    if (!payload) return null;
    if (this.cachedQrPayload === payload && this.cachedQrCanvas) {
      return this.cachedQrCanvas;
    }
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
            if (modules.get(r, col)) {
              qctx.fillRect(col + quiet, r + quiet, 1, 1);
            }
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

  /**
   * Renders the current state onto the internal canvas.
   * Returns `true` if pixels changed and the Three.js CanvasTexture needs `needsUpdate = true`.
   */
  render(state: St7735DisplayState): boolean {
    const showQr = state.authRequired && !state.authorized;
    const used = Math.max(0, Math.min(32, 32 - state.freeSlots));
    const sig = showQr
      ? `QR|${state.ip}|${state.port}|${state.qrPayload}`
      : `HUD|${state.ip}:${state.port}|${state.xMm.toFixed(2)}|${state.yMm.toFixed(2)}|${state.zMm.toFixed(2)}|${used}|${state.stateCode}|${state.stateName}|${state.errorName}|${state.lastAckSeq}|${state.offlineActive}|${state.offlineQueued}|${state.offlineTotal}|${state.bootIdHex}|${state.penDown}|${state.dryRun}|${state.zeroed}`;

    if (sig === this.lastSignature) return false;
    this.lastSignature = sig;

    const ctx = this.ctx;
    const s = this.cfg.scaleFactor;
    const W = this.cfg.nativeWidth;
    const H = this.cfg.nativeHeight;

    ctx.save();
    ctx.setTransform(s, 0, 0, s, 0, 0);

    if (showQr) {
      this.drawQrScreen(ctx, W, H, state);
    } else {
      this.drawHudScreen(ctx, W, H, state, used);
    }

    ctx.restore();
    return true;
  }

  private drawQrScreen(
    ctx: CanvasRenderingContext2D,
    W: number,
    H: number,
    state: St7735DisplayState
  ): void {
    // Crisp white ST7735 background matching VirtualTft.tsx pairing screen
    ctx.fillStyle = '#ffffff';
    ctx.fillRect(0, 0, W, H);

    // Top pairing header bar
    ctx.fillStyle = '#0f172a';
    ctx.fillRect(0, 0, W, 18);
    ctx.fillStyle = '#4fbfa7';
    ctx.font = 'bold 8px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText('PLT1 PAIRING QR', W / 2, 9.5);

    // Render crisp QR matrix offline synchronously via QRCode.create
    const qrCanvas = this.ensureQrCanvas(state.qrPayload);
    const boxSize = 112;
    const qx = Math.floor((W - boxSize) / 2);
    const qy = 22;
    if (qrCanvas) {
      ctx.imageSmoothingEnabled = false;
      ctx.drawImage(qrCanvas, qx, qy, boxSize, boxSize);
    } else {
      ctx.strokeStyle = '#111827';
      ctx.strokeRect(qx, qy, boxSize, boxSize);
      ctx.fillStyle = '#111827';
      ctx.font = 'bold 8px monospace';
      ctx.fillText('QR UNAVAILABLE', W / 2, qy + boxSize / 2);
    }

    // Bottom caption
    ctx.fillStyle = '#000000';
    ctx.font = 'bold 7.5px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.textAlign = 'center';
    ctx.fillText('SCAN TO PAIR', W / 2, 142);
    ctx.fillStyle = '#334155';
    ctx.font = '7px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.fillText(`${state.ip}:${state.port}`, W / 2, 152);
  }

  private drawHudScreen(
    ctx: CanvasRenderingContext2D,
    W: number,
    H: number,
    state: St7735DisplayState,
    used: number
  ): void {
    // Deep black OLED/TFT backing matching VirtualTft.tsx & ST77XX_BLACK
    ctx.fillStyle = '#020408';
    ctx.fillRect(0, 0, W, H);

    ctx.textAlign = 'left';
    ctx.textBaseline = 'top';

    // 1. Header IP bar (Rows 0..19)
    ctx.fillStyle = '#081216';
    ctx.fillRect(0, 0, W, 19);
    ctx.fillStyle = '#22c55e';
    ctx.font = 'bold 8.5px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.fillText(`IP:${state.ip}:${state.port}`, 4, 6, W - 8);

    // 2. White-bordered coordinate HUD box (Rows 22..77)
    ctx.strokeStyle = '#f8fafc';
    ctx.lineWidth = 1;
    ctx.strokeRect(3.5, 22.5, W - 7, 56);

    ctx.fillStyle = '#38bdf8';
    ctx.font = 'bold 10.5px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.fillText(`X:${state.xMm.toFixed(2).padStart(6, ' ')} mm`, 9, 28);
    ctx.fillText(`Y:${state.yMm.toFixed(2).padStart(6, ' ')} mm`, 9, 44);
    ctx.fillStyle = state.penDown ? '#4fbfa7' : '#fbbf24';
    const zSign = state.zMm >= 0 ? '+' : '';
    ctx.fillText(`Z:${zSign}${state.zMm.toFixed(2)} mm`, 9, 60);

    // 3. Buffer gauge bar (Rows 84..100)
    ctx.fillStyle = '#f59e0b';
    ctx.font = 'bold 8.5px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.fillText(`BUF: ${used}/32`, 4, 85);

    ctx.strokeStyle = '#e2e8f0';
    ctx.lineWidth = 1;
    ctx.strokeRect(4.5, 96.5, W - 9, 10);
    const barMax = W - 13;
    const barW = Math.round((used / 32) * barMax);
    if (barW > 0) {
      ctx.fillStyle = used > 24 ? '#ef4444' : '#f59e0b';
      ctx.fillRect(6, 98, barW, 7);
    }

    // 4. State badge
    const isEstop = state.stateCode === 6 || state.stateName === 'ESTOP_LATCH';
    const isStreaming = state.stateCode === 2 || state.stateName === 'STREAMING';
    const isPaused = state.stateCode === 3 || state.stateName === 'HOLD_PAUSED';
    ctx.fillStyle = isEstop ? '#ef4444' : isStreaming ? '#22c55e' : isPaused ? '#f59e0b' : '#e2e8f0';
    ctx.font = 'bold 9px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.fillText(`STATE: ${state.stateName}`, 4, 113);

    // 5. SEQ / PLT progress line
    ctx.fillStyle = '#f1f5f9';
    ctx.font = '8.5px ui-monospace, SFMono-Regular, Menlo, monospace';
    const progText = state.offlineActive
      ? `PLT: ${state.offlineQueued}/${state.offlineTotal}`
      : `SEQ: ${state.lastAckSeq}`;
    ctx.fillText(progText, 4, 127);

    // 6. Status badges (DRY-RUN / ZEROED / ERROR)
    if (state.errorName && state.errorName !== 'NONE') {
      ctx.fillStyle = '#f87171';
      ctx.font = 'bold 7.5px ui-monospace, SFMono-Regular, Menlo, monospace';
      ctx.fillText(`ERR: ${state.errorName.slice(0, 18)}`, 4, 138);
    } else if (state.dryRun || state.zeroed) {
      ctx.fillStyle = state.dryRun ? '#fbbf24' : '#d8a85c';
      ctx.font = 'bold 7.5px ui-monospace, SFMono-Regular, Menlo, monospace';
      const tags: string[] = [];
      if (state.dryRun) tags.push('DRY-RUN');
      if (state.zeroed) tags.push('ZEROED');
      if (state.penDown) tags.push('PEN:DN');
      ctx.fillText(tags.join('  '), 4, 138);
    }

    // 7. Boot ID footer
    ctx.fillStyle = '#94a3b8';
    ctx.font = '7.5px ui-monospace, SFMono-Regular, Menlo, monospace';
    ctx.fillText(`BOOT: ${state.bootIdHex}`, 4, 148);
  }
}
