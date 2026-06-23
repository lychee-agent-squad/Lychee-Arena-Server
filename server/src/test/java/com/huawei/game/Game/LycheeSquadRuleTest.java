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

class LycheeSquadRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void squadActionsRemainAllowedAfterMinRoundUntilRushStarts() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(2);
        ruleSet.getRush().getTrigger().setForceRound(100);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(0);
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).hasSize(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }
    @Test
    void squadReinforceLandsAfterDelayAndDoesNotBlockMainAction() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSquad().setDelayMinRound(3);
        ruleSet.getSquad().setDelayDivisor(3);
        ruleSet.getSquad().setDelayMaxRound(15);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 2, 7, 1));

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.SQUAD_REINFORCE)
                .targetNodeId("S10")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);
        assertThat(red.getSquadAvailable()).isEqualTo(6);
        assertThat(red.getSquadInFlight()).isEqualTo(2);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(target.getGuard().getDefense()).isEqualTo(2);
        nextRound(context);

        for (int round = 2; round <= 3; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            assertThat(target.getGuard().getDefense()).isEqualTo(2);
            nextRound(context);
        }

        appendWait(context, 4, 1001);
        appendWait(context, 4, 2002);
        playRound(context);

        assertThat(target.getGuard().getDefense()).isEqualTo(4);
        assertThat(red.getSquadInFlight()).isEqualTo(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("SQUAD_REINFORCE"));
    }
    @Test
    void multipleSquadActionsConflictAndDoNotSpendManpower() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.SQUAD_REINFORCE)
                .targetNodeId("S10")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.SQUAD_WEAKEN)
                .targetNodeId("S10")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);

        assertThat(red.getSquadAvailable()).isEqualTo(8);
        assertThat(red.getSquadInFlight()).isEqualTo(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_CONFLICT"));
    }

    @Test
    void squadClearRejectsNonObstacleTargetAtDispatchWithoutSpendingManpower() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(false);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getSquadAvailable()).isEqualTo(8);
        assertThat(red.getSquadInFlight()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBSTACLE_NOT_FOUND"));
    }

    @Test
    void squadGuardDeltaRejectsWrongGuardTargetAtDispatchWithoutSpendingManpower() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 2, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_REINFORCE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getSquadAvailable()).isEqualTo(8);
        assertThat(red.getSquadInFlight()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_FOUND"));
    }

    @Test
    void obstacleBlocksMoveUntilSquadClearLands() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSquad().setDelayMinRound(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S09");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isTrue();
        assertThat(red.getSquadAvailable()).isEqualTo(6);
        nextRound(context);

        for (int round = 3; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            assertThat(target.isHasObstacle()).isTrue();
            nextRound(context);
        }

        appendWait(context, 5, 1001);
        appendWait(context, 5, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isFalse();
        nextRound(context);

        appendMain(context, 6, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 6, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
    }
    @Test
    void squadActionUsesConfiguredEffectTypeInsteadOfActionName() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSquad().setDelayMinRound(1);
        ruleSet.getSquad().setDelayDivisor(99);
        ruleSet.getSquad().getTactics().get("SQUAD_CLEAR").setEffectType("SCOUT");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(context.getRequiredBean(LycheeTeamState.class, 1001).getScoutedNodeIds()).contains("S10");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("SQUAD_SCOUT"));
    }
}
