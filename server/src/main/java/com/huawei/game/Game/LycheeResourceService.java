package com.huawei.game.Game;

import com.huawei.game.config.LycheeRuleSet;

import java.util.Map;
import java.util.Objects;

/**
 * 统一处理资源类型的加减与消耗校验。
 */
class LycheeResourceService {

    /**
     * 给资源桶增加指定数量资源。
     */
    static void incrementResource(Map<String, Integer> resources, String resourceType, int amount) {
        resources.put(resourceType, resources.getOrDefault(resourceType, 0) + amount);
    }

    /**
     * 扣减资源桶中的资源，结果不低于 0，避免负数库存导致后续逻辑判断异常。
     */
    static void decrementResource(Map<String, Integer> resources, String resourceType, int amount) {
        resources.put(resourceType, Math.max(0, resources.getOrDefault(resourceType, 0) - amount));
    }

    /**
     * 根据效果类型消耗一个可用资源。
     *
     * 遍历玩家背包中>0的资源，命中目标效果即扣减并返回 true；否则返回 false。
     */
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
