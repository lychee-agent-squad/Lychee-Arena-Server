package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LycheeResolveOrderDeterminismRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void mainActionResolveOrderUsesPolicyInsteadOfFixedPlayerIdFirstMover() {
        GameConfig config = defaultConfig();
        config.setSeed(0L);
        GameContext context = createContext(config, phase3Map());
        keeper.init(context);
        ResolveOrderPolicy policy = LycheeGameRoleKeeper.resolveOrderPolicy(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        List<Integer> roundOneOrder = context.getRequiredBean(LycheeRoundEvents.class).getEvents()
                .stream()
                .filter(event -> "WAIT".equals(event.getType()))
                .map(event -> ((Number) event.getPayload().get("playerId")).intValue())
                .collect(Collectors.toList());

        nextRound(context);
        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        List<Integer> roundTwoOrder = context.getRequiredBean(LycheeRoundEvents.class).getEvents()
                .stream()
                .filter(event -> "WAIT".equals(event.getType()))
                .map(event -> ((Number) event.getPayload().get("playerId")).intValue())
                .collect(Collectors.toList());

        assertThat(roundOneOrder).containsExactlyElementsOf(
                policy.playerIdsInResolveOrder(context, Arrays.asList(1001, 2002),
                        ResolvePhase.MAIN_ACTION, 1));
        assertThat(roundTwoOrder).containsExactlyElementsOf(
                policy.playerIdsInResolveOrder(context, Arrays.asList(1001, 2002),
                        ResolvePhase.MAIN_ACTION, 2));
    }
    @Test
    void sameSeedAndActionsProduceSameRuleSnapshot() {
        Map<String, Object> first = playDeterministicScenario(20260609L);
        Map<String, Object> second = playDeterministicScenario(20260609L);

        assertThat(second).isEqualTo(first);
    }
}
