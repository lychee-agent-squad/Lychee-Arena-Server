import { describe, expect, it } from "vitest";
import type { ReplayRoundFrame, ReplayStartFrame } from "../replay/replayTypes";
import {
  broadcastEventSummaries,
  buildNodePointMap,
  buildRoutePathMap,
  getBroadcastBounds,
  playerBroadcastPoint,
  playersForBroadcast,
  scoreForCamp,
  winnerLabel,
} from "./broadcast3dData";

const startFrame: ReplayStartFrame = {
  type: "start",
  matchId: "match_3d",
  players: [
    { camp: "RED", name: "red-l3", playerId: "1001", currentNodeId: "S1" },
    { camp: "BLUE", name: "blue-l4", playerId: "2002", currentNodeId: "S2" },
  ],
  nodes: [
    { nodeId: "S1", x: 10, y: 12 },
    { nodeId: "S2", x: 70, y: 48 },
  ],
  routePaths: [
    {
      pathId: "R1",
      points: [
        { x: 10, y: 12 },
        { x: 40, y: 30 },
        { x: 70, y: 48 },
      ],
    },
  ],
};

const roundFrame: ReplayRoundFrame = {
  type: "round",
  round: 18,
  players: [
    {
      camp: "RED",
      currentNodeId: "S1",
      routeEdgeId: "R1",
      moveProgress: 0.5,
      score: 32,
    },
    {
      camp: "BLUE",
      currentNodeId: "S2",
      score: 48,
    },
  ],
  messages: [
    { eventId: "evt-1", type: "DELIVER", round: 18, payload: { nodeId: "S15" } },
    { eventId: "evt-2", type: "WEATHER_SHIFT", round: 18, payload: { region: "north" } },
    { eventId: "evt-3", type: "BOUNTY_CLAIM", round: 18, payload: { score: 20 } },
    { eventId: "evt-4", type: "LOW_PRIORITY", round: 18 },
  ],
  scores: { RED: 32, BLUE: 48 },
};

describe("broadcast3dData", () => {
  it("computes padded bounds from nodes and route points", () => {
    const bounds = getBroadcastBounds(startFrame.nodes ?? [], startFrame.routePaths ?? []);

    expect(bounds.center).toEqual({ x: 40, y: 30 });
    expect(bounds.width).toBeGreaterThan(60);
    expect(bounds.height).toBeGreaterThan(36);
    expect(bounds.scale).toBeGreaterThan(0);
  });

  it("projects players onto route paths or node positions", () => {
    const nodePoints = buildNodePointMap(startFrame.nodes ?? []);
    const routePaths = buildRoutePathMap(startFrame.routePaths ?? []);

    expect(playerBroadcastPoint(roundFrame.players?.[0] ?? {}, nodePoints, routePaths)).toEqual({ x: 40, y: 30 });
    expect(playerBroadcastPoint(roundFrame.players?.[1] ?? {}, nodePoints, routePaths)).toEqual({ x: 70, y: 48 });
  });

  it("uses frame scores and stable team ordering for broadcast players", () => {
    expect(scoreForCamp("RED", roundFrame, roundFrame.players?.[0])).toBe(32);
    expect(scoreForCamp("BLUE", roundFrame, roundFrame.players?.[1])).toBe(48);
    expect(playersForBroadcast(roundFrame, startFrame).map((player) => player.camp)).toEqual(["RED", "BLUE"]);
  });

  it("summarizes only high-impact replay events for lower-thirds", () => {
    const summaries = broadcastEventSummaries(roundFrame);

    expect(summaries).toEqual([
      { id: "evt-1", label: "DELIVER", tone: "hot" },
      { id: "evt-2", label: "WEATHER SHIFT", tone: "cool" },
      { id: "evt-3", label: "BOUNTY CLAIM", tone: "gold" },
    ]);
  });

  it("labels winners with readable broadcast copy", () => {
    expect(winnerLabel({ type: "over", winner: "BLUE" })).toBe("BLUE WINS");
    expect(winnerLabel({ type: "over" })).toBe("MATCH COMPLETE");
    expect(winnerLabel(roundFrame)).toBeUndefined();
  });
});
