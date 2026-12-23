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
import type { St7735PageId } from './components/plotter3d/display';
import { useMonitorSocket } from './hooks/useMonitorSocket';
import { PipelinePage } from './pages/PipelinePage';
import { SecurityLabPage } from './pages/SecurityLabPage';
import { IrLabPage } from './pages/IrLabPage';
import { CircuitsLabPage } from './pages/CircuitsLabPage';
import './styles.css';

type SimPage = 'twin' | 'pipeline' | 'security' | 'ir' | 'circuits';

const PAGES: Array<{ id: SimPage; label: string }> = [
  { id: 'twin', label: '1. 3D Twin (Live)' },
  { id: 'pipeline', label: '2. Pipeline Story' },
  { id: 'security', label: '3. Security Lab' },
  { id: 'ir', label: '4. IR Lab' },
  { id: 'circuits', label: '5. Circuits Lab' },
];

function App() {
  const { connected, snapshot, strokes, backlash, wireLog, send } = useMonitorSocket();
  const [page, setPage] = useState<SimPage>('twin');
  const [viewMode, setViewMode] = useState<'3d' | '2d'>('3d');
  const [tftPage, setTftPage] = useState<St7735PageId>(0);
  const handleTftPageChange = useCallback((p: St7735PageId) => {
    setTftPage(p);
    setMenuCursor(0);
  }, []);
  const [joyMode, setJoyMode] = useState<'JOG' | 'MENU'>('JOG');
  const [menuCursor, setMenuCursor] = useState(0);
  const [jogStepMm, setJogStepMm] = useState(1);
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
        <div className="card row" style={{ gap: 12 }}>
          <img src="/logo-loader.svg" alt="Loading" width={48} height={48} />
          <span>Connecting to simulator monitor (ws://127.0.0.1:8081)...</span>
        </div>
      </div>
    );
  }

  return (
    <div className="app">
      <div className="topbar">
        <div className="title">
          <img src="/logo-mark.svg" alt="CNC-Plotter-2d-IOT" width={26} height={26} style={{ borderRadius: 7, display: 'block' }} />
          ESP32-S3 Simulator v2
          <span className={`pill${connected ? ' ok' : ' err'}`}>{connected ? 'HUB OK' : 'HUB OFF'}</span>
          <span className={`pill${snapshot.connected ? ' ok' : ' warn'}`}>{snapshot.connected ? 'CLIENT LIVE' : 'NO CLIENT'}</span>
        </div>

        <div className="row" role="tablist" aria-label="Simulator pages">
          {PAGES.map((p) => (
            <button key={p.id} type="button" className={`btn${page === p.id ? ' active' : ''}`} onClick={() => setPage(p.id)}>
              {p.label}
            </button>
          ))}
        </div>

        <div className="row">
          <div className="mono" style={{ color: 'var(--muted)' }}>ws://{snapshot.ip}:{snapshot.port}/ws</div>
          {page === 'twin' && (
            <div className="row" role="group" aria-label="View mode">
              <button type="button" className={`btn${viewMode === '2d' ? ' active' : ''}`} onClick={() => setViewMode('2d')}>2D</button>
              <button type="button" className={`btn${viewMode === '3d' ? ' active' : ''}`} onClick={() => setViewMode('3d')}>3D</button>
            </div>
          )}
          <button type="button" className="btn" onClick={() => setTheme((prev) => (prev === 'dark' ? 'light' : 'dark'))}>
            {theme === 'dark' ? 'Light C1' : 'Dark C1'}
          </button>
        </div>
      </div>

      {page === 'twin' && (
        <>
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
                tftPage={tftPage}
                onTftPageChange={handleTftPageChange}
                joyMode={joyMode}
                onJoyModeChange={setJoyMode}
                menuCursor={menuCursor}
                onMenuCursorChange={setMenuCursor}
                jogStepMm={jogStepMm}
                onJogStepChange={setJogStepMm}
                pulseSeq={wireLog[wireLog.length - 1]?.id ?? 0}
                lastWireDir={wireLog[wireLog.length - 1]?.dir}
              />
              <div className="sim-3d-panels">
                <VirtualTft
                  snap={snapshot}
                  send={handlePanelCommand}
                  tftPage={tftPage}
                  onTftPageChange={handleTftPageChange}
                  joyMode={joyMode}
                  onJoyModeChange={setJoyMode}
                  menuCursor={menuCursor}
                  onMenuCursorChange={setMenuCursor}
                  jogStepMm={jogStepMm}
                />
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
                <VirtualTft
                  snap={snapshot}
                  send={handlePanelCommand}
                  tftPage={tftPage}
                  onTftPageChange={handleTftPageChange}
                  joyMode={joyMode}
                  onJoyModeChange={setJoyMode}
                  menuCursor={menuCursor}
                  onMenuCursorChange={setMenuCursor}
                  jogStepMm={jogStepMm}
                />
                <FaultPanel snap={snapshot} send={send} />
              </div>
              <div className="side-col side-col-wire">
                <WireInspector entries={wireLog} onClear={() => send({ cmd: 'clearLog' })} />
                <StoragePanel snap={snapshot} send={send} />
              </div>
            </div>
          )}
        </>
      )}

      {page === 'pipeline' && <PipelinePage snap={snapshot} strokes={strokes} wireLog={wireLog} isDark={theme === 'dark'} />}
      {page === 'security' && <SecurityLabPage snap={snapshot} wireLog={wireLog} send={send} />}
      {page === 'ir' && <IrLabPage isDark={theme === 'dark'} />}
      {page === 'circuits' && <CircuitsLabPage snap={snapshot} isDark={theme === 'dark'} />}
    </div>
  );
}

ReactDOM.createRoot(document.getElementById('root')!).render(
  <React.StrictMode>
    <App />
  </React.StrictMode>
);