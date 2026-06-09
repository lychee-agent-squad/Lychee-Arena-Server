import { summarizeFrameChanges } from "../replay/replayDiff";
import type { ReplayFrame } from "../replay/replayTypes";

type FrameInspectorProps = {
  frame?: ReplayFrame;
  previousFrame?: ReplayFrame;
  selectedObject?: { type: string; id: string };
};

function frameLabel(frame?: ReplayFrame): string {
  if (!frame) {
    return "未加载";
  }
  if (frame.type === "round") {
    return `Round ${frame.round ?? "-"}`;
  }
  return frame.type;
}

export function FrameInspector({ frame, previousFrame, selectedObject }: FrameInspectorProps) {
  const changes = frame ? summarizeFrameChanges(previousFrame, frame) : [];
  return (
    <section className="inspector-panel">
      <div className="panel-heading">
        <h2>帧详情</h2>
        <span>{frameLabel(frame)}</span>
      </div>
      <div className="inspector-block">
        <h3>选择</h3>
        <p>{selectedObject ? `${selectedObject.type}: ${selectedObject.id}` : "未选择对象"}</p>
      </div>
      <div className="inspector-block">
        <h3>变化</h3>
        {changes.length === 0 ? (
          <p className="muted">无摘要</p>
        ) : (
          <ul>
            {changes.map((change) => (
              <li key={change}>{change}</li>
            ))}
          </ul>
        )}
      </div>
      <pre className="json-preview">{frame ? JSON.stringify(frame, null, 2).slice(0, 2400) : "{}"}</pre>
    </section>
  );
}
