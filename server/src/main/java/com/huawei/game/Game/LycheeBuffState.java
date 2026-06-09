package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeBuffState {
    private String type;

    private int remainingRound;

    private double moveMultiplier = 1.0D;

    private double freshnessMultiplier = 1.0D;

    public static LycheeBuffState moveBuff(String type, int remainingRound, double moveMultiplier) {
        LycheeBuffState buff = new LycheeBuffState();
        buff.setType(type);
        buff.setRemainingRound(remainingRound);
        buff.setMoveMultiplier(moveMultiplier);
        return buff;
    }
}
