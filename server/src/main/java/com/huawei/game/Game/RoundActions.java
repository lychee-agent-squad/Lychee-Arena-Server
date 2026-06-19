package com.huawei.game.Game;

import com.huawei.game.model.GameActions;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 当前回合动作集合。规则结算应通过 ResolveOrderPolicy 读取顺序。
 */
public final class RoundActions {
    private static final RoundActions EMPTY = new RoundActions(Collections.emptyMap());

    private final Map<Integer, GameActions> byPlayerId;

    private RoundActions(Map<Integer, GameActions> byPlayerId) {
        this.byPlayerId = new LinkedHashMap<>(byPlayerId);
    }

    public static RoundActions of(Map<Integer, GameActions> actionsByPlayerId) {
        if (actionsByPlayerId == null || actionsByPlayerId.isEmpty()) {
            return EMPTY;
        }
        return new RoundActions(actionsByPlayerId);
    }

    public boolean isEmpty() {
        return byPlayerId.isEmpty();
    }

    public Optional<GameActions> getByPlayerId(int playerId) {
        return Optional.ofNullable(byPlayerId.get(playerId));
    }

    public GameActions getOrNull(int playerId) {
        return byPlayerId.get(playerId);
    }

    public List<GameActions> inResolveOrder(GameContext gameContext, ResolvePhase phase, int round,
                                            ResolveOrderPolicy orderPolicy) {
        return orderPolicy.actionsInResolveOrder(gameContext, byPlayerId, phase, round);
    }

    public List<GameActions> inIdentityOrderForSnapshot(ResolveOrderPolicy orderPolicy) {
        return orderPolicy.actionsInIdentityOrderForSnapshot(byPlayerId);
    }
}
