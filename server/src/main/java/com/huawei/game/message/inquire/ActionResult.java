package com.huawei.game.message.inquire;

import lombok.Getter;
import lombok.Setter;

/**
 * 当前状态帧里公开的上一个 Tick 动作结算结果。
 */
@Getter
@Setter
public class ActionResult {
    /** 回合号。 */
    private int round;

    /** 玩家 ID。 */
    private int playerId;

    /** 动作类型。 */
    private String action;

    /** 动作是否被接受。 */
    private boolean accepted;

    /** 结果。 */
    private String result;

    /** 错误码。 */
    private String errorCode;

    /** 消息内容。 */
    private String message;
}
