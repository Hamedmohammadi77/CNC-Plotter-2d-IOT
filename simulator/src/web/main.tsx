import React, { useEffect, useState } from 'react';
import ReactDOM from 'react-dom/client';
import { BedCanvas } from './components/BedCanvas';
import { FaultPanel } from './components/FaultPanel';
import { StoragePanel } from './components/StoragePanel';
import { VirtualTft } from './components/VirtualTft';
import { WireInspector } from './components/WireInspector';
import { WorkflowBar } from './components/WorkflowBar';
import { useMonitorSocket } from './hooks/useMonitorSocket';
import './styles.css';

function App() {
  const { connected, snapshot, strokes, backlash, wireLog, send } = useMonitorSocket();
  const [theme, setTheme] = useState<'dark' | 'light'>(() =>
    window.localStorage.getItem('atelier_theme') === 'light' ? 'light' : 'dark'
  );

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', theme);
    window.localStorage.setItem('atelier_theme', theme);
  }, [theme]);

  if (!snapshot) {
    return (
      <div className="app">
        <div className="card">Connecting to simulator monitor (ws://127.0.0.1:8081)...</div>
      </div>
    );
  }

  return (
    <div className="app">
      <div className="topbar">
        <div className="title">
          ESP32-S3 Simulator &amp; Monitor
          <span className={`pill${connected ? ' ok' : ' err'}`}>{connected ? 'HUB OK' : 'HUB OFF'}</span>
          <span className={`pill${snapshot.connected ? ' ok' : ' warn'}`}>{snapshot.connected ? 'CLIENT LIVE' : 'NO CLIENT'}</span>
        </div>
        <div className="row">
          <div className="mono" style={{ color: 'var(--muted)' }}>
            Phone: ws://{snapshot.ip}:{snapshot.port}/ws
          </div>
          <button
            className="btn"
            onClick={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}
          >
            {theme === 'dark' ? 'Light C1' : 'Dark C1'}
          </button>
        </div>
      </div>
      <WorkflowBar stage={snapshot.stage} />
      <div className="grid">
        <BedCanvas snap={snapshot} strokes={strokes} backlash={backlash} isDark={theme === 'dark'} onClear={() => send({ cmd: 'clearPaper' })} />
        <div className="side-col">
          <VirtualTft snap={snapshot} send={send} />
          <FaultPanel snap={snapshot} send={send} />
        </div>
        <div className="side-col side-col-wire">
          <WireInspector entries={wireLog} onClear={() => send({ cmd: 'clearLog' })} />
          <StoragePanel snap={snapshot} send={send} />
        </div>
      </div>
    </div>
  );
}

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);