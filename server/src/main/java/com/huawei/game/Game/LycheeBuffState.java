package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeBuffState {
    /** 类型标识。 */
    private String type;

    /** 剩余回合。 */
    private int remainingRound;

    /** 移动倍率。 */
    private double moveMultiplier = 1.0D;

    /** 新鲜度损耗倍率。 */
    private double freshnessMultiplier = 1.0D;

    /** 创建移动增益状态。 */
    public static LycheeBuffState moveBuff(String type, int remainingRound, double moveMultiplier) {
        LycheeBuffState buff = new LycheeBuffState();
        buff.setType(type);
        buff.setRemainingRound(remainingRound);
        buff.setMoveMultiplier(moveMultiplier);
        return buff;
    }
}
