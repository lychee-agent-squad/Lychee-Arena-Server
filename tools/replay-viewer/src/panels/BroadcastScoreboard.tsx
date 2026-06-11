import { latestDramaticEvent } from "../replay/eventPresentation";
import type { ReplayFrame, ReplayPlayer, ReplayStartFrame } from "../replay/replayTypes";

type BroadcastScoreboardProps = {
  frame?: ReplayFrame;
  start?: ReplayStartFrame;
  frameCount: number;
  currentFrameIndex: number;
  playing: boolean;
};

type TeamSnapshot = {
  camp: "RED" | "BLUE";
  name: string;
  score: number;
  freshness?: number;
  node?: string;
  state?: string;
  delivered?: boolean;
};

function campLabel(camp: unknown, fallback: "RED" | "BLUE"): "RED" | "BLUE" {
  if (camp === 1 || camp === "1" || camp === "BLUE") {
    return "BLUE";
  }
  if (camp === 0 || camp === "0" || camp === "RED") {
    return "RED";
  }
  return fallback;
}

function playersForFrame(frame?: ReplayFrame, start?: ReplayStartFrame): ReplayPlayer[] {
  if (frame?.type === "round" || frame?.type === "start") {
    return frame.players ?? start?.players ?? [];
  }
  if (frame?.type === "over") {
    return frame.players ?? start?.players ?? [];
  }
  return start?.players ?? [];
}

function scoreFor(player: ReplayPlayer, frame?: ReplayFrame): number {
  if (typeof player.score === "number") {
    return player.score;
  }
  if (typeof player.totalScore === "number") {
    return player.totalScore;
  }
  if (player.scoreDetail && typeof player.scoreDetail.total === "number") {
    return player.scoreDetail.total;
  }
  if (frame?.type === "round" && frame.scores) {
    const camp = campLabel(player.camp, "RED");
    return frame.scores[camp] ?? frame.scores[String(player.camp ?? "")] ?? 0;
  }
  return 0;
}

function snapshotFor(camp: "RED" | "BLUE", players: ReplayPlayer[], frame?: ReplayFrame): TeamSnapshot {
  const player = players.find((value, index) => campLabel(value.camp, index === 0 ? "RED" : "BLUE") === camp);
  return {
    camp,
    name: player?.name ?? camp,
    score: player ? scoreFor(player, frame) : 0,
    freshness: typeof player?.freshness === "number" ? player.freshness : undefined,
    node: player?.currentNodeId,
    state: player?.delivered ? "DELIVERED" : player?.state,
    delivered: player?.delivered,
  };
}

function freshnessText(value?: number): string {
  return typeof value === "number" ? value.toFixed(1) : "-";
}

function paceLabel(frame?: ReplayFrame, playing?: boolean): string {
  if (frame?.type === "round" && frame.phase) {
    return String(frame.phase);
  }
  return playing ? "LIVE PLAYBACK" : "PAUSED";
}

export function BroadcastScoreboard({ frame, start, frameCount, currentFrameIndex, playing }: BroadcastScoreboardProps) {
  const players = playersForFrame(frame, start);
  const red = snapshotFor("RED", players, frame);
  const blue = snapshotFor("BLUE", players, frame);
  const diff = red.score - blue.score;
  const leader = diff === 0 ? "双方持平" : diff > 0 ? `红方领先 ${Math.abs(diff)}` : `蓝方领先 ${Math.abs(diff)}`;
  const event = latestDramaticEvent(frame?.type === "round" ? frame.messages ?? frame.events ?? [] : []);
  const roundLabel = frame?.type === "round" ? `ROUND ${frame.round ?? "-"}` : String(frame?.type ?? "等待开赛").toUpperCase();
  const progress = frameCount <= 1 ? 0 : Math.round((currentFrameIndex / Math.max(1, frameCount - 1)) * 100);

  return (
    <section className={`broadcast-scoreboard intensity-${event?.intensity ?? 1}`}>
      <article className="broadcast-team red">
        <span className="team-kicker">RED</span>
        <strong>{red.score}</strong>
        <p>{red.name}</p>
        <div>
          <span>鲜度 {freshnessText(red.freshness)}</span>
          <span>{red.node ?? "-"}</span>
          <span>{red.state ?? "-"}</span>
        </div>
      </article>

      <div className="broadcast-center">
        <div className="broadcast-round">
          <span>{roundLabel}</span>
          <strong>{leader}</strong>
          <em>{paceLabel(frame, playing)}</em>
        </div>
        <div className={`broadcast-callout ${event?.category.toLowerCase() ?? "idle"}`}>
          <span>{event?.title ?? "等待比赛事件"}</span>
          <strong>{event?.callout ?? "加载 reply 后，这里会切换成当前镜头解说"}</strong>
        </div>
        <div className="broadcast-progress">
          <i style={{ width: `${progress}%` }} />
        </div>
      </div>

      <article className="broadcast-team blue">
        <span className="team-kicker">BLUE</span>
        <strong>{blue.score}</strong>
        <p>{blue.name}</p>
        <div>
          <span>鲜度 {freshnessText(blue.freshness)}</span>
          <span>{blue.node ?? "-"}</span>
          <span>{blue.state ?? "-"}</span>
        </div>
      </article>
    </section>
  );
}
