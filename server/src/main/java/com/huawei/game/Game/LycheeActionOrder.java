package com.huawei.game.Game;

import com.huawei.game.config.GameConfig;
import com.huawei.game.model.GameActions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Deterministic neutral ordering for same-round scans.
 */
final class LycheeActionOrder {
    private LycheeActionOrder() {
    }

    static List<GameActions> orderedActions(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                            int round, String salt) {
        if (actionMap == null || actionMap.isEmpty()) {
            return Collections.emptyList();
        }
        List<GameActions> ordered = new ArrayList<>();
        for (GameActions actions : actionMap.values()) {
            if (actions != null) {
                ordered.add(actions);
            }
        }
        ordered.sort(Comparator.comparingInt(GameActions::getPlayerId));
        if (shouldReverse(gameContext, round, salt)) {
            Collections.reverse(ordered);
        }
        return ordered;
    }

    private static boolean shouldReverse(GameContext gameContext, int round, String salt) {
        long seed = Optional.ofNullable(gameContext)
                .flatMap(context -> context.getBean(GameConfig.class))
                .map(GameConfig::getSeed)
                .orElse(0L);
        long stableSalt = stableSalt(salt);
        return Math.floorMod(seed + round + stableSalt, 2L) == 1L;
    }

    private static long stableSalt(String salt) {
        String value = Objects.toString(salt, "");
        long hash = 1125899906842597L;
        for (int i = 0; i < value.length(); i++) {
            hash = 31L * hash + value.charAt(i);
        }
        return hash;
    }
}
