package com.huawei.game.message.inquire;
import java.util.LinkedList;
import java.util.List;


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

    private double moveProgress;

    private double freshness;

    private int goodFruit;

    private int badFruit;

    private boolean verified;

    private boolean delivered;

    private int totalScore;

    private Object scoreDetail;

    private int supplies;

    private int morale;
}
