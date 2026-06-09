package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeGuardState {
    private String ownerTeamId;

    private int defense;

    private int maxDefense;

    private int completeRound;

    private int ageRound;

    public static LycheeGuardState of(String ownerTeamId, int defense, int maxDefense, int completeRound) {
        LycheeGuardState guard = new LycheeGuardState();
        guard.setOwnerTeamId(ownerTeamId);
        guard.setDefense(defense);
        guard.setMaxDefense(maxDefense);
        guard.setCompleteRound(completeRound);
        return guard;
    }

    public boolean isActive() {
        return ownerTeamId != null && defense > 0;
    }
}
