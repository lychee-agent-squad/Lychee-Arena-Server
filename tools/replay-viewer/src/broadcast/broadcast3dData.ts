import { pointForPlayer } from "../map/pathGeometry";
import type {
  Camp,
  Point,
  ReplayFrame,
  ReplayMessage,
  ReplayNode,
  ReplayPlayer,
  ReplayRoutePath,
  ReplayStartFrame,
} from "../replay/replayTypes";

export type BroadcastBounds = {
  minX: number;
  maxX: number;
  minY: number;
  maxY: number;
  width: number;
  height: number;
  center: Point;
  scale: number;
};

export type BroadcastEventSummary = {
  id: string;
  label: string;
  tone: "hot" | "cool" | "gold" | "neutral";
};

const CAMP_ORDER = new Map<string, number>([
  ["RED", 0],
  ["BLUE", 1],
]);

const HIGH_IMPACT_EVENTS = [
  "DELIVER",
  "VERIFY",
  "BOUNTY",
  "WEATHER",
  "GUARD",
  "WINDOW",
  "RESOURCE",
  "BREAK_ORDER",
  "FINISH",
  "SCORE",
];

export function campLabel(camp: unknown, fallback: unknown = "TEAM"): string {
  if (camp === 0 || camp === "0" || camp === "RED") {
    return "RED";
  }
  if (camp === 1 || camp === "1" || camp === "BLUE") {
    return "BLUE";
  }
  return String(camp ?? fallback);
}

function nodeId(node: ReplayNode): string {
  return String(node.nodeId ?? node.code ?? "");
}

function nodePoint(node: ReplayNode): Point | undefined {
  const x = Number(node.x);
  const y = Number(node.y);
  if (!Number.isFinite(x) || !Number.isFinite(y)) {
    return undefined;
  }
  return { x, y };
}

function routeKey(route: ReplayRoutePath): string | undefined {
  return route.pathId ?? route.edgeId;
}

function framePlayers(frame?: ReplayFrame): ReplayPlayer[] {
  if (frame?.type === "round" || frame?.type === "start") {
    return frame.players ?? [];
  }
  return [];
}

export function buildNodePointMap(nodes: ReplayNode[]): Map<string, Point> {
  const points = new Map<string, Point>();
  nodes.forEach((node) => {
    const id = nodeId(node);
    const point = nodePoint(node);
    if (id && point) {
      points.set(id, point);
    }
  });
  return points;
}

export function buildRoutePathMap(routes: ReplayRoutePath[]): Map<string, ReplayRoutePath> {
  const routePaths = new Map<string, ReplayRoutePath>();
  routes.forEach((route) => {
    const key = routeKey(route);
    if (key) {
      routePaths.set(key, route);
    }
  });
  return routePaths;
}

export function getBroadcastBounds(nodes: ReplayNode[], routes: ReplayRoutePath[]): BroadcastBounds {
  const points = [
    ...nodes.map(nodePoint).filter((point): point is Point => Boolean(point)),
    ...routes.flatMap((route) => route.points ?? []),
  ].filter((point) => Number.isFinite(point.x) && Number.isFinite(point.y));

  if (points.length === 0) {
    return {
      minX: 0,
      maxX: 80,
      minY: 0,
      maxY: 60,
      width: 80,
      height: 60,
      center: { x: 40, y: 30 },
      scale: 1,
    };
  }

  const minX = Math.min(...points.map((point) => point.x));
  const maxX = Math.max(...points.map((point) => point.x));
  const minY = Math.min(...points.map((point) => point.y));
  const maxY = Math.max(...points.map((point) => point.y));
  const rawWidth = Math.max(1, maxX - minX);
  const rawHeight = Math.max(1, maxY - minY);
  const padding = Math.max(4, Math.min(rawWidth, rawHeight) * 0.16);
  const paddedMinX = minX - padding;
  const paddedMaxX = maxX + padding;
  const paddedMinY = minY - padding;
  const paddedMaxY = maxY + padding;
  const width = paddedMaxX - paddedMinX;
  const height = paddedMaxY - paddedMinY;

  return {
    minX: paddedMinX,
    maxX: paddedMaxX,
    minY: paddedMinY,
    maxY: paddedMaxY,
    width,
    height,
    center: { x: minX + rawWidth / 2, y: minY + rawHeight / 2 },
    scale: Math.max(width, height) / 80,
  };
}

export function playerBroadcastPoint(
  player: ReplayPlayer,
  nodePoints: Map<string, Point>,
  routePaths: Map<string, ReplayRoutePath>,
): Point | undefined {
  return pointForPlayer(player, nodePoints, routePaths);
}

export function scoreForCamp(camp: Camp | undefined, frame?: ReplayFrame, player?: ReplayPlayer): number | undefined {
  const normalizedCamp = campLabel(camp, "");
  const playerScore = [player?.score, player?.totalScore, player?.totalGold].find((value) => typeof value === "number");
  if (typeof playerScore === "number") {
    return playerScore;
  }
  if (frame?.type === "round" && frame.scores) {
    return frame.scores[normalizedCamp] ?? frame.scores[String(camp ?? "")];
  }
  return undefined;
}

export function playersForBroadcast(frame?: ReplayFrame, start?: ReplayStartFrame): ReplayPlayer[] {
  const startPlayers = start?.players ?? [];
  const livePlayers = framePlayers(frame);
  const startByCamp = new Map(startPlayers.map((player) => [campLabel(player.camp, player.playerId), player]));
  const mergedPlayers = (livePlayers.length > 0 ? livePlayers : startPlayers).map((player) => {
    const camp = campLabel(player.camp, player.playerId);
    return {
      ...(startByCamp.get(camp) ?? {}),
      ...player,
      camp,
    };
  });

  return mergedPlayers.sort((left, right) => {
    const leftCamp = campLabel(left.camp, left.playerId);
    const rightCamp = campLabel(right.camp, right.playerId);
    return (CAMP_ORDER.get(leftCamp) ?? 99) - (CAMP_ORDER.get(rightCamp) ?? 99);
  });
}

function eventType(event: ReplayMessage): string {
  return String(event.type ?? event.eventType ?? event.name ?? "EVENT").toUpperCase();
}

function eventTone(type: string): BroadcastEventSummary["tone"] {
  if (type.includes("DELIVER") || type.includes("FINISH") || type.includes("VERIFY")) {
    return "hot";
  }
  if (type.includes("WEATHER") || type.includes("GUARD") || type.includes("WINDOW")) {
    return "cool";
  }
  if (type.includes("BOUNTY") || type.includes("SCORE") || type.includes("RESOURCE")) {
    return "gold";
  }
  return "neutral";
}

function isHighImpactEvent(type: string): boolean {
  return HIGH_IMPACT_EVENTS.some((keyword) => type.includes(keyword));
}

export function broadcastEventSummaries(frame?: ReplayFrame, limit = 3): BroadcastEventSummary[] {
  if (frame?.type !== "round") {
    return [];
  }
  const events = frame.messages ?? frame.events ?? [];
  return events
    .map((event, index) => {
      const type = eventType(event);
      return {
        id: String(event.eventId ?? event.id ?? `${frame.round ?? "round"}-${index}`),
        label: type.replaceAll("_", " "),
        tone: eventTone(type),
        type,
      };
    })
    .filter((event) => isHighImpactEvent(event.type))
    .slice(0, limit)
    .map(({ id, label, tone }) => ({ id, label, tone }));
}

export function winnerLabel(frame?: ReplayFrame): string | undefined {
  if (frame?.type !== "over") {
    return undefined;
  }
  return frame.winner ? `${campLabel(frame.winner)} WINS` : "MATCH COMPLETE";
}
