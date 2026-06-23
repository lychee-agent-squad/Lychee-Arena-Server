package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 己方探路标记，用于在后续适用读条开始时锁定减时效果。
 */
@Getter
@Setter
public class LycheeScoutMarker {
    /** 标记作用的目标节点。 */
    private String nodeId;

    /** 自然过期回合，超过该回合后不再生效。 */
    private int expireRound;

    /** 剩余可成功触发次数。 */
    private int remainingTriggers;

    /** 本标记可减少的读条回合数。 */
    private int processReduceRound;
}
