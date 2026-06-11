import { ChangeEvent, useEffect, useMemo, useRef, useState } from "react";
import {
  ChevronsLeft,
  ChevronsRight,
  FastForward,
  FileJson,
  Pause,
  Play,
  Rewind,
  SkipBack,
  SkipForward,
} from "lucide-react";
import { Broadcast3DView } from "../broadcast/Broadcast3DView";
import { MapView } from "../map/MapView";
import { EventPanel } from "../panels/EventPanel";
import { FrameInspector } from "../panels/FrameInspector";
import { TeamStatusPanel } from "../panels/TeamStatusPanel";
import { TimelineControls } from "../panels/TimelineControls";
import { parseMapText, normalizeReplay, type NormalizedReplay, type ReplayMapConfig } from "../replay/ReplayNormalizer";
import { parseReplayText } from "../replay/ReplayLoader";
import { buildReplayIndex } from "../replay/ReplayIndexer";
import type { PlaybackSpeed } from "./playbackStore";

type LoadedFiles = {
  mapName?: string;
  replyName?: string;
};

type ViewMode = "3d" | "2d";

async function readFileText(file: File): Promise<string> {
  return file.text();
}

export function ReplayViewerApp() {
  const [mapConfig, setMapConfig] = useState<ReplayMapConfig | undefined>();
  const [loadedFiles, setLoadedFiles] = useState<LoadedFiles>({});
  const [replay, setReplay] = useState<NormalizedReplay | undefined>();
  const [error, setError] = useState<string | undefined>();
  const [currentFrameIndex, setCurrentFrameIndex] = useState(0);
  const [playing, setPlaying] = useState(false);
  const [speed, setSpeed] = useState<PlaybackSpeed>(1);
  const [viewMode, setViewMode] = useState<ViewMode>("3d");
  const [selectedObject, setSelectedObject] = useState<{ type: string; id: string } | undefined>();
  const intervalRef = useRef<number | undefined>(undefined);

  const currentFrame = replay?.frames[currentFrameIndex];
  const previousFrame = currentFrameIndex > 0 ? replay?.frames[currentFrameIndex - 1] : undefined;
  const replayIndex = useMemo(() => (replay ? buildReplayIndex(replay.frames) : undefined), [replay]);

  useEffect(() => {
    window.clearInterval(intervalRef.current);
    if (!playing || !replay) {
      return;
    }
    intervalRef.current = window.setInterval(() => {
      setCurrentFrameIndex((value) => {
        if (value >= replay.frames.length - 1) {
          setPlaying(false);
          return value;
        }
        return value + 1;
      });
    }, 1000 / speed);

    return () => window.clearInterval(intervalRef.current);
  }, [playing, replay, speed]);

  const loadMap = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    if (!file) {
      return;
    }
    try {
      const nextMap = parseMapText(await readFileText(file));
      setMapConfig(nextMap);
      setLoadedFiles((value) => ({ ...value, mapName: file.name }));
      setError(undefined);
      if (replay) {
        setReplay(normalizeReplay(replay, nextMap));
      }
    } catch (loadError) {
      setError(loadError instanceof Error ? loadError.message : "地图文件加载失败。");
    }
  };

  const loadReply = async (event: ChangeEvent<HTMLInputElement>) => {
    const file = event.target.files?.[0];
    if (!file) {
      return;
    }
    try {
      const parsed = parseReplayText(await readFileText(file));
      setReplay(normalizeReplay(parsed, mapConfig));
      setLoadedFiles((value) => ({ ...value, replyName: file.name }));
      setCurrentFrameIndex(0);
      setPlaying(false);
      setError(undefined);
    } catch (loadError) {
      setError(loadError instanceof Error ? loadError.message : "Reply 文件加载失败。");
    }
  };

  const loadRepoSample = async () => {
    try {
      const sampleReplyUrl = new URL("../../../../reply_full_coverage_unity_v2.txt", import.meta.url).href;
      const replyResponse = await fetch(sampleReplyUrl);
      if (!replyResponse.ok) {
        throw new Error("内置样例文件读取失败。");
      }
      const parsed = parseReplayText(await replyResponse.text());
      setMapConfig(undefined);
      setReplay(normalizeReplay(parsed));
      setLoadedFiles({
        mapName: "来自 reply start",
        replyName: "reply_full_coverage_unity_v2.txt",
      });
      setCurrentFrameIndex(0);
      setPlaying(false);
      setError(undefined);
    } catch (loadError) {
      setError(loadError instanceof Error ? loadError.message : "内置样例加载失败。");
    }
  };

  const seekFrame = (index: number) => {
    if (!replay) {
      return;
    }
    setCurrentFrameIndex(Math.max(0, Math.min(replay.frames.length - 1, index)));
  };

  const seekEvent = (eventId: string) => {
    const frameIndex = replayIndex?.eventToFrame.get(eventId);
    if (typeof frameIndex === "number") {
      setCurrentFrameIndex(frameIndex);
      setSelectedObject({ type: "event", id: eventId });
    }
  };

  const frameCount = replay?.frames.length ?? 0;
  const currentRound = currentFrame?.type === "round" ? currentFrame.round : 0;

  return (
    <main className="app-shell">
      <header className="top-bar">
        <div>
          <h1>Lychee Replay Viewer</h1>
          <p>{replay ? `${replay.start.matchId ?? "未命名比赛"} · ${frameCount} 帧` : "选择 reply 即可复盘，地图 JSON 只是可选补全"}</p>
        </div>
        <div className="view-mode-toggle" aria-label="Replay view mode">
          <button className={viewMode === "3d" ? "active" : ""} onClick={() => setViewMode("3d")} type="button">
            3D Broadcast
          </button>
          <button className={viewMode === "2d" ? "active" : ""} onClick={() => setViewMode("2d")} type="button">
            2D Tactics
          </button>
        </div>
        <div className="file-actions">
          <button className="sample-button" onClick={loadRepoSample} type="button">
            内置样例
          </button>
          <label className="file-button primary-file">
            <FileJson size={16} />
            <span>{loadedFiles.replyName ?? "Reply JSONL"}</span>
            <input accept=".txt,.jsonl,application/json" type="file" onChange={loadReply} />
          </label>
          <label className="file-button">
            <FileJson size={16} />
            <span>{loadedFiles.mapName ?? "可选地图 JSON"}</span>
            <input accept=".json,application/json" type="file" onChange={loadMap} />
          </label>
        </div>
      </header>

      {error && <div className="error-banner">{error}</div>}

      <section className="workbench">
        <TeamStatusPanel frame={currentFrame} start={replay?.start} />
        {viewMode === "3d" ? (
          <Broadcast3DView
            frame={currentFrame}
            mapConfig={replay?.mapConfig ?? mapConfig}
            previousFrame={previousFrame}
            start={replay?.start}
          />
        ) : (
          <MapView
            frame={currentFrame}
            mapConfig={replay?.mapConfig ?? mapConfig}
            selectedObject={selectedObject}
            onSelectObject={setSelectedObject}
          />
        )}
        <aside className="right-rail">
          <EventPanel frames={replay?.frames ?? []} currentFrameIndex={currentFrameIndex} onSeekEvent={seekEvent} />
          <FrameInspector frame={currentFrame} previousFrame={previousFrame} selectedObject={selectedObject} />
        </aside>
      </section>

      <TimelineControls
        currentFrameIndex={currentFrameIndex}
        frameCount={frameCount}
        currentRound={currentRound}
        playing={playing}
        speed={speed}
        onSeek={seekFrame}
        onSpeedChange={setSpeed}
        controls={[
          { label: "第一帧", icon: <ChevronsLeft size={18} />, action: () => seekFrame(0) },
          { label: "后退十帧", icon: <Rewind size={18} />, action: () => seekFrame(currentFrameIndex - 10) },
          { label: "后退一帧", icon: <SkipBack size={18} />, action: () => seekFrame(currentFrameIndex - 1) },
          {
            label: playing ? "暂停" : "播放",
            icon: playing ? <Pause size={20} /> : <Play size={20} />,
            primary: true,
            action: () => setPlaying((value) => !value),
          },
          { label: "前进一帧", icon: <SkipForward size={18} />, action: () => seekFrame(currentFrameIndex + 1) },
          { label: "前进十帧", icon: <FastForward size={18} />, action: () => seekFrame(currentFrameIndex + 10) },
          { label: "最后一帧", icon: <ChevronsRight size={18} />, action: () => seekFrame(frameCount - 1) },
        ]}
      />
    </main>
  );
}
