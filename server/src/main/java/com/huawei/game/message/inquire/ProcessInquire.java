package com.huawei.game.message.inquire;

import lombok.Getter;
import lombok.Setter;

/**
 * 主车队当前读条信息，例如朱雀门验核。
 */
@Getter
@Setter
public class ProcessInquire {
    private String type;

    private String targetNodeId;

    private int remainingRound;

    private int totalRound;

    private double progress;
}
