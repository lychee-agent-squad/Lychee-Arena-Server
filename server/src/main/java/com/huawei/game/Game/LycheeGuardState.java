package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeGuardState {
    /** 归属队伍 ID。 */
    private String ownerTeamId;

    /** 防御值。 */
    private int defense;

    private int initialDefense;

    /** 最大防御值。 */
    private int maxDefense;

    /** 完成回合。 */
    private int completeRound;

    /** 存在回合数。 */
    private int ageRound;

    /** 创建对应领域对象实例。 */
    public static LycheeGuardState of(String ownerTeamId, int defense, int maxDefense, int completeRound) {
        LycheeGuardState guard = new LycheeGuardState();
        guard.setOwnerTeamId(ownerTeamId);
        guard.setDefense(defense);
        guard.setInitialDefense(defense);
        guard.setMaxDefense(maxDefense);
        guard.setCompleteRound(completeRound);
        return guard;
    }

    /** 判断是否是否生效。 */
    public boolean isActive() {
        return ownerTeamId != null && defense > 0;
    }
}
