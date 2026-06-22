package com.huawei.game.replay;
import lombok.Getter;
import lombok.Setter;

/**
 * @FileName ReplayPlayer
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayPlayer {
    /** 阵营。 */
    private Integer camp;

    /** 标识 ID。 */
    private Integer id;

    /** 客户端版本号。 */
    private String version;

    /** 名称。 */
    private String name;

    /** 玩家 ID。 */
    private Integer playerId;

    /** 队伍 ID。 */
    private String teamId;

    /** 是否在线。 */
    private boolean online = true;

    /** 当前状态。 */
    private String state;

    /** 当前站点 ID。 */
    private String currentNodeId;

    /** 下一站点 ID。 */
    private String nextNodeId;

    /** 当前路线边 ID。 */
    private String routeEdgeId;

    /** 路线进度千分比。 */
    /** 主车队在当前路线边上的推进方向。 */
    private String moveDirection = "NONE";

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

    /** 送达回合。 */
    private int deliverRound;

    /** 总分。 */
    private int totalScore;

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

    /** 得分明细。 */
    private Object scoreDetail;

    /** 扣分。 */
    private int penaltyScore;

    /** 是否已准备破令。 */
    private boolean breakOrderReady;

    /** 淘汰总数。 */
    private int totalKilled;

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
