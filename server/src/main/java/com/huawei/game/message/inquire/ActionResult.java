package com.huawei.game.message.inquire;

import lombok.Getter;
import lombok.Setter;

/**
 * 当前状态帧里公开的上一个 Tick 动作结算结果。
 */
@Getter
@Setter
public class ActionResult {
    private int round;

    private int playerId;

    private String action;

    private boolean accepted;

    private String result;

    private String errorCode;

    private String message;
}
