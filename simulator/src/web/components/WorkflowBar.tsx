const STAGES = ['DISCONNECTED', 'CONNECTED', 'AUTH', 'READY', 'STREAMING', 'PAUSED', 'COMPLETE', 'ESTOP', 'FAULT'];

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