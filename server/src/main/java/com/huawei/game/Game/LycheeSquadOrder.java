package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeSquadOrder {
    /** 小分队指令 ID。 */
    private String orderId;

    /** 动作类型。 */
    private String actionType;

    /** 玩家 ID。 */
    private int playerId;

    /** 队伍 ID。 */
    private String teamId;

    /** 目标站点 ID。 */
    private String targetNodeId;

    /** 人力消耗。 */
    private int manpowerCost;

    /** 派出回合。 */
    private int dispatchRound;

    /** 完成回合。 */
    private int completeRound;
}
