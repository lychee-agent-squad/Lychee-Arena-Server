package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 荔枝争运战第一版队伍运行态。
 */
@Getter
@Setter
public class LycheeTeamState {
    private int playerId;

    private String playerName;

    private CampType camp = CampType.NONE;

    private boolean online = true;

    private String state = "IDLE";

    private String currentNodeId;

    private String nextNodeId;

    private String routeEdgeId;

    private int moveProgressRound;

    private int currentEdgeCost;

    private double moveProgress;

    private double freshness = 100.0D;

    private int goodFruit = 100;

    private int badFruit;

    private int nextFreshnessThreshold = 90;

    private boolean verified;

    private boolean delivered;

    private int deliverRound;

    private int totalScore;

    private LycheeScoreDetail scoreDetail = new LycheeScoreDetail();
}
