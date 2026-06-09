package com.huawei.game.Game;

import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 游戏结束时的玩家结算数据。
 */
@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GameOverPlayer {
    private int playerId;

    private String playerName;

    private int camp;

    private boolean online = true;

    private boolean delivered;

    private boolean retired;

    private int deliverRound;

    private double progress;

    private double freshness;

    private int goodFruit;

    private int badFruit;

    private int taskScore;

    private int bountyScore;

    private int totalScore;

    private int penaltyScore;

    private Object scoreDetail;

    /**
     * 兼容旧字段，第一版中等同于 totalScore。
     */
    private int totalGold;

    /**
     * 兼容旧字段，第一版暂不使用。
     */
    private int soldierNum;

    /**
     * 兼容旧字段，第一版中可用 deliverRound 表达交付耗时。
     */
    private int timeRound;

    private int overRound;
}
