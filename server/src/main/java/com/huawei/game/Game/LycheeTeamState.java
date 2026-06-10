package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    private String routeType;

    private int moveProgressRound;

    private int currentEdgeCost;

    private double moveProgress;

    private int edgeProgressPermille;

    private int edgeProgressMs;

    private int edgeTotalMs;

    private double freshness = 100.0D;

    private int goodFruit = 100;

    private int badFruit;

    private int nextFreshnessThreshold = 90;

    private boolean verified;

    private boolean delivered;

    private boolean retired;

    private int deliverRound;

    private int totalScore;

    private int taskScore;

    private int bountyScore;

    private LycheeScoreDetail scoreDetail = new LycheeScoreDetail();

    private int illegalActionCount;

    private int illegalPenaltyScore;

    private int postDeliverPenaltyScore;

    private int penaltyScore;

    private int missingActionRounds;

    private int retiredRound;

    private String currentProcessType;

    private String processTargetNodeId;

    private int processRemainingRound;

    private int processTotalRound;

    private String processResourceType;

    private String processTaskId;

    private int processDefense;

    private String forcedPassReadyNodeId;

    private String lastForcedPassNodeId;

    private int frozenGoodFruit;

    private int squadAvailable = 8;

    private int squadInFlight;

    private int guardActionPoint = 4;

    private boolean rushTacticUsed;

    private int rushTacticUsedCount;

    private boolean breakOrderReady;

    private boolean rushRetroTaskCompleted;

    private Map<String, Integer> resources = new LinkedHashMap<>();

    private List<LycheeBuffState> buffs = new ArrayList<>();

    private Set<String> scoutedNodeIds = new HashSet<>();
}
