package com.huawei.game.message.inquire;

import lombok.Getter;
import lombok.Setter;

/**
 * 主车队当前读条信息，例如朱雀门验核。
 */
@Getter
@Setter
public class ProcessInquire {
    /** 新版处理动作名，例如 VERIFY_GATE、CLAIM_TASK、CLEAR。 */
    private String action;

    /** 当前被读条占用的公共对象 key，例如 GATE:S14、TASK:T_001。 */
    private String objectKey;

    /** 关联的皇榜任务 ID，仅任务读条存在。 */
    private String taskId;

    /** 关联的资源类型，仅资源领取读条存在。 */
    private String resourceType;

    /** 读条启动回合。 */
    private int startedRound;

    /** 新版剩余回合字段，与 remainingRound 同值。 */
    private int remainRound;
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
