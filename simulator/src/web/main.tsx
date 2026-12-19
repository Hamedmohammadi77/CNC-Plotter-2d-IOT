import React from 'react';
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
          ESP32-S3 Simulator & Monitor
          <span className={`pill${connected ? ' ok' : ' err'}`}>{connected ? 'HUB OK' : 'HUB OFF'}</span>
          <span className={`pill${snapshot.connected ? ' ok' : ' warn'}`}>{snapshot.connected ? 'CLIENT LIVE' : 'NO CLIENT'}</span>
        </div>
        <div className="mono" style={{ color: '#94a3b8' }}>
          Phone: ws://{snapshot.ip}:{snapshot.port}/ws | Emulator: ws://10.0.2.2:{snapshot.port}/ws
        </div>
      </div>
      <WorkflowBar stage={snapshot.stage} />
      <div className="grid">
        <BedCanvas snap={snapshot} strokes={strokes} backlash={backlash} onClear={() => send({ cmd: 'clearPaper' })} />
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
          <VirtualTft snap={snapshot} send={send} />
          <FaultPanel snap={snapshot} send={send} />
        </div>
        <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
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