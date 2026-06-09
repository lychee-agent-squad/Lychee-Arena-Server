package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 第一版基础得分明细。
 */
@Getter
@Setter
public class LycheeScoreDetail {
    private int delivery;

    private int goodFruit;

    private int freshness;

    private int time;

    private int tasks;

    private int bounty;

    private int penalty;

    private int total;
}
