import { describe, expect, it } from "vitest";
import { mergeLiveReplayText } from "./liveReplay";

describe("mergeLiveReplayText", () => {
  it("keeps the current frame when live refresh appends frames", () => {
    const first = [
      JSON.stringify({ type: "start", matchId: "m1" }),
      JSON.stringify({ type: "round", round: 1, messages: [] }),
    ].join("\n");
    const second = [
      first,
      JSON.stringify({ type: "round", round: 2, messages: [] }),
      JSON.stringify({ type: "over", winnerPlayerId: 1 }),
    ].join("\n");

    const firstResult = mergeLiveReplayText({ previousFrameCount: 0, currentFrameIndex: 0, text: first, followTail: true });
    const secondResult = mergeLiveReplayText({
      previousFrameCount: firstResult.replay.frames.length,
      currentFrameIndex: firstResult.nextFrameIndex,
      text: second,
      followTail: true,
    });

    expect(firstResult.nextFrameIndex).toBe(1);
    expect(secondResult.replay.frames).toHaveLength(4);
    expect(secondResult.nextFrameIndex).toBe(3);
  });

  it("does not move the viewer when followTail is disabled", () => {
    const text = [
      JSON.stringify({ type: "start", matchId: "m1" }),
      JSON.stringify({ type: "round", round: 1, messages: [] }),
      JSON.stringify({ type: "round", round: 2, messages: [] }),
    ].join("\n");

    const result = mergeLiveReplayText({ previousFrameCount: 2, currentFrameIndex: 1, text, followTail: false });

    expect(result.nextFrameIndex).toBe(1);
  });
});
