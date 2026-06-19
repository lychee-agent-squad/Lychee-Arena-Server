package com.huawei.game.Game;

/**
 * 会影响状态变更或收益分配的结算阶段。
 */
public enum ResolvePhase {
    MAIN_ACTION(0),
    RESOURCE_CONTEST(1),
    TASK_CONTEST(2),
    OBSTACLE_CONTEST(3),
    GATE_CONTEST(4),
    DOCK_CONTEST(5),
    PASS_CONTEST(6),
    WINDOW_CARD(7),
    SQUAD_ACTION(8),
    OBJECT_LOCK(9),
    MESSAGE_DISPATCH(10),
    MISSING_ACTION_FILL(11);

    private final int orderSalt;

    ResolvePhase(int orderSalt) {
        this.orderSalt = orderSalt;
    }

    int orderSalt() {
        return orderSalt;
    }
}
