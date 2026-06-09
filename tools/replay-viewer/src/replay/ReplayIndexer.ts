import type { ReplayFrame } from "./replayTypes";

export type ReplayIndex = {
  roundToFrame: Map<number, number>;
  eventToFrame: Map<string, number>;
  playerToFrames: Map<string, number[]>;
  campToFrames: Map<string, number[]>;
  nodeToFrames: Map<string, number[]>;
  contestToFrames: Map<string, number[]>;
};

function appendUnique(map: Map<string, number[]>, key: string | undefined, frameIndex: number): void {
  if (!key) {
    return;
  }
  const existing = map.get(key);
  if (!existing) {
    map.set(key, [frameIndex]);
    return;
  }
  if (existing[existing.length - 1] !== frameIndex) {
    existing.push(frameIndex);
  }
}

export function buildReplayIndex(frames: ReplayFrame[]): ReplayIndex {
  const index: ReplayIndex = {
    roundToFrame: new Map(),
    eventToFrame: new Map(),
    playerToFrames: new Map(),
    campToFrames: new Map(),
    nodeToFrames: new Map(),
    contestToFrames: new Map(),
  };

  frames.forEach((frame, frameIndex) => {
    if (frame.type !== "round") {
      return;
    }

    if (typeof frame.round === "number" && !index.roundToFrame.has(frame.round)) {
      index.roundToFrame.set(frame.round, frameIndex);
    }

    frame.players?.forEach((player) => {
      appendUnique(index.playerToFrames, player.playerId || player.teamId, frameIndex);
      appendUnique(index.campToFrames, player.camp, frameIndex);
    });

    frame.nodes?.forEach((node) => {
      appendUnique(index.nodeToFrames, node.nodeId || node.code, frameIndex);
    });

    const messages = [...(frame.messages ?? []), ...(frame.events ?? [])];
    messages.forEach((message) => {
      const eventId = message.eventId || message.id;
      if (eventId && !index.eventToFrame.has(eventId)) {
        index.eventToFrame.set(eventId, frameIndex);
      }
    });

    frame.contests?.forEach((contest) => {
      appendUnique(index.contestToFrames, contest.contestId, frameIndex);
    });
  });

  return index;
}
