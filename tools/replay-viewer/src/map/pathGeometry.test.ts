import { describe, expect, it } from "vitest";
import { interpolateRoutePoint, pointForPlayer } from "./pathGeometry";
import type { ReplayPlayer, ReplayRoutePath } from "../replay/replayTypes";

describe("pathGeometry", () => {
  const route: ReplayRoutePath = {
    pathId: "P1",
    edgeId: "E1",
    points: [
      { x: 0, y: 0 },
      { x: 10, y: 0 },
      { x: 10, y: 10 },
    ],
  };

  it("interpolates along multi-segment route paths by progress", () => {
    expect(interpolateRoutePoint(route, 0)).toEqual({ x: 0, y: 0 });
    expect(interpolateRoutePoint(route, 0.25)).toEqual({ x: 5, y: 0 });
    expect(interpolateRoutePoint(route, 0.75)).toEqual({ x: 10, y: 5 });
    expect(interpolateRoutePoint(route, 1)).toEqual({ x: 10, y: 10 });
  });

  it("uses explicit position before node or route-derived position", () => {
    const player: ReplayPlayer = {
      camp: "RED",
      currentNodeId: "S01",
      position: { x: 3, y: 4 },
      routePathId: "P1",
      moveProgress: 0.5,
    };

    expect(pointForPlayer(player, new Map([["S01", { x: 100, y: 100 }]]), new Map([["P1", route]]))).toEqual({
      x: 3,
      y: 4,
    });
  });

  it("uses backend edgeProgressPermille when rendering moving players", () => {
    const player: ReplayPlayer = {
      camp: "RED",
      currentNodeId: "S01",
      nextNodeId: "S02",
      routeEdgeId: "E1",
      edgeProgressPermille: 750,
    };

    expect(pointForPlayer(player, new Map([["S01", { x: 0, y: 0 }]]), new Map([["E1", route]]))).toEqual({
      x: 10,
      y: 5,
    });
  });

  it("falls back to progress when edgeProgressPermille is absent", () => {
    const player: ReplayPlayer = {
      camp: "BLUE",
      currentNodeId: "S01",
      routeEdgeId: "E1",
      progress: 0.25,
    };

    expect(pointForPlayer(player, new Map([["S01", { x: 0, y: 0 }]]), new Map([["E1", route]]))).toEqual({
      x: 5,
      y: 0,
    });
  });
});
