import React, { useCallback, useEffect, useRef, useState } from 'react';
import ReactDOM from 'react-dom/client';
import type { MonitorCommand } from './types';
import { BedCanvas } from './components/BedCanvas';
import { FaultPanel } from './components/FaultPanel';
import { StoragePanel } from './components/StoragePanel';
import { VirtualTft } from './components/VirtualTft';
import { WireInspector } from './components/WireInspector';
import { WorkflowBar } from './components/WorkflowBar';
import { Plotter3DCanvas } from './components/plotter3d/Plotter3DCanvas';
import { useMonitorSocket } from './hooks/useMonitorSocket';
import './styles.css';

function App() {
  const { connected, snapshot, strokes, backlash, wireLog, send } = useMonitorSocket();
  const [viewMode, setViewMode] = useState<'3d' | '2d'>('3d');
  const [theme, setTheme] = useState<'dark' | 'light'>(() =>
    window.localStorage.getItem('atelier_theme') === 'light' ? 'light' : 'dark'
  );

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    window.localStorage.setItem('atelier_theme', theme);
  }, [theme]);

  const [keypadPulse, setKeypadPulse] = useState<{ key: string; seq: number } | null>(null);
  const keypadSeqRef = useRef(0);
  const handlePanelCommand = useCallback((cmd: MonitorCommand) => {
    if (cmd.cmd === 'keypad') {
      keypadSeqRef.current += 1;
      setKeypadPulse({ key: cmd.key, seq: keypadSeqRef.current });
    }
    send(cmd);
  }, [send]);
  const handleClearPaper = useCallback(() => send({ cmd: 'clearPaper' }), [send]);
  const handleJogXY = useCallback((dxMm: number, dyMm: number) => send({ cmd: 'jogXY', dxMm, dyMm }), [send]);
  const handlePenToggle = useCallback(() => send({ cmd: 'penToggle' }), [send]);

  if (!snapshot) {
    return (
      <div className="app">
        <div className="card row" style={{ gap: 12 }}><img src="/logo-loader.svg" alt="Loading" width={48} height={48} /><span>Connecting to simulator monitor (ws://127.0.0.1:8081)...</span></div>
      </div>
    );
  }

  return (
    <div className="app">
      <div className="topbar">
        <div className="title">
          <img src="/logo-mark.svg" alt="CNC-Plotter-2d-IOT" width={26} height={26} style={{ borderRadius: 7, display: 'block' }} />
          ESP32-S3 Simulator &amp; Monitor
          <span className={`pill${connected ? ' ok' : ' err'}`}>{connected ? 'HUB OK' : 'HUB OFF'}</span>
          <span className={`pill${snapshot.connected ? ' ok' : ' warn'}`}>{snapshot.connected ? 'CLIENT LIVE' : 'NO CLIENT'}</span>
        </div>
        <div className="row">
          <div className="mono" style={{ color: 'var(--muted)' }}>
            Phone: ws://{snapshot.ip}:{snapshot.port}/ws
          </div>
          <div className="row" role="group" aria-label="View mode">
            <button
              type="button"
              className={`btn${viewMode === '2d' ? ' active' : ''}`}
              onClick={() => setViewMode('2d')}
            >
              2D
            </button>
            <button
              type="button"
              className={`btn${viewMode === '3d' ? ' active' : ''}`}
              onClick={() => setViewMode('3d')}
            >
              3D
            </button>
          </div>
          <button
            type="button"
            className="btn"
            onClick={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}
          >
            {theme === 'dark' ? 'Light C1' : 'Dark C1'}
          </button>
        </div>
      </div>
      <WorkflowBar stage={snapshot.stage} />
      {viewMode === '3d' ? (
        <>
          <Plotter3DCanvas
            snap={snapshot}
            strokes={strokes}
            backlash={backlash}
            isDark={theme === 'dark'}
            onClear={handleClearPaper}
            onCommand={send}
            onManualJogXY={handleJogXY}
            onPenToggle={handlePenToggle}
            keypadPulse={keypadPulse}
          />
          <div className="sim-3d-panels">
            <VirtualTft snap={snapshot} send={handlePanelCommand} />
            <div className="side-col">
              <FaultPanel snap={snapshot} send={send} />
              <StoragePanel snap={snapshot} send={send} />
            </div>
            <div className="side-col side-col-wire">
              <WireInspector entries={wireLog} onClear={() => send({ cmd: 'clearLog' })} />
            </div>
          </div>
        </>
      ) : (
        <div className="grid">
          <BedCanvas snap={snapshot} strokes={strokes} backlash={backlash} isDark={theme === 'dark'} onClear={handleClearPaper} />
          <div className="side-col">
            <VirtualTft snap={snapshot} send={send} />
            <FaultPanel snap={snapshot} send={send} />
          </div>
          <div className="side-col side-col-wire">
            <WireInspector entries={wireLog} onClear={() => send({ cmd: 'clearLog' })} />
            <StoragePanel snap={snapshot} send={send} />
          </div>
        </div>
      )}
    </div>
  );
}

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);