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

    /** 标识 ID。 */
    private int id;

    /** 创建对象实例。 */
    CampType(int id) {
        this.id = id;
    }

    /** 获取标识 ID。 */
    public int getId() {
        return id;
    }

    /** 获取敌对阵营。 */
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
