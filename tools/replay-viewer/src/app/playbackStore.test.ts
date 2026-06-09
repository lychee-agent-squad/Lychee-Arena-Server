import { describe, expect, it } from "vitest";
import { createPlaybackController } from "./playbackStore";

describe("createPlaybackController", () => {
  it("steps, seeks, clamps, and changes speed", () => {
    const playback = createPlaybackController(5);

    expect(playback.getState().currentFrameIndex).toBe(0);
    playback.stepForward();
    playback.stepForward();
    expect(playback.getState().currentFrameIndex).toBe(2);

    playback.stepBackward(10);
    expect(playback.getState().currentFrameIndex).toBe(0);

    playback.seekFrame(99);
    expect(playback.getState().currentFrameIndex).toBe(4);

    playback.setSpeed(4);
    expect(playback.getState().speed).toBe(4);
    expect(playback.getFrameIntervalMs()).toBe(250);
  });
});
