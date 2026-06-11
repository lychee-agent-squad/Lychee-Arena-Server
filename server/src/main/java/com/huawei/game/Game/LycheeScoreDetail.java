package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 第一版基础得分明细。
 */
@Getter
@Setter
public class LycheeScoreDetail {
    /** 送达基础分。 */
    private int delivery;

    /** 好果数量。 */
    private int goodFruit;

    /** 荔枝新鲜度。 */
    private int freshness;

    /** 时间分。 */
    private int time;

    /** 皇榜任务列表。 */
    private int tasks;

    /** 悬赏分。 */
    private int bounty;

    /** 扣分。 */
    private int penalty;

    /** 总计。 */
    private int total;
}
