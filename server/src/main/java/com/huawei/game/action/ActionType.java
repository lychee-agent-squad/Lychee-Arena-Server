package com.huawei.game.action;

public enum ActionType {
    WAIT,
    MOVE,
    DELIVER,
    VERIFY_GATE,
    SET_GUARD,
    BREAK_GUARD,
    FORCED_PASS,
    CLAIM_RESOURCE,
    USE_RESOURCE,
    CLAIM_TASK,
    CLEAR,
    PROCESS,
    SQUAD_SCOUT,
    SQUAD_CLEAR,
    SQUAD_REINFORCE,
    SQUAD_WEAKEN,
    WINDOW_CARD,
    RUSH_SPEED,
    RUSH_PROTECT,
    BREAK_ORDER,
    DOCK,
    dock;

    public boolean isDockAction() {
        return this == DOCK || this == dock;
    }

    public boolean isProcessAction() {
        return this == PROCESS || isDockAction();
    }
}
