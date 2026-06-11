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
  if (typeof player.totalScore === "number") {
    return player.totalScore;
  }
  if (player.scoreDetail && typeof player.scoreDetail.total === "number") {
    return player.scoreDetail.total;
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

function valueText(value: unknown): string {
  if (typeof value === "number") {
    return Number.isInteger(value) ? String(value) : value.toFixed(2);
  }
  if (typeof value === "boolean") {
    return value ? "是" : "否";
  }
  return value == null || value === "" ? "-" : String(value);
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

function buffSummary(player: ReplayPlayer): string {
  if (Array.isArray(player.buffs) && player.buffs.length > 0) {
    return player.buffs
      .slice(0, 3)
      .map((buff) => {
        if (!buff || typeof buff !== "object") {
          return String(buff);
        }
        const record = buff as Record<string, unknown>;
        return `${String(record.type ?? "BUFF")}${record.remainingRound ? ` ${record.remainingRound}` : ""}`;
      })
      .join(" · ");
  }
  return player.buff ? String(player.buff) : "Buff -";
}

function scoreBreakdown(player: ReplayPlayer): Array<[string, unknown]> {
  const detail = player.scoreDetail;
  if (!detail || typeof detail !== "object") {
    return [];
  }
  const labels: Array<[string, string]> = [
    ["delivery", "交付"],
    ["goodFruit", "好果"],
    ["freshness", "鲜度"],
    ["time", "时间"],
    ["tasks", "任务"],
    ["bounty", "悬赏"],
    ["penalty", "惩罚"],
    ["total", "总计"],
  ];
  return labels
    .filter(([key]) => key in detail)
    .map(([key, label]) => [label, (detail as Record<string, unknown>)[key]]);
}

export function TeamStatusPanel({ frame, start }: TeamStatusPanelProps) {
  const players = playersForFrame(frame, start);
  const weather = frame?.type === "round" ? frame.weather : undefined;
  const contests = frame?.type === "round" ? frame.contests ?? [] : [];
  const tasks = frame?.type === "round" ? frame.tasks ?? [] : [];
  const bounties = frame?.type === "round" ? frame.bounties ?? [] : [];
  const activeWeather = Array.isArray(weather?.active) ? weather.active.length : 0;
  const forecastWeather = Array.isArray(weather?.forecast) ? weather.forecast.length : 0;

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
                  <dd>{valueText(player.freshness)}</dd>
                </div>
                <div>
                  <dt>好果</dt>
                  <dd>{valueText(player.goodFruit)}</dd>
                </div>
                <div>
                  <dt>坏果</dt>
                  <dd>{valueText(player.badFruit)}</dd>
                </div>
                <div>
                  <dt>状态</dt>
                  <dd>{player.delivered ? "已交付" : player.state ?? "-"}</dd>
                </div>
                <div>
                  <dt>进度</dt>
                  <dd>{typeof player.edgeProgressPermille === "number" ? `${player.edgeProgressPermille}/1000` : valueText(player.progress)}</dd>
                </div>
                <div>
                  <dt>任务</dt>
                  <dd>{valueText(player.taskScore)}</dd>
                </div>
                <div>
                  <dt>悬赏</dt>
                  <dd>{valueText(player.bountyScore)}</dd>
                </div>
                <div>
                  <dt>惩罚</dt>
                  <dd>{valueText(player.penaltyScore)}</dd>
                </div>
                <div>
                  <dt>急策</dt>
                  <dd>{player.breakOrderReady ? "可用" : "-"}</dd>
                </div>
              </dl>
              <p className="resource-line">{resourceSummary(player)}</p>
              <p className="resource-line">{buffSummary(player)}</p>
              {scoreBreakdown(player).length > 0 && (
                <div className="score-breakdown">
                  {scoreBreakdown(player).map(([label, value]) => (
                    <span key={label}>
                      {label} {valueText(value)}
                    </span>
                  ))}
                </div>
              )}
            </article>
          );
        })}
      </div>

      <section className="situation-box">
        <h3>局势摘要</h3>
        <dl>
          <div>
            <dt>天气</dt>
            <dd>{activeWeather > 0 || forecastWeather > 0 ? `${activeWeather} 生效 / ${forecastWeather} 预告` : "-"}</dd>
          </div>
          <div>
            <dt>窗口</dt>
            <dd>{contests.length > 0 ? `${contests.length} 个` : "-"}</dd>
          </div>
          <div>
            <dt>任务</dt>
            <dd>{tasks.length > 0 ? `${tasks.filter((task) => task.active).length}/${tasks.length}` : "-"}</dd>
          </div>
          <div>
            <dt>悬赏</dt>
            <dd>{bounties.length > 0 ? `${bounties.filter((bounty) => bounty.active).length}/${bounties.length}` : "-"}</dd>
          </div>
          <div>
            <dt>消息</dt>
            <dd>{frame?.type === "round" ? frame.messages?.length ?? 0 : "-"}</dd>
          </div>
        </dl>
        {contests.length > 0 && (
          <div className="situation-list">
            {contests.slice(0, 3).map((contest, index) => (
              <div className="situation-item window" key={contest.contestId ?? index}>
                <strong>{contest.contestType ?? "WINDOW"}</strong>
                <span>{contest.targetNodeId ?? "-"} · {contest.roundIndex ?? 0}/{contest.totalRounds ?? 3}</span>
                <em>{contest.redPoint ?? 0}:{contest.bluePoint ?? 0}</em>
              </div>
            ))}
          </div>
        )}
        {(tasks.length > 0 || bounties.length > 0) && (
          <div className="situation-list">
            {tasks
              .filter((task) => task.active)
              .slice(0, 2)
              .map((task) => (
                <div className="situation-item task" key={task.taskId}>
                  <strong>{task.name ?? task.taskTemplateId ?? "任务"}</strong>
                  <span>{task.nodeId ?? "-"} · +{valueText(task.score)}</span>
                </div>
              ))}
            {bounties
              .filter((bounty) => bounty.active)
              .slice(0, 2)
              .map((bounty) => (
                <div className="situation-item bounty" key={bounty.bountyId}>
                  <strong>{bounty.bountyType ?? "悬赏"}</strong>
                  <span>{bounty.nodeId ?? "-"} · +{valueText(bounty.rewardScore ?? bounty.rewardResourceType)}</span>
                </div>
              ))}
          </div>
        )}
      </section>
    </aside>
  );
}
