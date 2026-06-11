import type { Point, ReplayPlayer, ReplayRoutePath } from "../replay/replayTypes";

function clamp01(value: number): number {
  return Math.max(0, Math.min(1, value));
}

function distance(a: Point, b: Point): number {
  return Math.hypot(b.x - a.x, b.y - a.y);
}

export function interpolateRoutePoint(route: ReplayRoutePath, progress: number): Point {
  const points = route.points ?? [];
  if (points.length === 0) {
    return { x: 0, y: 0 };
  }
  if (points.length === 1) {
    return { ...points[0] };
  }

  const segmentLengths = points.slice(1).map((point, index) => distance(points[index], point));
  const totalLength = segmentLengths.reduce((sum, length) => sum + length, 0);
  if (totalLength <= 0) {
    return { ...points[0] };
  }

  let remaining = clamp01(progress) * totalLength;
  for (let index = 0; index < segmentLengths.length; index += 1) {
    const segmentLength = segmentLengths[index];
    const start = points[index];
    const end = points[index + 1];
    if (remaining <= segmentLength || index === segmentLengths.length - 1) {
      const ratio = segmentLength === 0 ? 0 : remaining / segmentLength;
      return {
        x: start.x + (end.x - start.x) * ratio,
        y: start.y + (end.y - start.y) * ratio,
      };
    }
    remaining -= segmentLength;
  }

  return { ...points[points.length - 1] };
}

export function pointForPlayer(
  player: ReplayPlayer,
  nodePoints: Map<string, Point>,
  routePaths: Map<string, ReplayRoutePath>,
): Point | undefined {
  if (player.position && typeof player.position.x === "number" && typeof player.position.y === "number") {
    return player.position;
  }

  const routeKey = player.routePathId || player.routeEdgeId;
  const routeProgress = progressForPlayer(player);
  if (routeKey && typeof routeProgress === "number") {
    const route = routePaths.get(routeKey);
    if (route) {
      return interpolateRoutePoint(route, routeProgress);
    }
  }

  if (player.currentNodeId) {
    return nodePoints.get(player.currentNodeId);
  }

  return undefined;
}

function progressForPlayer(player: ReplayPlayer): number | undefined {
  if (typeof player.edgeProgressPermille === "number") {
    return player.edgeProgressPermille / 1000;
  }
  if (typeof player.progress === "number") {
    return player.progress;
  }
  if (typeof player.moveProgress === "number") {
    return player.moveProgress;
  }
  return undefined;
}
