package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
public class LycheeContestState {
    private String contestId;

    private String contestType;

    private String targetNodeId;

    private String resourceType;

    private String taskId;

    private int redPlayerId;

    private int bluePlayerId;

    private int initiatorPlayerId;

    private int roundIndex = 1;

    private int totalRounds = 3;

    private int redPoint;

    private int bluePoint;

    private int redCostCount;

    private int blueCostCount;

    private int deadlineRound;

    private boolean resolved;

    private String winnerTeamId;

    private Map<String, String> cards = new LinkedHashMap<>();
}
