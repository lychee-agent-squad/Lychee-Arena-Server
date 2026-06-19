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
    /** 玩家 ID。 */
    private int playerId;

    /** 玩家名称。 */
    private String playerName;

    /** 阵营。 */
    private int camp;

    /** 是否在线。 */
    private boolean online = true;

    /** 是否已送达宫宴。 */
    private boolean delivered;

    /** 是否已退赛。 */
    private boolean retired;

    /** 送达回合。 */
    private int deliverRound;

    /** 进度比例。 */
    private double progress;

    /** 荔枝新鲜度。 */
    private double freshness;

    /** 好果数量。 */
    private int goodFruit;

    /** 坏果数量。 */
    private int badFruit;

    /** 皇榜任务分。 */
    private int taskScore;

    /** 悬赏分。 */
    private int bountyScore;

    /** 主要选择路线。 */
    private String mainRoute;

    /** 官道移动回合数。 */
    private int roadRounds;

    /** 水路移动回合数。 */
    private int waterRounds;

    /** 山路移动回合数。 */
    private int mountainRounds;

    /** 支路移动回合数。 */
    private int branchRounds;

    /** 路线切换次数。 */
    private int routeSwitchCount;

    /** 各路线任务得分。 */
    private String routeTaskScore;

    /** 各路线资源领取次数。 */
    private String routeResourceCount;

    /** 总分。 */
    private int totalScore;

    /** 扣分。 */
    private int penaltyScore;

    /** 得分明细。 */
    private Object scoreDetail;

    /**
     * 兼容旧字段，等同于 totalScore。
     */
    private int totalGold;

    /**
     * 交付耗时。
     */
    private int timeRound;

    /** 结束回合。 */
    private int overRound;
}
