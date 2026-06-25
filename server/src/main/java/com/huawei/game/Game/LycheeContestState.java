package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
public class LycheeContestState {
    /** 争夺窗口 ID。 */
    private String contestId;

    /** 争夺类型。 */
    private String contestType;

    /** 目标站点 ID。 */
    private String targetNodeId;

    /** 资源类型。 */
    private String resourceType;

    /** 皇榜任务 ID。 */
    private String taskId;

    /** 红方玩家 ID。 */
    private int redPlayerId;

    /** 蓝方玩家 ID。 */
    private int bluePlayerId;

    /** 发起玩家 ID。 */
    private int initiatorPlayerId;

    /** PASS 窗口创建时锁定的强闯时间税。 */
    private int initialTimeTaxRound;

    /** PASS 窗口创建时锁定的阻挡类型。 */
    private String initialBlockType;

    /** PASS 窗口创建时锁定的设卡归属队伍。 */
    private String initialGuardOwnerTeamId;

    /** PASS 窗口创建时锁定的设卡完成回合。 */
    private int initialGuardCompleteRound;

    /** PASS 窗口创建时锁定设卡对应的时间税。 */
    private int initialGuardTaxRound;

    /** PASS 窗口创建时是否锁定障碍。 */
    private boolean initialObstacle;

    /** PASS 窗口创建时锁定的障碍类型。 */
    private String initialObstacleType;

    /** PASS 窗口创建时锁定障碍对应的时间税。 */
    private int initialObstacleTaxRound;

    private Map<Integer, String> breakOrderCostTypes = new LinkedHashMap<>();

    private Map<Integer, String> sourceActionTypes = new LinkedHashMap<>();

    private Map<Integer, String> sourceTaskIds = new LinkedHashMap<>();

    /** 争夺当前局数。 */
    private int roundIndex = 1;

    /** 争夺总局数。 */
    private int totalRounds = 3;

    /** 红方争夺点数。 */
    private int redPoint;

    /** 蓝方争夺点数。 */
    private int bluePoint;

    /** 红方消耗数量。 */
    private int redCostCount;

    /** 蓝方消耗数量。 */
    private int blueCostCount;

    /** 截止回合。 */
    private int deadlineRound;

    /** 是否已结算。 */
    private boolean resolved;

    /** 获胜队伍 ID。 */
    private String winnerTeamId;

    /** 双方出牌记录映射表。 */
    private Map<String, String> cards = new LinkedHashMap<>();
}
