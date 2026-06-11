package com.huawei.game.message.inquire;

import lombok.Getter;
import lombok.Setter;

/**
 * 主车队当前读条信息，例如朱雀门验核。
 */
@Getter
@Setter
public class ProcessInquire {
    /** 类型标识。 */
    private String type;

    /** 目标站点 ID。 */
    private String targetNodeId;

    /** 剩余回合。 */
    private int remainingRound;

    /** 总回合数。 */
    private int totalRound;

    /** 进度比例。 */
    private double progress;
}
