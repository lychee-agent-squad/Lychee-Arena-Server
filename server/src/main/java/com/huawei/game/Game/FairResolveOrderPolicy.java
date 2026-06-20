package com.huawei.game.Game;

import com.huawei.game.config.GameConfig;
import com.huawei.game.model.GameActions;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 使用对局 seed、回合号和结算阶段生成可复现的公平顺序。
 */
public class FairResolveOrderPolicy implements ResolveOrderPolicy {
    @Override
    public List<LycheeTeamState> teamsInIdentityOrderForSnapshot(GameContext gameContext) {
        return gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .sorted(Comparator.comparingInt(LycheeTeamState::getPlayerId))
                .collect(Collectors.toList());
    }

    @Override
    public List<LycheeTeamState> teamsInResolveOrder(GameContext gameContext, ResolvePhase phase, int round) {
        return teamsInResolveOrder(gameContext, phase, round, null);
    }

    @Override
    public List<LycheeTeamState> teamsInResolveOrder(GameContext gameContext, ResolvePhase phase, int round,
                                                     String objectKey) {
        Objects.requireNonNull(phase, "phase");
        List<LycheeTeamState> states = teamsInIdentityOrderForSnapshot(gameContext);
        applyResolveDirection(gameContext, states, phase, round, objectKey);
        return states;
    }

    @Override
    public List<Integer> playerIdsInIdentityOrderForSnapshot(Collection<Integer> playerIds) {
        return playerIds.stream()
                .filter(Objects::nonNull)
                .sorted()
                .collect(Collectors.toList());
    }

    @Override
    public List<Integer> playerIdsInResolveOrder(GameContext gameContext, Collection<Integer> playerIds,
                                                 ResolvePhase phase, int round) {
        return playerIdsInResolveOrder(gameContext, playerIds, phase, round, null);
    }

    @Override
    public List<Integer> playerIdsInResolveOrder(GameContext gameContext, Collection<Integer> playerIds,
                                                 ResolvePhase phase, int round, String objectKey) {
        Objects.requireNonNull(phase, "phase");
        List<Integer> ids = playerIdsInIdentityOrderForSnapshot(playerIds);
        applyResolveDirection(gameContext, ids, phase, round, objectKey);
        return ids;
    }

    @Override
    public List<GameActions> actionsInIdentityOrderForSnapshot(Map<Integer, GameActions> actionsByPlayerId) {
        return actionsByPlayerId.values()
                .stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                .collect(Collectors.toList());
    }

    @Override
    public List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionsByPlayerId,
                                                   ResolvePhase phase, int round) {
        return actionsInResolveOrder(gameContext, actionsByPlayerId, phase, round, null);
    }

    @Override
    public List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionsByPlayerId,
                                                   ResolvePhase phase, int round, String objectKey) {
        if (actionsByPlayerId == null || actionsByPlayerId.isEmpty()) {
            return Collections.emptyList();
        }
        return playerIdsInResolveOrder(gameContext, actionsByPlayerId.keySet(), phase, round, objectKey)
                .stream()
                .map(actionsByPlayerId::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private <T> void applyResolveDirection(GameContext gameContext, List<T> ordered, ResolvePhase phase, int round,
                                           String objectKey) {
        if (ordered.size() <= 1) {
            return;
        }
        long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
        if (Math.floorMod(seed + round + phase.orderSalt() + stableObjectHash(objectKey), 2L) == 1L) {
            Collections.reverse(ordered);
        }
    }

    private long stableObjectHash(String objectKey) {
        if (objectKey == null || objectKey.trim().isEmpty()) {
            return 0L;
        }
        return objectKey.hashCode();
    }
}
