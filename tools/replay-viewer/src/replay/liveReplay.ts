import { parseReplayText } from "./ReplayLoader";
import type { ParsedReplay } from "./replayTypes";

export type LiveReplayMergeInput = {
  text: string;
  previousFrameCount: number;
  currentFrameIndex: number;
  followTail: boolean;
};

export type LiveReplayMergeResult = {
  replay: ParsedReplay;
  nextFrameIndex: number;
  appendedFrameCount: number;
};

export function mergeLiveReplayText({
  text,
  previousFrameCount,
  currentFrameIndex,
  followTail,
}: LiveReplayMergeInput): LiveReplayMergeResult {
  const replay = parseReplayText(text);
  const frameCount = replay.frames.length;
  const maxIndex = Math.max(0, frameCount - 1);
  const appendedFrameCount = Math.max(0, frameCount - previousFrameCount);
  const nextFrameIndex = followTail ? maxIndex : Math.max(0, Math.min(currentFrameIndex, maxIndex));

  return {
    replay,
    nextFrameIndex,
    appendedFrameCount,
  };
}

export function withCacheBust(url: string, now = Date.now()): string {
  const parsed = new URL(url, window.location.href);
  parsed.searchParams.set("_live", String(now));
  return parsed.href;
}
