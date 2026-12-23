import { existsSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { WebSocketServer, WebSocket } from 'ws';
import { toHexUpper } from '../protocol/crc8.ts';
import type { MachineEvent } from '../machine/types.ts';
import { defaultSettings, VirtualEsp32Machine } from '../machine/virtualEsp32.ts';
import { MonitorHub } from './monitorHub.ts';
import { listLanIpv4s } from './networkInfo.ts';

const MAX_BODY = 1_048_576;

export function corsHeadersForOrigin(origin: string | undefined): Record<string, string> {
  if (origin && /^https?:\/\/(localhost|127\.0\.0\.1)(:\d+)?$/i.test(origin.trim())) {
    return {
      'Access-Control-Allow-Origin': origin.trim(),
      'Vary': 'Origin',
      'Access-Control-Allow-Headers': 'Content-Type, X-Plotter-Auth',
      'Access-Control-Allow-Methods': 'GET, POST, DELETE, OPTIONS'
    };
  }
  return {};
}

function sendJson(res: http.ServerResponse, status: number, body: string, origin?: string): void {
  res.writeHead(status, {
    'Content-Type': 'application/json',
    'Content-Length': String(Buffer.byteLength(body)),
    'Connection': 'close',
    ...corsHeadersForOrigin(origin)
  });
  res.end(body);
}

function readBody(req: http.IncomingMessage): Promise<Uint8Array | null> {
  return new Promise((resolve) => {
    const chunks: Buffer[] = [];
    let len = 0;
    req.on('data', (c: Buffer) => {
      len += c.length;
      if (len > MAX_BODY) {
        req.destroy();
        resolve(null);
        return;
      }
      chunks.push(c);
    });
    req.on('end', () => resolve(new Uint8Array(Buffer.concat(chunks))));
    req.on('error', () => resolve(null));
  });
}

export function startSimulator(): void {
  const pltDir = path.resolve(process.cwd(), 'data', 'plt');
  mkdirSync(pltDir, { recursive: true });
  const lanIps = listLanIpv4s();
  const initialIp = lanIps[0] ?? '127.0.0.1';
  const getHosts = () => Array.from(new Set([...listLanIpv4s(), '10.0.2.2', '127.0.0.1']));

  let monitor!: MonitorHub;
  const machine = new VirtualEsp32Machine(defaultSettings(initialIp), (dir, msgType, summary, raw, crcValid) => {
    monitor?.pushWire(dir, msgType, summary, toHexUpper(raw), crcValid, raw.length);
  });

  try {
    for (const name of readdirSync(pltDir)) {
      if (!name.endsWith('.plt')) continue;
      try {
        const bytes = new Uint8Array(readFileSync(path.join(pltDir, name)));
        const metaPath = path.join(pltDir, name.slice(0, -4) + '.meta');
        const metaRaw = existsSync(metaPath) ? readFileSync(metaPath, 'utf8') : undefined;
        machine.storage.seedFile(name, bytes, metaRaw);
      } catch (e) {
        console.warn(`Skipping unreadable gallery file "${name}":`, e);
      }
    }
  } catch (e) {
    console.warn('Unable to scan data/plt directory:', e);
  }

  let activeWs: WebSocket | null = null;
  const dispatchEvents = (events: MachineEvent[], target: WebSocket | null = activeWs) => {
    for (const ev of events) {
      if (ev.kind === 'frame') {
        if (target && target.readyState === WebSocket.OPEN) target.send(ev.raw);
      } else {
        if (target && target.readyState === WebSocket.OPEN) target.close(ev.code, ev.reason);
        if (target === activeWs) activeWs = null;
      }
    }
  };

  monitor = new MonitorHub(
    8081,
    machine,
    getHosts,
    (cmd) => {
      switch (cmd.cmd) {
        case 'setSpeed': monitor.setSpeed(cmd.speed); break;
        case 'setProfile': machine.setProfile(cmd.profile); break;
        case 'setForceBusy': machine.forceClientBusy = cmd.enabled; break;
        case 'setStrictUpload': machine.settings.strictUploadValidation = cmd.enabled; break;
        case 'setBiArc': machine.settings.enableBiArc = cmd.enabled; break;
        case 'setQrHost': machine.settings.ipAddress = cmd.host; break;
        case 'disconnect': dispatchEvents(machine.injectDisconnect()); break;
        case 'brownout': dispatchEvents(machine.injectBrownout()); break;
        case 'corruptCrc': machine.corruptNextUpstreamCrc = true; break;
        case 'clearPaper': machine.motion.clearPaper(); break;
        case 'keypad': machine.pressKeypad(cmd.key); break;
        case 'jogXY': machine.jogXY(cmd.dxMm, cmd.dyMm); break;
        case 'penToggle': machine.penToggle(); break;
        case 'clearLog': monitor.clearWire(); break;
        case 'resetPairing': dispatchEvents(machine.resetPairing()); break;
        case 'setDebugTelem': machine.debugTelemEnabled = cmd.enabled; break;
        case 'setCalFaults': machine.setCalFaults(cmd.patch); break;
        case 'resetCalFaults': machine.resetCalFaults(); break;
        case 'pressButton': machine.pressPhysicalButton(cmd.btn); break;
        case 'setCswshVulnerable': monitor.cswshVulnerable = cmd.enabled; break;
        case 'runFile':
          if (!machine.authRequired || machine.isPaired) machine.httpRunFile(cmd.name, machine.activeSecretHex);
          break;
        case 'deleteFile': {
          if (machine.authRequired && !machine.isPaired) break;
          const out = machine.httpDeleteFile(cmd.name, machine.activeSecretHex);
          if (out.deleted) {
            rmSync(path.join(pltDir, cmd.name), { force: true });
            rmSync(path.join(pltDir, cmd.name.slice(0, -4) + '.meta'), { force: true });
          }
          break;
        }
      }
      void monitor.broadcastState();
    }
  );

  const server = http.createServer(async (req, res) => {
    const origin = typeof req.headers.origin === 'string' ? req.headers.origin : undefined;
    if (req.method === 'OPTIONS') {
      const cors = corsHeadersForOrigin(origin);
      res.writeHead(Object.keys(cors).length > 0 ? 204 : 403, cors);
      res.end();
      return;
    }
    const url = new URL(req.url ?? '/', 'http://127.0.0.1');
    const auth = typeof req.headers['x-plotter-auth'] === 'string' ? req.headers['x-plotter-auth'] : undefined;

    if (req.method === 'GET' && url.pathname === '/api/info') {
      const r = machine.httpGetInfo(auth);
      sendJson(res, r.status, r.body, origin);
      return;
    }
    if (req.method === 'GET' && url.pathname === '/api/goto') {
      const r = machine.httpGoto(url.searchParams.get('x'), url.searchParams.get('y'), auth);
      sendJson(res, r.status, r.body, origin);
      return;
    }
    if (req.method === 'GET' && url.pathname === '/api/files') {
      const includeMeta = url.searchParams.get('meta') === '1';
      const r = machine.httpListFiles(auth, includeMeta);
      sendJson(res, r.status, r.body, origin);
      return;
    }
    if (req.method === 'POST' && url.pathname === '/api/files/meta') {
      const body = await readBody(req);
      if (!body) {
        sendJson(res, 400, '{"error":"invalid_meta"}', origin);
        return;
      }
      const name = url.searchParams.get('name');
      const out = machine.httpUploadMeta(name, body, auth);
      if (out.savedMeta && name) writeFileSync(path.join(pltDir, name.slice(0, -4) + '.meta'), out.savedMeta, 'utf8');
      sendJson(res, out.res.status, out.res.body, origin);
      return;
    }
    if (req.method === 'POST' && url.pathname === '/api/files') {
      const body = await readBody(req);
      if (!body) {
        sendJson(res, 400, '{"error":"invalid_upload"}', origin);
        return;
      }
      const name = url.searchParams.get('name');
      const out = machine.httpUploadFile(name, body, auth);
      if (out.saved && name) writeFileSync(path.join(pltDir, name), out.saved);
      sendJson(res, out.res.status, out.res.body, origin);
      return;
    }
    if (req.method === 'DELETE' && url.pathname === '/api/files') {
      const name = url.searchParams.get('name');
      const out = machine.httpDeleteFile(name, auth);
      if (out.deleted && name) {
        rmSync(path.join(pltDir, name), { force: true });
        rmSync(path.join(pltDir, name.slice(0, -4) + '.meta'), { force: true });
      }
      sendJson(res, out.res.status, out.res.body, origin);
      return;
    }
    if (req.method === 'POST' && url.pathname === '/api/files/run') {
      const r = machine.httpRunFile(url.searchParams.get('name'), auth);
      sendJson(res, r.status, r.body, origin);
      return;
    }
    sendJson(res, 404, '{"error":"not_found"}', origin);
  });

  const wss = new WebSocketServer({ server, path: '/ws', maxPayload: 4096 });
  wss.on('connection', (ws) => {
    const prevWs = activeWs;
    const events = machine.onClientConnect();
    const busy = events.some((e) => e.kind === 'close' && e.code === 4001);
    if (busy) {
      dispatchEvents(events, ws);
      return;
    }
    if (prevWs && prevWs !== ws && prevWs.readyState === WebSocket.OPEN) {
      prevWs.close(1001, 'evicted_stale');
    }
    activeWs = ws;
    dispatchEvents(events.filter((e) => e.kind === 'frame'), ws);

    ws.on('message', (data, isBinary) => {
      if (!isBinary) return;
      const buf = Buffer.isBuffer(data) ? new Uint8Array(data.buffer.slice(data.byteOffset, data.byteOffset + data.byteLength)) : new Uint8Array(Buffer.concat(data as Buffer[]));
      dispatchEvents(machine.receiveClientBytes(buf), ws);
    });
    ws.on('close', () => {
      if (activeWs === ws) {
        activeWs = null;
        machine.onClientDisconnect();
      }
    });
  });

  server.listen(8080, '0.0.0.0', () => {
    console.log(`ESP32-S3 Simulator v2 endpoint: ws://${initialIp}:8080/ws`);
    console.log('Android Emulator endpoint:      ws://10.0.2.2:8080/ws');
    console.log('Monitor WS:                     ws://127.0.0.1:8081');
    console.log('React Dashboard:                http://localhost:5173');
  });

  let tickCount = 0;
  setInterval(() => {
    const events = machine.advanceMs(50 * monitor.getSpeed(), 50);
    dispatchEvents(events);
    tickCount++;
    if (tickCount % 2 === 0) void monitor.broadcastState();
  }, 50);
}