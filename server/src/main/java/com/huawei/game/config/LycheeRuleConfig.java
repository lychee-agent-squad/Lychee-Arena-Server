package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;

/**
 * 荔枝争运战第一版可调规则参数。
 */
@Getter
@Setter
public class LycheeRuleConfig {
    /**
     * 初始好果数量。
     */
    private int initialGoodFruit = 100;

    /**
     * 初始鲜度，按 0-100 计。
     */
    private double initialFreshness = 100.0D;

    /**
     * 移动中每 Tick 鲜度损耗。
     */
    private double movingFreshnessLoss = 0.5D;

    /**
     * 等待/非法动作等非移动状态每 Tick 鲜度损耗。
     */
    private double waitingFreshnessLoss = 0.2D;

    private int deliveryScore = 300;

    private int goodFruitScore = 220;

    private int freshnessScore = 220;

    private int timeScore = 140;

    /**
     * 好果转坏果阈值步长：90、80、70...
     */
    private int freshnessThresholdStep = 10;
}
