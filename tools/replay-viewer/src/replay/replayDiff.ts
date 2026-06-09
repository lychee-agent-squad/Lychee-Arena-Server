import type { ReplayFrame, ReplayPlayer, ReplayRoundFrame } from "./replayTypes";

function valueForPlayer(player: ReplayPlayer): string {
  return [
    player.currentNodeId ?? "",
    player.nextNodeId ?? "",
    player.state ?? "",
    player.freshness ?? "",
    player.goodFruit ?? "",
    player.badFruit ?? "",
    player.delivered ?? "",
    player.verified ?? "",
  ].join("|");
}

export function summarizeFrameChanges(previous: ReplayFrame | undefined, current: ReplayFrame): string[] {
  if (!previous || current.type !== "round") {
    return [];
  }
  const changes: string[] = [];
  const previousRound = previous.type === "round" ? (previous as ReplayRoundFrame) : undefined;

  if (!previousRound) {
    changes.push("进入首个回合帧");
  }

  const previousPlayers = new Map((previousRound?.players ?? []).map((player) => [player.camp ?? player.playerId ?? "", player]));
  current.players?.forEach((player) => {
    const key = player.camp ?? player.playerId ?? "";
    const before = previousPlayers.get(key);
    if (!before || valueForPlayer(before) !== valueForPlayer(player)) {
      changes.push(`${key || "player"} 状态变化`);
    }
  });

  const previousScore = JSON.stringify(previousRound?.scores ?? {});
  const currentScore = JSON.stringify(current.scores ?? {});
  if (previousScore !== currentScore) {
    changes.push("比分变化");
  }

  if ((current.messages?.length ?? 0) > 0) {
    changes.push(`新增事件 ${current.messages?.length ?? 0} 条`);
  }

  return changes.slice(0, 8);
}
