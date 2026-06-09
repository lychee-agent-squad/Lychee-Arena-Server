import type { ReactNode } from "react";
import type { PlaybackSpeed } from "../app/playbackStore";

type ControlAction = {
  label: string;
  icon: ReactNode;
  primary?: boolean;
  action: () => void;
};

type TimelineControlsProps = {
  currentFrameIndex: number;
  frameCount: number;
  currentRound?: number;
  playing: boolean;
  speed: PlaybackSpeed;
  controls: ControlAction[];
  onSeek: (frameIndex: number) => void;
  onSpeedChange: (speed: PlaybackSpeed) => void;
};

const SPEEDS: PlaybackSpeed[] = [0.5, 1, 2, 4, 8];

export function TimelineControls({
  currentFrameIndex,
  frameCount,
  currentRound,
  playing,
  speed,
  controls,
  onSeek,
  onSpeedChange,
}: TimelineControlsProps) {
  const maxIndex = Math.max(0, frameCount - 1);
  return (
    <footer className="timeline-bar">
      <div className="transport-controls">
        {controls.map((control) => (
          <button
            className={control.primary ? "icon-button primary" : "icon-button"}
            disabled={frameCount === 0}
            key={control.label}
            onClick={control.action}
            title={control.label}
            type="button"
          >
            {control.icon}
          </button>
        ))}
      </div>

      <div className="timeline-main">
        <div className="timeline-meta">
          <span>Frame {frameCount === 0 ? 0 : currentFrameIndex + 1} / {frameCount}</span>
          <span>Round {currentRound ?? "-"}</span>
          <span>{playing ? "播放中" : "暂停"}</span>
        </div>
        <input
          aria-label="时间轴"
          disabled={frameCount === 0}
          max={maxIndex}
          min={0}
          onChange={(event) => onSeek(Number(event.target.value))}
          type="range"
          value={Math.min(currentFrameIndex, maxIndex)}
        />
      </div>

      <div className="speed-controls">
        {SPEEDS.map((nextSpeed) => (
          <button
            className={nextSpeed === speed ? "speed-button active" : "speed-button"}
            disabled={frameCount === 0}
            key={nextSpeed}
            onClick={() => onSpeedChange(nextSpeed)}
            type="button"
          >
            {nextSpeed}x
          </button>
        ))}
      </div>
    </footer>
  );
}
