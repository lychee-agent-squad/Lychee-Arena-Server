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
    /** 玩家 ID。 */
    private int playerId;

    /** 阵营。 */
    private int camp;

    /** 队伍 ID。 */
    private String teamId;

    /** 玩家名称。 */
    private String playerName;

    /** 是否在线。 */
    private boolean online;

    /** 当前状态。 */
    private String state;

    /** 当前站点 ID。 */
    private String currentNodeId;

    /** 下一站点 ID。 */
    private String nextNodeId;

    /** 当前路线边 ID。 */
    private String routeEdgeId;

    /** 当前路线类型。 */
    private String routeType;

    /** 移动进度比例。 */
    /** 主车队在当前路线边上的推进方向：NONE、FORWARD、PAUSED。 */
    private String moveDirection = "NONE";

    private double moveProgress;

    /** 移动进度回合数。 */
    private int moveProgressRound;

    /** 当前路线移动成本。 */
    private int currentEdgeCost;

    /** 路线进度千分比。 */
    private int edgeProgressPermille;

    /** 路线已推进毫秒数。 */
    private int edgeProgressMs;

    /** 路线总毫秒数。 */
    private int edgeTotalMs;

    /** 荔枝新鲜度。 */
    private double freshness;

    /** 好果数量。 */
    private int goodFruit;

    /** 坏果数量。 */
    private int badFruit;

    /** 是否完成验果。 */
    private boolean verified;

    /** 是否已送达宫宴。 */
    private boolean delivered;

    /** 是否已退赛。 */
    private boolean retired;

    /** 退赛回合。 */
    private int retiredRound;

    /** 缺失动作回合数。 */
    private int missingActionRounds;

    /** 非法动作次数。 */
    private int illegalActionCount;

    /** 扣分。 */
    private int penaltyScore;

    /** 是否已准备破令。 */
    private boolean breakOrderReady;

    /** 已使用宫宴冲刺战术次数。 */
    private int rushTacticUsedCount;

    /** 当前处理。 */
    private ProcessInquire currentProcess;

    /** 冰鉴保护的好果数量。 */
    private int frozenGoodFruit;

    /** 可用小分队数量。 */
    private int squadAvailable;

    /** 执行中的小分队数量。 */
    private int squadInFlight;

    /** 设卡行动点。 */
    private int guardActionPoint;

    /** 资源持有表。 */
    private Map<String, Integer> resources = new LinkedHashMap<>();

    /** 增益状态列表。 */
    private List<LycheeBuffState> buffs = new LinkedList<>();

    /** 总分。 */
    private int totalScore;

    /** 皇榜任务分。 */
    private int taskScore;

    /** 悬赏分。 */
    private int bountyScore;

    /** 得分明细。 */
    private Object scoreDetail;

    /** 补给数量。 */
    private int supplies;

    /** 士气。 */
    private int morale;
}
