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

class LycheeActionRejectionRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void iceBoxCannotRestoreFreshnessAfterItFallsToZero() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setFreshness(0.0D);
        red.getResources().put("ICE_BOX", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getFreshness()).isZero();
        assertThat(red.getResources()).containsEntry("ICE_BOX", 1);
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RESOURCE_NOT_USABLE"));
    }
    @Test
    void restingRejectsNonWaitAndSquadActionsButStillCountsDown() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentProcessType("RESTING");
        red.setProcessTargetNodeId(red.getCurrentNodeId());
        red.setProcessTotalRound(2);
        red.setProcessRemainingRound(2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).isEmpty();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RESTING_ACTION_FORBIDDEN"));
    }
    @Test
    void publicBusinessRejectionsDoNotIncreaseIllegalPenalty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RESOURCE_NOT_ENOUGH"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }
    @Test
    void multipleMainActionsConflictAndFallBackToWait() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S01")
                .resourceType("ICE_BOX")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S01");
        assertThat(red.getState()).isEqualTo("WAITING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_CONFLICT"));
    }

    @Test
    void nodeActionsWhileMovingDoNotStartWindowContest() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S03");
        red.setNextNodeId("S07");
        red.setRouteEdgeId("E04");
        red.setState("MOVING");
        blue.setCurrentNodeId("S03");
        blue.setNextNodeId("S07");
        blue.setRouteEdgeId("E04");
        blue.setState("MOVING");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S03")
                .resourceType("ICE_BOX")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S03")
                .resourceType("ICE_BOX")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVING_ACTION_FORBIDDEN"));
    }
}
