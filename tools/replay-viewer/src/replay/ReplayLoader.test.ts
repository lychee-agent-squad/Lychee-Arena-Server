import { describe, expect, it } from "vitest";
import { parseReplayText } from "./ReplayLoader";

describe("parseReplayText", () => {
  it("parses start, round, and over frames from JSONL", () => {
    const text = [
      JSON.stringify({ type: "start", matchId: "m1", players: [], nodes: [], edges: [], routePaths: [] }),
      JSON.stringify({ type: "round", round: 1, players: [{ camp: "RED", currentNodeId: "S01" }], messages: [] }),
      JSON.stringify({ type: "over", winner: "RED" }),
    ].join("\n");

    const replay = parseReplayText(text);

    expect(replay.start.matchId).toBe("m1");
    expect(replay.frames.map((frame) => frame.type)).toEqual(["start", "round", "over"]);
    expect(replay.roundFrames).toHaveLength(1);
    expect(replay.over?.winner).toBe("RED");
  });

  it("reports the failing line when a JSONL frame is invalid", () => {
    expect(() => parseReplayText('{"type":"start"}\nnot-json')).toThrow(/line 2/i);
  });

  it("rejects reply files without a start frame", () => {
    expect(() => parseReplayText(JSON.stringify({ type: "round", round: 1 }))).toThrow(/start/i);
  });
});
