package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeBountyState {
    private String bountyId;

    private String bountyType;

    private String nodeId;

    private String ownerTeamId;

    private String triggerReason;

    private int triggerRound;

    private int cooldownUntilRound;

    private int rewardScore;

    private String rewardResourceType;

    private boolean active = true;

    private boolean completed;

    private int winnerPlayerId;
}
