import { useMemo, useState } from "react";
import { EVENT_FILTERS, presentEvent, type EventCategory } from "../replay/eventPresentation";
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

export function EventPanel({ frames, currentFrameIndex, onSeekEvent }: EventPanelProps) {
  const [category, setCategory] = useState<EventCategory>("ALL");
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
  const filteredEvents = category === "ALL" ? events : events.filter(({ message }) => presentEvent(message).category === category);
  const currentEvents = filteredEvents.filter((row) => row.frameIndex === currentFrameIndex);
  const historyEvents = filteredEvents.filter((row) => row.frameIndex !== currentFrameIndex).slice(-220).reverse();

  const renderEventRow = ({ frameIndex, round, message }: EventRow, index: number, prefix: string) => {
    const presented = presentEvent(message);
    const eventId = presented.eventId || `${frameIndex}-${index}`;
    const categoryName = presented.category.toLowerCase();
    return (
      <button
        className={`event-row ${categoryName} ${presented.mood} intensity-${presented.intensity} ${frameIndex === currentFrameIndex ? "active" : ""}`}
        key={`${prefix}-${eventId}-${index}`}
        onClick={() => onSeekEvent(eventId)}
        type="button"
      >
        <span className={`event-glyph ${presented.glyph}`} aria-hidden="true">
          {presented.glyph.slice(0, 1).toUpperCase()}
        </span>
        <span className="event-round">R{round ?? "-"}</span>
        <strong>{presented.title}</strong>
        <small>{presented.callout || presented.detail || eventId}</small>
        <span className="event-intensity" aria-hidden="true">
          {Array.from({ length: 5 }).map((_, heatIndex) => (
            <i className={heatIndex < presented.intensity ? "hot" : ""} key={heatIndex} />
          ))}
        </span>
      </button>
    );
  };

  return (
    <section className="event-panel">
      <div className="panel-heading">
        <h2>战报</h2>
        <span>{filteredEvents.length}/{events.length}</span>
      </div>
      <div className="event-filters">
        {EVENT_FILTERS.map(([key, label]) => (
          <button className={category === key ? "event-filter active" : "event-filter"} key={key} onClick={() => setCategory(key)} type="button">
            {label}
          </button>
        ))}
      </div>
      <div className="event-list">
        {filteredEvents.length === 0 && <p className="muted">暂无事件</p>}
        {currentEvents.length > 0 && (
          <>
            <div className="event-section-title">本帧反馈</div>
            {currentEvents.map((row, index) => renderEventRow(row, index, "current"))}
            <div className="event-section-title">最近战报</div>
          </>
        )}
        {historyEvents.map((row, index) => renderEventRow(row, index, "history"))}
      </div>
    </section>
  );
}
