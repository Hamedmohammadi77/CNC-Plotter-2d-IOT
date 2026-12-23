const STAGES = ['DISCONNECTED', 'CONNECTED', 'PAIRING', 'AUTH', 'READY', 'STREAMING', 'PAUSED', 'CALIBRATING', 'COMPLETE', 'ESTOP', 'FAULT'];

export function WorkflowBar({ stage }: { stage: string }) {
  return (
    <div className="stage-bar">
      {STAGES.map((s) => {
        const active = s === stage;
        const isErr = active && (s === 'ESTOP' || s === 'FAULT');
        return (
          <div key={s} className={`stage${active ? (isErr ? ' err' : ' on') : ''}`}>
            {s}
          </div>
        );
      })}
    </div>
  );
}