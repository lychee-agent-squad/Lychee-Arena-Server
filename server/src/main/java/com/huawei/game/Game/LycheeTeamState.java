package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 荔枝争运战队伍
 */
@Getter
@Setter
public class LycheeTeamState {
    /** 玩家 ID。 */
    private int playerId;

    /** 玩家名称。 */
    private String playerName;

    /** 阵营。 */
    private CampType camp = CampType.NONE;

    /** 是否在线。 */
    private boolean online = true;

    /** 当前状态。 */
    private String state = "IDLE";

    /** 当前站点 ID。 */
    private String currentNodeId;

    /** 下一站点 ID。 */
    private String nextNodeId;

    /** 当前路线边 ID。 */
    private String routeEdgeId;

    /** 当前路线类型。 */
    private String routeType;

    /** 本结算帧实际用于鲜度损耗的移动路线类型。 */
    private String freshnessRouteTypeThisRound;

    /** 移动进度回合数。 */
    private int moveProgressRound;

    /** 当前路线移动成本。 */
    private int currentEdgeCost;

    /** 移动进度比例。 */
    private double moveProgress;

    /** 路线进度千分比。 */
    private int edgeProgressPermille;

    /** 路线已推进毫秒数。 */
    private int edgeProgressMs;

    /** 路线总毫秒数。 */
    private int edgeTotalMs;

    /** 荔枝新鲜度。 */
    private double freshness = 100.0D;

    /** 好果数量。 */
    private int goodFruit = 100;

    /** 坏果数量。 */
    private int badFruit;

    /** 下一档新鲜度阈值。 */
    private int nextFreshnessThreshold = 90;

    /** 是否完成验果。 */
    private boolean verified;

    /** 是否已送达宫宴。 */
    private boolean delivered;

    /** 是否已退赛。 */
    private boolean retired;

    /** 送达回合。 */
    private int deliverRound;

    /** 总分。 */
    private int totalScore;

    /** 皇榜任务分。 */
    private int taskScore;

    /** 悬赏分。 */
    private int bountyScore;

    /** 各路线移动回合数。 */
    private Map<String, Integer> routeRounds = new LinkedHashMap<>();

    /** 各路线完成任务得分。 */
    private Map<String, Integer> routeTaskScore = new LinkedHashMap<>();

    /** 各路线领取资源次数。 */
    private Map<String, Integer> routeResourceCount = new LinkedHashMap<>();

    /** 主路线切换次数。 */
    private int routeSwitchCount;

    /** 上一次计入统计的路线。 */
    private String lastRouteStatType;

    /** 得分明细。 */
    private LycheeScoreDetail scoreDetail = new LycheeScoreDetail();

    /** 非法动作次数。 */
    private int illegalActionCount;

    /** 非法动作扣分。 */
    private int illegalPenaltyScore;

    /** 送达后等待扣分。 */
    private int postDeliverPenaltyScore;

    /** 扣分。 */
    private int penaltyScore;

    /** 缺失动作回合数。 */
    private int missingActionRounds;

    /** 退赛回合。 */
    private int retiredRound;

    /** 当前处理类型。 */
    private String currentProcessType;

    /** 当前处理目标站点 ID。 */
    private String processTargetNodeId;

    /** 处理剩余回合。 */
    private int processRemainingRound;

    /** 处理总回合。 */
    private int processTotalRound;

    /** 当前读条启动回合，用于下发 currentProcess.startedRound。 */
    private int processStartedRound;

    /** 处理中的资源类型。 */
    private String processResourceType;

    /** 处理中的皇榜任务 ID。 */
    private String processTaskId;

    /** 处理中的防御值。 */
    private int processDefense;

    /** 已准备强闯的关隘站点 ID。 */
    private String forcedPassReadyNodeId;

    /** 上次强闯的站点 ID。 */
    private String lastForcedPassNodeId;

    /** 当前强闯锁定的时间税回合数。 */
    private int forcedPassTimeTaxRound;

    /** 当前强闯锁定的基础路程回合数。 */
    private int forcedPassRouteRound;

    /** 当前强闯锁定的设卡归属队伍。 */
    private String forcedPassLockedGuardOwnerTeamId;

    /** 当前强闯锁定的设卡完成回合，用于识别是否仍是同一张设卡。 */
    private int forcedPassLockedGuardCompleteRound;

    /** 当前强闯锁定设卡在提交时对应的时间税。 */
    private int forcedPassLockedGuardTaxRound;

    /** 当前强闯是否锁定了障碍。 */
    private boolean forcedPassLockedObstacle;

    /** 当前强闯锁定的障碍类型。 */
    private String forcedPassLockedObstacleType;

    /** 当前强闯锁定障碍在提交时对应的时间税。 */
    private int forcedPassLockedObstacleTaxRound;

    /** 冰鉴保护的好果数量。 */
    private int frozenGoodFruit;

    /** 可用小分队数量。 */
    private int squadAvailable = 8;

    /** 执行中的小分队数量。 */
    private int squadInFlight;

    /** 设卡行动点。 */
    private int guardActionPoint = 4;

    /** 是否已使用宫宴冲刺战术。 */
    private boolean rushTacticUsed;

    /** 已使用宫宴冲刺战术次数。 */
    private int rushTacticUsedCount;

    /** 是否已准备破令。 */
    private boolean breakOrderReady;

    /** 是否完成冲刺追溯任务。 */
    /** 资源持有表。 */
    private Map<String, Integer> resources = new LinkedHashMap<>();

    /** 增益状态列表。 */
    private List<LycheeBuffState> buffs = new ArrayList<>();

    /** 已探路站点集合。 */
    private Set<String> scoutedNodeIds = new HashSet<>();

    /** 当前仍可触发减时的己方探路标记，按节点保存 FIFO 队列。 */
    private Map<String, List<LycheeScoutMarker>> scoutMarkers = new LinkedHashMap<>();

    /** 当前主读条已经锁定使用的探路标记节点。 */
    private String currentScoutMarkerNodeId;

    /** 已完成本次停留所需处理的站点集合，离开后重新进入会清除。 */
    private Set<String> processedNodeIds = new HashSet<>();

    public void setGoodFruit(int goodFruit) {
        this.goodFruit = Math.max(0, goodFruit);
        if (this.goodFruit == 0) {
            setFreshness(0.0D);
        }
    }

    public void setFreshness(double freshness) {
        this.freshness = BigDecimal.valueOf(freshness).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
