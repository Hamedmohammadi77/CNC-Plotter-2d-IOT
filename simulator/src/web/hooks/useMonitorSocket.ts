import { useCallback, useEffect, useRef, useState } from 'react';
import type { BacklashMarker, MonitorCommand, MonitorSnapshot, StrokeRecord, WireLogEntry } from '../types';

export function useMonitorSocket() {
  const [connected, setConnected] = useState(false);
  const [snapshot, setSnapshot] = useState<MonitorSnapshot | null>(null);
  const [strokes, setStrokes] = useState<StrokeRecord[]>([]);
  const [backlash, setBacklash] = useState<BacklashMarker[]>([]);
  const [wireLog, setWireLog] = useState<WireLogEntry[]>([]);
  const wsRef = useRef<WebSocket | null>(null);

  useEffect(() => {
    let alive = true;
    let timer: number | undefined;
    const connect = () => {
      if (!alive) return;
      const ws = new WebSocket('ws://127.0.0.1:8081');
      wsRef.current = ws;
      ws.onopen = () => setConnected(true);
      ws.onmessage = (ev) => {
        let msg: { type?: string; data?: any; mode?: string; backlash?: BacklashMarker[] };
        try {
          msg = JSON.parse(String(ev.data));
        } catch {
          return;
        }
        if (msg.type === 'snapshot') setSnapshot(msg.data);
        else if (msg.type === 'wire') setWireLog((prev) => [...prev.slice(-249), msg.data]);
        else if (msg.type === 'wire_batch') setWireLog(msg.data);
        else if (msg.type === 'strokes') {
          const bl = msg.backlash ?? [];
          if (msg.mode === 'full') {
            setStrokes(msg.data);
            setBacklash(bl);
          } else {
            if (msg.data.length > 0) setStrokes((p) => [...p, ...msg.data].slice(-20000));
            if (bl.length > 0) setBacklash((p) => [...p, ...bl].slice(-1000));
          }
        }
      };
      ws.onclose = () => {
        setConnected(false);
        if (alive) timer = window.setTimeout(connect, 1500);
      };
    };
    connect();
    return () => {
      alive = false;
      if (timer) clearTimeout(timer);
      wsRef.current?.close();
    };
  }, []);

  const send = useCallback((cmd: MonitorCommand) => {
    if (wsRef.current?.readyState === WebSocket.OPEN) {
      wsRef.current.send(JSON.stringify(cmd));
    }
  }, []);

  return { connected, snapshot, strokes, backlash, wireLog, send };
}