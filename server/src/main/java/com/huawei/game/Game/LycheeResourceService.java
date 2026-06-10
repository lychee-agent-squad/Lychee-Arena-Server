package com.huawei.game.Game;

import com.huawei.game.config.LycheeRuleSet;

import java.util.Map;
import java.util.Objects;

/**
 * Shared inventory operations for resources carried by teams or stocked on nodes.
 */
class LycheeResourceService {

    static void incrementResource(Map<String, Integer> resources, String resourceType, int amount) {
        resources.put(resourceType, resources.getOrDefault(resourceType, 0) + amount);
    }

    static void decrementResource(Map<String, Integer> resources, String resourceType, int amount) {
        // Keep zero-count entries because existing replay/state assertions expose depleted resources as 0 stock.
        resources.put(resourceType, Math.max(0, resources.getOrDefault(resourceType, 0) - amount));
    }

    static boolean consumeResourceByEffect(GameContext gameContext, LycheeTeamState state, String effectType) {
        for (Map.Entry<String, Integer> entry : state.getResources().entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            LycheeRuleSet.ResourceEffect effect = LycheeGameRoleKeeper.ruleSet(gameContext)
                    .getResourceEffects()
                    .get(entry.getKey());
            if (effect != null && Objects.equals(effectType, effect.getEffectType())) {
                decrementResource(state.getResources(), entry.getKey(), 1);
                return true;
            }
        }
        return false;
    }
}
