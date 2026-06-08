package com.huawei.game.Game;

/**
 * @FileName CampType
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public enum CampType {
    NONE(-1),
    RED(0),
    BLUE(1),
    NEUTRAL(2);

    private int id;

    CampType(int id) {
        this.id = id;
    }

    public int getId() {
        return id;
    }

    public CampType enemyCampType() {
        if (this == RED) {
            return BLUE;
        }
        if (this == BLUE) {
            return RED;
        }
        return NONE;
    }
}
