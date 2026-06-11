import { describe, expect, it } from "vitest";
import { buildReplayKeyframes, latestDramaticEvent, presentEvent } from "./eventPresentation";
import type { ReplayFrame, ReplayMessage } from "./replayTypes";

describe("eventPresentation", () => {
  it("presents three-beat window cards as duel events", () => {
    const message: ReplayMessage = {
      eventId: "EV_002_001",
      type: "WINDOW_CARD_REVEAL",
      round: 2,
      payload: {
        contestId: "C_001",
        roundIndex: 1,
        redCard: "YAN_DIE",
        blueCard: "BING_ZHENG",
        winner: "BLUE",
        redPoint: 0,
        bluePoint: 1,
      },
    };

    expect(presentEvent(message)).toMatchObject({
      category: "WINDOW",
      mood: "duel",
      title: "窗口出牌",
      contestId: "C_001",
      roundLabel: "R2",
    });
    expect(presentEvent(message).detail).toContain("YAN_DIE vs BING_ZHENG");
    expect(presentEvent(message).detail).toContain("BLUE");
  });

  it("presents delivery success with score and player context", () => {
    const presented = presentEvent({
      eventId: "EV_504_001",
      type: "DELIVER_SUCCESS",
      payload: { playerId: 2002, goodFruit: 96, freshness: 67.994, score: 697 },
    });

    expect(presented.category).toBe("SCORE");
    expect(presented.mood).toBe("good");
    expect(presented.title).toBe("交付成功");
    expect(presented.playerId).toBe("2002");
    expect(presented.score).toBe(697);
    expect(presented.detail).toContain("得分 697");
    expect(presented.intensity).toBe(5);
    expect(presented.callout).toContain("2002");
    expect(presented.callout).toContain("完成交付");
  });

  it("turns rush tactics into a high-drama broadcast callout", () => {
    const presented = presentEvent({
      eventId: "EV_408_001",
      type: "RUSH_TACTIC_USE",
      round: 408,
      payload: { playerId: 1001, targetNodeId: "S14", tactic: "BREAK_ORDER" },
    });

    expect(presented.category).toBe("TACTIC");
    expect(presented.intensity).toBe(4);
    expect(presented.callout).toBe("1001 在 S14 发动急策，比赛节奏被强行改写");
  });

  it("extracts target node and danger mood from invalid actions", () => {
    const presented = presentEvent({
      id: "bad-action",
      type: "INVALID_ACTION_CONFLICT",
      payload: { playerId: "RED", targetNodeId: "S06", errorCode: "INVALID_ACTION_CONFLICT" },
    });

    expect(presented.category).toBe("INVALID");
    expect(presented.mood).toBe("danger");
    expect(presented.focusNodeId).toBe("S06");
    expect(presented.detail).toContain("INVALID_ACTION_CONFLICT");
  });

  it("finds the latest high-signal event and builds timeline keyframes", () => {
    const frames: ReplayFrame[] = [
      { type: "start" },
      {
        type: "round",
        round: 1,
        messages: [
          { eventId: "move", type: "MOVE_PROGRESS", payload: { playerId: 1 } },
          { eventId: "task", type: "TASK_REFRESH", payload: { taskId: "T_001", nodeId: "S03" } },
        ],
      },
      {
        type: "round",
        round: 2,
        messages: [{ eventId: "deliver", type: "DELIVER_SUCCESS", payload: { playerId: 1, score: 500 } }],
      },
    ];

    expect(latestDramaticEvent(frames[1].type === "round" ? frames[1].messages : [])?.eventId).toBe("task");
    expect(buildReplayKeyframes(frames)).toEqual([
      expect.objectContaining({ frameIndex: 1, eventId: "task", category: "TASK", intensity: 3 }),
      expect.objectContaining({ frameIndex: 2, eventId: "deliver", category: "SCORE", intensity: 5 }),
    ]);
  });
});
