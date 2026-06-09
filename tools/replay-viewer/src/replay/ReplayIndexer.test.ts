import { describe, expect, it } from "vitest";
import { buildReplayIndex } from "./ReplayIndexer";
import type { ReplayFrame } from "./replayTypes";

describe("buildReplayIndex", () => {
  it("indexes rounds, events, players, nodes, and contests", () => {
    const frames: ReplayFrame[] = [
      { type: "start", players: [], nodes: [], edges: [], routePaths: [] },
      {
        type: "round",
        round: 7,
        players: [{ playerId: "p-red", camp: "RED", currentNodeId: "S01" }],
        nodes: [{ nodeId: "S01", guard: { camp: "BLUE" } }],
        messages: [{ eventId: "evt-1", type: "MOVE", payload: { nodeId: "S01" } }],
        contests: [{ contestId: "contest-1", targetNodeId: "S01" }],
      },
      { type: "over", winner: "RED" },
    ];

    const index = buildReplayIndex(frames);

    expect(index.roundToFrame.get(7)).toBe(1);
    expect(index.eventToFrame.get("evt-1")).toBe(1);
    expect(index.playerToFrames.get("p-red")).toEqual([1]);
    expect(index.campToFrames.get("RED")).toEqual([1]);
    expect(index.nodeToFrames.get("S01")).toEqual([1]);
    expect(index.contestToFrames.get("contest-1")).toEqual([1]);
  });
});
