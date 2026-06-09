package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeSquadOrder {
    private String orderId;

    private String actionType;

    private int playerId;

    private String teamId;

    private String targetNodeId;

    private int manpowerCost;

    private int dispatchRound;

    private int completeRound;
}
