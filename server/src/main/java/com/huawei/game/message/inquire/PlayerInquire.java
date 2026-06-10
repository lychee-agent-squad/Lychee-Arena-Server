package com.huawei.game.message.inquire;
import com.huawei.game.Game.LycheeBuffState;

import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;


import lombok.Getter;
import lombok.Setter;
/**
 * @FileName PlayerInquire
 * @Description 玩家建模
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class PlayerInquire {
    private int playerId;

    private int camp;

    private String teamId;

    private String playerName;

    private boolean online;

    private String state;

    private String currentNodeId;

    private String nextNodeId;

    private String routeEdgeId;

    private String routeType;

    private double moveProgress;

    private int moveProgressRound;

    private int currentEdgeCost;

    private int edgeProgressPermille;

    private int edgeProgressMs;

    private int edgeTotalMs;

    private double freshness;

    private int goodFruit;

    private int badFruit;

    private boolean verified;

    private boolean delivered;

    private boolean retired;

    private int retiredRound;

    private int missingActionRounds;

    private int illegalActionCount;

    private int penaltyScore;

    private boolean breakOrderReady;

    private int rushTacticUsedCount;

    private ProcessInquire currentProcess;

    private int frozenGoodFruit;

    private int squadAvailable;

    private int squadInFlight;

    private int guardActionPoint;

    private Map<String, Integer> resources = new LinkedHashMap<>();

    private List<LycheeBuffState> buffs = new LinkedList<>();

    private int totalScore;

    private int taskScore;

    private int bountyScore;

    private Object scoreDetail;

    private int supplies;

    private int morale;
}
