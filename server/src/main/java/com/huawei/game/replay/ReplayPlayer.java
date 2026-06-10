package com.huawei.game.replay;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
/**
 * @FileName ReplayPlayer
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayPlayer {
    private Integer camp;

    private Integer id;

    private String version;

    private String name;

    private Integer playerId;

    private String teamId;

    private boolean online = true;

    private String state;

    private String currentNodeId;

    private String nextNodeId;

    private String routeEdgeId;

    private int edgeProgressPermille;

    private int edgeProgressMs;

    private int edgeTotalMs;

    private double freshness;

    private int goodFruit;

    private int badFruit;

    private boolean verified;

    private boolean delivered;

    private boolean retired;

    private int deliverRound;

    private int totalScore;

    private int taskScore;

    private int bountyScore;

    private Object scoreDetail;

    private int penaltyScore;

    private boolean breakOrderReady;

    private int totalKilled;

    private ReplayDashboard dashboard;

    private List<ReplayObject> objs = new ArrayList<>();

    /**
     * 粮草数
     */
    private int totalGold;

    /**
     * 士气值
     */
    private int morale;

    /**
     * 占领进度
     */
    private double progress;

    /**
     * 每一百回合由玩家自己选择一个buff
     */
    private String buff;
}
