import type { ReplayFrame, ReplayMessage } from "./replayTypes";

export type EventCategory =
  | "ALL"
  | "MOVE"
  | "RESOURCE"
  | "WINDOW"
  | "TASK"
  | "BOUNTY"
  | "SQUAD"
  | "GATE"
  | "WEATHER"
  | "TACTIC"
  | "SCORE"
  | "INVALID";

export type EventMood = "normal" | "good" | "warning" | "danger" | "duel";

export type PresentedEvent = {
  eventId: string;
  type: string;
  category: EventCategory;
  mood: EventMood;
  title: string;
  detail: string;
  glyph: string;
  callout: string;
  intensity: 1 | 2 | 3 | 4 | 5;
  roundLabel?: string;
  focusNodeId?: string;
  playerId?: string;
  contestId?: string;
  taskId?: string;
  resourceType?: string;
  score?: number;
};

export type ReplayKeyframe = {
  frameIndex: number;
  eventId: string;
  category: Exclude<EventCategory, "ALL">;
  title: string;
  intensity: 1 | 2 | 3 | 4 | 5;
  round?: number;
};

export const EVENT_FILTERS: Array<[EventCategory, string]> = [
  ["ALL", "全部"],
  ["MOVE", "行军"],
  ["RESOURCE", "资源"],
  ["WINDOW", "窗口"],
  ["TASK", "任务"],
  ["BOUNTY", "悬赏"],
  ["SQUAD", "小分队"],
  ["GATE", "关隘"],
  ["WEATHER", "天气"],
  ["TACTIC", "急策"],
  ["SCORE", "交付"],
  ["INVALID", "异常"],
];

const DRAMATIC_CATEGORIES = new Set<EventCategory>(["RESOURCE", "WINDOW", "TASK", "BOUNTY", "SQUAD", "GATE", "TACTIC", "SCORE", "INVALID"]);

function text(value: unknown): string | undefined {
  if (value == null || value === "") {
    return undefined;
  }
  if (typeof value === "number" && !Number.isInteger(value)) {
    return value.toFixed(2);
  }
  return String(value);
}

function firstText(payload: Record<string, unknown> | undefined, keys: string[]): string | undefined {
  // Replay payloads come from several backend phases, so field names are normalized here once for all UI surfaces.
  for (const key of keys) {
    const value = text(payload?.[key]);
    if (value) {
      return value;
    }
  }
  return undefined;
}

function firstNumber(payload: Record<string, unknown> | undefined, keys: string[]): number | undefined {
  for (const key of keys) {
    const value = payload?.[key];
    if (typeof value === "number" && Number.isFinite(value)) {
      return value;
    }
  }
  return undefined;
}

function categoryFor(type: string): EventCategory {
  if (type.includes("INVALID") || type.includes("ERROR") || type.includes("REJECT")) {
    return "INVALID";
  }
  if (type.startsWith("MOVE") || type === "NODE_ENTER" || type === "WAIT" || type === "PROCESS_PROGRESS") {
    return "MOVE";
  }
  if (type.includes("RESOURCE") || type.includes("BUFF") || type.includes("HORSE") || type.includes("ICE_BOX")) {
    return "RESOURCE";
  }
  if (type.includes("WINDOW") || type.includes("CONTEST")) {
    return "WINDOW";
  }
  if (type.startsWith("TASK")) {
    return "TASK";
  }
  if (type.startsWith("BOUNTY")) {
    return "BOUNTY";
  }
  if (type.startsWith("SQUAD")) {
    return "SQUAD";
  }
  if (type.includes("GATE") || type.includes("VERIFY") || type.includes("GUARD") || type.includes("PASS")) {
    return "GATE";
  }
  if (type.includes("WEATHER") || type.includes("FRESHNESS")) {
    return "WEATHER";
  }
  if (type.includes("RUSH") || type.includes("TACTIC")) {
    return "TACTIC";
  }
  if (type.includes("DELIVER") || type.includes("SCORE") || type.includes("PENALTY")) {
    return "SCORE";
  }
  return "ALL";
}

function titleFor(type: string, category: EventCategory): string {
  if (type === "WINDOW_CONTEST_START") {
    return "窗口开启";
  }
  if (type === "WINDOW_CARD_REVEAL") {
    return "窗口出牌";
  }
  if (type === "WINDOW_CONTEST_END") {
    return "窗口结算";
  }
  if (type === "TASK_REFRESH") {
    return "皇榜刷新";
  }
  if (type === "TASK_COMPLETE") {
    return "任务完成";
  }
  if (type === "BOUNTY_CREATE") {
    return "悬赏出现";
  }
  if (type === "BOUNTY_COMPLETE") {
    return "悬赏完成";
  }
  if (type === "SQUAD_DISPATCH") {
    return "小分队出动";
  }
  if (type === "SQUAD_CLEAR") {
    return "小分队清障";
  }
  if (type === "RESOURCE_CLAIM" || type === "CLAIM_RESOURCE") {
    return "资源领取";
  }
  if (type === "USE_RESOURCE" || type === "RESOURCE_USE") {
    return "资源使用";
  }
  if (type === "VERIFY_GATE_COMPLETE") {
    return "验关完成";
  }
  if (type === "DELIVER_SUCCESS") {
    return "交付成功";
  }
  if (type === "NODE_ENTER") {
    return "抵达节点";
  }
  if (type === "MOVE_PROGRESS") {
    return "行军推进";
  }
  if (type === "FRESHNESS_DROP") {
    return "鲜度变化";
  }
  if (type === "RUSH_TACTIC_USE") {
    return "急策发动";
  }
  if (category === "INVALID") {
    return "动作被拒";
  }
  return type || "事件";
}

function moodFor(type: string, category: EventCategory): EventMood {
  if (category === "INVALID") {
    return "danger";
  }
  if (category === "WINDOW") {
    return "duel";
  }
  if (type.includes("FAIL") || type.includes("PENALTY") || type.includes("DROP")) {
    return "warning";
  }
  if (type.includes("COMPLETE") || type.includes("SUCCESS") || type.includes("CLAIM") || type.includes("SCORE")) {
    return "good";
  }
  return "normal";
}

function intensityFor(type: string, category: EventCategory): 1 | 2 | 3 | 4 | 5 {
  if (type === "DELIVER_SUCCESS" || type === "WINDOW_CONTEST_END") {
    return 5;
  }
  if (category === "WINDOW" || category === "TACTIC" || category === "INVALID") {
    return 4;
  }
  if (category === "RESOURCE" || category === "TASK" || category === "BOUNTY" || category === "GATE" || category === "SQUAD") {
    return 3;
  }
  if (category === "WEATHER" || type === "NODE_ENTER") {
    return 2;
  }
  return 1;
}

function glyphFor(category: EventCategory, type: string): string {
  if (type === "DELIVER_SUCCESS") {
    return "deliver";
  }
  if (type === "NODE_ENTER") {
    return "enter";
  }
  const glyphs: Record<EventCategory, string> = {
    ALL: "event",
    MOVE: "move",
    RESOURCE: "resource",
    WINDOW: "duel",
    TASK: "task",
    BOUNTY: "bounty",
    SQUAD: "squad",
    GATE: "gate",
    WEATHER: "weather",
    TACTIC: "tactic",
    SCORE: "score",
    INVALID: "alert",
  };
  return glyphs[category];
}

function detailFor(type: string, payload: Record<string, unknown> | undefined, eventId: string): string {
  const player = firstText(payload, ["playerId", "player", "teamId", "camp"]);
  const node = firstText(payload, ["targetNodeId", "nodeId", "toNodeId", "fromNodeId"]);
  const resource = firstText(payload, ["resourceType", "resource", "card"]);
  const contest = firstText(payload, ["contestId"]);
  const task = firstText(payload, ["taskId", "taskTemplateId"]);
  const score = firstNumber(payload, ["score", "totalScore", "deltaScore"]);
  const winner = firstText(payload, ["winner", "winnerTeamId"]);
  const error = firstText(payload, ["errorCode", "reason", "message"]);

  if (type === "WINDOW_CARD_REVEAL") {
    const redCard = firstText(payload, ["redCard"]) ?? "ABSTAIN";
    const blueCard = firstText(payload, ["blueCard"]) ?? "ABSTAIN";
    const redPoint = text(payload?.redPoint) ?? "0";
    const bluePoint = text(payload?.bluePoint) ?? "0";
    return `${redCard} vs ${blueCard} · ${winner ?? "DRAW"} · ${redPoint}:${bluePoint}`;
  }
  if (type === "WINDOW_CONTEST_START" || type === "WINDOW_CONTEST_END") {
    return [`${payload?.contestType ?? "CONTEST"}`, contest, node, winner ? `胜方 ${winner}` : undefined].filter(Boolean).join(" · ");
  }
  if (type === "DELIVER_SUCCESS") {
    return [
      player ? `选手 ${player}` : undefined,
      score != null ? `得分 ${score}` : undefined,
      text(payload?.goodFruit) ? `好果 ${text(payload?.goodFruit)}` : undefined,
      text(payload?.freshness) ? `鲜度 ${text(payload?.freshness)}` : undefined,
    ]
      .filter(Boolean)
      .join(" · ");
  }
  if (type === "MOVE_PROGRESS") {
    return [
      player ? `选手 ${player}` : undefined,
      firstText(payload, ["fromNodeId"]),
      firstText(payload, ["toNodeId"]) ? `-> ${firstText(payload, ["toNodeId"])}` : undefined,
      text(payload?.edgeProgressPermille) ? `${text(payload?.edgeProgressPermille)}/1000` : text(payload?.progress),
    ]
      .filter(Boolean)
      .join(" ");
  }
  if (type === "NODE_ENTER") {
    return [player ? `选手 ${player}` : undefined, node ? `抵达 ${node}` : undefined].filter(Boolean).join(" · ");
  }
  if (type === "FRESHNESS_DROP") {
    return [
      player ? `选手 ${player}` : undefined,
      text(payload?.before) && text(payload?.after) ? `${text(payload?.before)} -> ${text(payload?.after)}` : undefined,
      text(payload?.loss) ? `损耗 ${text(payload?.loss)}` : undefined,
    ]
      .filter(Boolean)
      .join(" · ");
  }

  const parts = [
    player ? `选手 ${player}` : undefined,
    node ? `节点 ${node}` : undefined,
    resource ? `资源 ${resource}` : undefined,
    contest ? `窗口 ${contest}` : undefined,
    task ? `任务 ${task}` : undefined,
    winner ? `胜方 ${winner}` : undefined,
    score != null ? `得分 ${score}` : undefined,
    error,
  ].filter(Boolean);
  return parts.join(" · ") || eventId;
}

function calloutFor(type: string, category: EventCategory, payload: Record<string, unknown> | undefined, fallback: string): string {
  const player = firstText(payload, ["playerId", "player", "teamId", "camp"]);
  const node = firstText(payload, ["targetNodeId", "nodeId", "toNodeId", "fromNodeId"]);
  const resource = firstText(payload, ["resourceType", "resource", "card"]);
  const score = firstNumber(payload, ["score", "totalScore", "deltaScore"]);
  const winner = firstText(payload, ["winner", "winnerTeamId"]);
  if (type === "DELIVER_SUCCESS") {
    return `${player ?? "选手"} 完成交付${score == null ? "" : `，拿下 ${score} 分`}`;
  }
  if (type === "WINDOW_CARD_REVEAL") {
    const redCard = firstText(payload, ["redCard"]) ?? "ABSTAIN";
    const blueCard = firstText(payload, ["blueCard"]) ?? "ABSTAIN";
    return `窗口三拍亮牌：红方 ${redCard}，蓝方 ${blueCard}${winner ? `，结果 ${winner}` : ""}`;
  }
  if (type === "WINDOW_CONTEST_START") {
    return `${node ?? "目标点"} 爆发窗口争夺，双方进入三拍对抗`;
  }
  if (type === "WINDOW_CONTEST_END") {
    return `${node ?? "窗口"} 争夺结束${winner ? `，${winner} 占优` : ""}`;
  }
  if (type === "RUSH_TACTIC_USE") {
    return `${player ?? "选手"} 在 ${node ?? "目标点"} 发动急策，比赛节奏被强行改写`;
  }
  if (type === "RESOURCE_CLAIM" || type === "CLAIM_RESOURCE") {
    return `${player ?? "选手"} 在 ${node ?? "资源点"} 抢到 ${resource ?? "资源"}`;
  }
  if (type === "USE_RESOURCE" || type === "RESOURCE_USE") {
    return `${player ?? "选手"} 使用 ${resource ?? "资源"}，局势开始加速`;
  }
  if (type === "TASK_REFRESH") {
    return `${node ?? "地图"} 刷新任务，新的得分机会出现`;
  }
  if (type === "TASK_COMPLETE") {
    return `${player ?? "选手"} 完成任务${node ? `，地点 ${node}` : ""}`;
  }
  if (type === "SQUAD_DISPATCH") {
    return `${player ?? "选手"} 派出小分队，目标 ${node ?? "未知"}`;
  }
  if (type === "VERIFY_GATE_COMPLETE") {
    return `${player ?? "选手"} 通过验关，终点大门正在逼近`;
  }
  if (category === "INVALID") {
    return `${player ?? "选手"} 的动作被拒，节奏被打断`;
  }
  if (type === "NODE_ENTER") {
    return `${player ?? "选手"} 抵达 ${node ?? "新节点"}`;
  }
  if (type === "FRESHNESS_DROP") {
    return `${player ?? "选手"} 鲜度继续下滑`;
  }
  return fallback;
}

export function presentEvent(message: ReplayMessage): PresentedEvent {
  const type = String(message.type ?? "");
  const payload = message.payload;
  const category = categoryFor(type);
  const eventId = String(message.eventId ?? message.id ?? `${type || "event"}-${message.round ?? ""}`);
  const detail = detailFor(type, payload, eventId);
  return {
    eventId,
    type,
    category,
    mood: moodFor(type, category),
    title: titleFor(type, category),
    detail,
    glyph: glyphFor(category, type),
    callout: calloutFor(type, category, payload, detail),
    intensity: intensityFor(type, category),
    roundLabel: message.round == null ? undefined : `R${String(message.round)}`,
    focusNodeId: firstText(payload, ["targetNodeId", "nodeId", "toNodeId", "fromNodeId"]),
    playerId: firstText(payload, ["playerId", "player"]),
    contestId: firstText(payload, ["contestId"]),
    taskId: firstText(payload, ["taskId", "taskTemplateId"]),
    resourceType: firstText(payload, ["resourceType", "resource", "card"]),
    score: firstNumber(payload, ["score", "totalScore", "deltaScore"]),
  };
}

export function latestDramaticEvent(messages: ReplayMessage[] = []): PresentedEvent | undefined {
  for (let index = messages.length - 1; index >= 0; index -= 1) {
    const presented = presentEvent(messages[index]);
    if (DRAMATIC_CATEGORIES.has(presented.category)) {
      return presented;
    }
  }
  return messages.length > 0 ? presentEvent(messages[messages.length - 1]) : undefined;
}

export function buildReplayKeyframes(frames: ReplayFrame[]): ReplayKeyframe[] {
  const keyframes: ReplayKeyframe[] = [];
  frames.forEach((frame, frameIndex) => {
    if (frame.type !== "round") {
      return;
    }
    (frame.messages ?? frame.events ?? []).forEach((message) => {
      const presented = presentEvent(message);
      if (presented.category === "ALL" || presented.category === "MOVE" || presented.category === "WEATHER") {
        return;
      }
      keyframes.push({
        frameIndex,
        eventId: presented.eventId,
        category: presented.category,
        title: presented.title,
        intensity: presented.intensity,
        round: frame.round,
      });
    });
  });
  return keyframes;
}
