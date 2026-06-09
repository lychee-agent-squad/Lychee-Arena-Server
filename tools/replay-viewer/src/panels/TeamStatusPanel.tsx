import type { ReplayFrame, ReplayPlayer, ReplayStartFrame } from "../replay/replayTypes";

type TeamStatusPanelProps = {
  frame?: ReplayFrame;
  start?: ReplayStartFrame;
};

function playersForFrame(frame?: ReplayFrame, start?: ReplayStartFrame): ReplayPlayer[] {
  if (frame?.type === "round" || frame?.type === "start") {
    return frame.players ?? start?.players ?? [];
  }
  return start?.players ?? [];
}

function scoreFor(player: ReplayPlayer, frame?: ReplayFrame): number | undefined {
  if (typeof player.score === "number") {
    return player.score;
  }
  if (frame?.type === "round" && frame.scores) {
    const camp = campLabel(player.camp, "");
    return frame.scores[camp] ?? frame.scores[String(player.camp ?? "")];
  }
  return undefined;
}

function campLabel(camp: unknown, fallback: string): string {
  if (camp === 0 || camp === "0" || camp === "RED") {
    return "RED";
  }
  if (camp === 1 || camp === "1" || camp === "BLUE") {
    return "BLUE";
  }
  return String(camp ?? fallback);
}

function resourceSummary(player: ReplayPlayer): string {
  const resources = player.resources;
  if (!resources || Object.keys(resources).length === 0) {
    return "资源 -";
  }
  return Object.entries(resources)
    .filter(([, count]) => count > 0)
    .slice(0, 3)
    .map(([type, count]) => `${type} ${count}`)
    .join(" · ") || "资源 -";
}

export function TeamStatusPanel({ frame, start }: TeamStatusPanelProps) {
  const players = playersForFrame(frame, start);
  const weather = frame?.type === "round" ? frame.weather : undefined;
  const contests = frame?.type === "round" ? frame.contests ?? [] : [];
  const activeWeather = Array.isArray(weather?.active) ? weather.active.length : 0;

  return (
    <aside className="team-panel">
      <div className="panel-heading">
        <h2>双方状态</h2>
        <span>{frame?.type === "round" ? `R${frame.round ?? "-"}` : frame?.type ?? "未加载"}</span>
      </div>

      <div className="team-cards">
        {players.length === 0 && <p className="muted">等待 reply 文件</p>}
        {players.map((player, index) => {
          const camp = campLabel(player.camp, `P${index + 1}`);
          const freshness = typeof player.freshness === "number" ? Math.max(0, Math.min(100, player.freshness)) : 0;
          return (
            <article className={`team-card ${camp === "BLUE" ? "blue" : "red"}`} key={camp}>
              <div className="team-card-title">
                <strong>{camp}</strong>
                <span>{scoreFor(player, frame) ?? "-"}</span>
              </div>
              <div className="freshness-bar">
                <div style={{ width: `${freshness}%` }} />
              </div>
              <dl>
                <div>
                  <dt>节点</dt>
                  <dd>{player.currentNodeId ?? "-"}</dd>
                </div>
                <div>
                  <dt>目标</dt>
                  <dd>{player.nextNodeId ?? "-"}</dd>
                </div>
                <div>
                  <dt>鲜度</dt>
                  <dd>{player.freshness ?? "-"}</dd>
                </div>
                <div>
                  <dt>好果</dt>
                  <dd>{player.goodFruit ?? "-"}</dd>
                </div>
                <div>
                  <dt>坏果</dt>
                  <dd>{player.badFruit ?? "-"}</dd>
                </div>
                <div>
                  <dt>状态</dt>
                  <dd>{player.delivered ? "已交付" : player.state ?? "-"}</dd>
                </div>
              </dl>
              <p className="resource-line">{resourceSummary(player)}</p>
            </article>
          );
        })}
      </div>

      <section className="situation-box">
        <h3>局势摘要</h3>
        <dl>
          <div>
            <dt>天气</dt>
            <dd>{activeWeather > 0 ? `${activeWeather} 个区域` : "-"}</dd>
          </div>
          <div>
            <dt>窗口</dt>
            <dd>{contests.length > 0 ? `${contests.length} 个` : "-"}</dd>
          </div>
          <div>
            <dt>消息</dt>
            <dd>{frame?.type === "round" ? frame.messages?.length ?? 0 : "-"}</dd>
          </div>
        </dl>
      </section>
    </aside>
  );
}
