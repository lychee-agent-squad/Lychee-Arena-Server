import { useMemo } from "react";
import type { ReplayFrame, ReplayMessage } from "../replay/replayTypes";

type EventPanelProps = {
  frames: ReplayFrame[];
  currentFrameIndex: number;
  onSeekEvent: (eventId: string) => void;
};

type EventRow = {
  frameIndex: number;
  round?: number;
  message: ReplayMessage;
};

function eventTitle(message: ReplayMessage): string {
  return message.type ?? message.eventId ?? message.id ?? "EVENT";
}

export function EventPanel({ frames, currentFrameIndex, onSeekEvent }: EventPanelProps) {
  const events = useMemo<EventRow[]>(() => {
    const rows: EventRow[] = [];
    frames.forEach((frame, frameIndex) => {
      if (frame.type !== "round") {
        return;
      }
      (frame.messages ?? frame.events ?? []).forEach((message) => rows.push({ frameIndex, round: frame.round, message }));
    });
    return rows;
  }, [frames]);

  return (
    <section className="event-panel">
      <div className="panel-heading">
        <h2>事件流</h2>
        <span>{events.length}</span>
      </div>
      <div className="event-list">
        {events.length === 0 && <p className="muted">暂无事件</p>}
        {events.slice(-220).map(({ frameIndex, round, message }, index) => {
          const eventId = message.eventId ?? message.id ?? `${frameIndex}-${index}`;
          return (
            <button
              className={`event-row ${frameIndex === currentFrameIndex ? "active" : ""}`}
              key={eventId}
              onClick={() => onSeekEvent(eventId)}
              type="button"
            >
              <span>R{round ?? "-"}</span>
              <strong>{eventTitle(message)}</strong>
              <small>{eventId}</small>
            </button>
          );
        })}
      </div>
    </section>
  );
}
