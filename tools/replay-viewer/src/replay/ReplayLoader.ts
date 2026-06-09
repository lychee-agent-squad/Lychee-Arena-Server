import type { ParsedReplay, ReplayFrame, ReplayOverFrame, ReplayRoundFrame, ReplayStartFrame } from "./replayTypes";

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function toReplayFrame(value: unknown, lineNumber: number): ReplayFrame {
  if (!isRecord(value)) {
    throw new Error(`Reply line ${lineNumber} is not a JSON object.`);
  }
  if (value.type !== "start" && value.type !== "round" && value.type !== "over") {
    throw new Error(`Reply line ${lineNumber} has unsupported frame type: ${String(value.type)}.`);
  }
  return value as ReplayFrame;
}

export function parseReplayText(text: string): ParsedReplay {
  const frames: ReplayFrame[] = [];
  const warnings: string[] = [];

  text.split(/\r?\n/).forEach((line, index) => {
    const lineNumber = index + 1;
    const trimmed = line.trim();
    if (!trimmed) {
      return;
    }

    try {
      frames.push(toReplayFrame(JSON.parse(trimmed), lineNumber));
    } catch (error) {
      if (error instanceof SyntaxError) {
        throw new Error(`Failed to parse reply JSON at line ${lineNumber}: ${error.message}`);
      }
      throw error;
    }
  });

  const start = frames.find((frame): frame is ReplayStartFrame => frame.type === "start");
  if (!start) {
    throw new Error("Reply file must contain a start frame.");
  }

  if (frames[0]?.type !== "start") {
    warnings.push("The first replay frame is not start; playback will still use the first start frame.");
  }

  const roundFrames = frames.filter((frame): frame is ReplayRoundFrame => frame.type === "round");
  if (roundFrames.length === 0) {
    warnings.push("Reply file contains no round frames.");
  }

  const over = frames.find((frame): frame is ReplayOverFrame => frame.type === "over");
  return { start, frames, roundFrames, over, warnings };
}
