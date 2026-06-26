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

class LycheeSafetyPenaltyRetirementRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void safeZoneReturnToGateIgnoresGateGuardAndObstacle() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.setVerified(true);
        LycheeNodeState gate = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14");
        gate.setHasObstacle(true);
        gate.setObstacleType("PASS_CROWD");
        gate.setGuard(LycheeGuardState.of("BLUE", 4, 4, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S14");
        assertThat(gate.isHasObstacle()).isTrue();
        assertThat(gate.getGuard()).isNotNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType())
                        || "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
    }
    @Test
    void safeZoneRejectsForbiddenActionsFromRuleSet() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneForbiddenActions().add("SET_GUARD");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S15")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }

    @Test
    void safeZoneTreatsUppercaseDockAsConfiguredDockAction() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneForbiddenActions().clear();
        ruleSet.getSafety().getSafeZoneForbiddenActions().add("dock");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.DOCK)
                .targetNodeId("S15")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }

    @Test
    void safeZoneAllowedActionsRejectActionsOutsideWhitelist() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneAllowedActions().clear();
        ruleSet.getSafety().getSafeZoneAllowedActions().add("WAIT");
        ruleSet.getSafety().getSafeZoneAllowedActions().add("MOVE");
        ruleSet.getSafety().getSafeZoneForbiddenActions().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.getResources().put("ICE_BOX", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("ICE_BOX", 1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }
    @Test
    void safeZoneMoveMustTargetConfiguredReverifyNode() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneAllowedActions().clear();
        ruleSet.getSafety().getSafeZoneAllowedActions().add("DELIVER");
        ruleSet.getSafety().getSafeZoneAllowedActions().add("WAIT");
        ruleSet.getSafety().getSafeZoneAllowedActions().add("MOVE");
        ruleSet.getSafety().setReverifyNodeId("S10");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S15");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }
    @Test
    void illegalActionsAfterFreeCountApplyConfiguredPenaltyToDeliveryScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setIllegalFreeCount(1);
        ruleSet.getPenalty().setIllegalPenaltyPerAction(3);
        ruleSet.getPenalty().setIllegalPenaltyCap(5);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        for (int round = 1; round <= 4; round++) {
            appendMain(context, round, 1001, RoleAction.builder()
                    .action(ActionType.MOVE)
                    .build());
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(red.getIllegalActionCount()).isEqualTo(4);
        assertThat(red.getPenaltyScore()).isEqualTo(5);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 5, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 5, 2002);
        playRound(context);

        assertThat(red.getScoreDetail().getPenalty()).isEqualTo(5);
        assertThat(red.getTotalScore()).isEqualTo(red.getScoreDetail().getTotal());
    }
    @Test
    void postDeliverForbiddenActionAppliesPenaltyAndUpdateScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        int deliveredScore = red.getTotalScore();
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getPenaltyScore()).isEqualTo(7);
        assertThat(red.getScoreDetail().getPenalty()).isEqualTo(7);
        assertThat(red.getTotalScore()).isEqualTo(deliveredScore - 7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }
    @Test
    void postDeliverMoveActionAppliesPenaltyAndDoesNotMove() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        int deliveredScore = red.getTotalScore();
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S09")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(red.getPenaltyScore()).isEqualTo(7);
        assertThat(red.getScoreDetail().getPenalty()).isEqualTo(7);
        assertThat(red.getTotalScore()).isEqualTo(deliveredScore - 7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }
    @Test
    void repeatedDeliverAfterDeliveryReturnsRejectedEventWithoutPenalty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        int deliveredScore = red.getTotalScore();
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getPenaltyScore()).isZero();
        assertThat(red.getTotalScore()).isEqualTo(deliveredScore);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("playerId", 1001)
                            .containsEntry("errorCode", "ALREADY_DELIVERED");
                })
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }
    @Test
    void postDeliverSquadActionAppliesPenaltyAndDoesNotDispatch() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);
        int squadBefore = red.getSquadAvailable();

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S03")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getSquadAvailable()).isEqualTo(squadBefore);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).isEmpty();
        assertThat(red.getPenaltyScore()).isEqualTo(7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("SQUAD_DISPATCH"));
    }
    @Test
    void missingActionsWarnAndRetireByConfiguredRounds() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRetirement().setWarningAfterMissingRounds(2);
        ruleSet.getRetirement().setRetireAfterMissingRounds(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        matchState.getNodes().get("S10").setGuard(LycheeGuardState.of("RED", 4, 7, 1));
        LycheeSquadOrder squadOrder = new LycheeSquadOrder();
        squadOrder.setOrderId("SQ_RETIRE");
        squadOrder.setPlayerId(1001);
        squadOrder.setTeamId("RED");
        squadOrder.setActionType(ActionType.SQUAD_SCOUT.name());
        squadOrder.setTargetNodeId("S10");
        squadOrder.setCompleteRound(99);
        matchState.getSquadOrders().add(squadOrder);
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId("C_RETIRE");
        contest.setContestType("PASS");
        contest.setTargetNodeId("S10");
        contest.setRedPlayerId(1001);
        contest.setBluePlayerId(2002);
        contest.setDeadlineRound(99);
        matchState.getActiveContests().add(contest);

        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(1);
        nextRound(context);

        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(2);
        assertThat(red.isRetired()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("DISCONNECT_WARNING"));
        nextRound(context);

        appendWait(context, 3, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(3);
        assertThat(red.isRetired()).isTrue();
        assertThat(red.isOnline()).isFalse();
        assertThat(red.getState()).isEqualTo("RETIRED");
        assertThat(matchState.getSquadOrders()).isEmpty();
        assertThat(matchState.getNodes().get("S10").getGuard().getDefense()).isZero();
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("PLAYER_RETIRED"));
    }
    @Test
    void retirementDuringResourceContestAwardsWindowRightToRemainingTeam() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRetirement().setWarningAfterMissingRounds(1);
        ruleSet.getRetirement().setRetireAfterMissingRounds(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        matchState.getNodes().get("S07").getResourceStock().put("FAST_HORSE", 1);

        LycheeContestState contest = new LycheeContestState();
        contest.setContestId("C_RESOURCE_RETIRE");
        contest.setContestType("RESOURCE");
        contest.setTargetNodeId("S07");
        contest.setResourceType("FAST_HORSE");
        contest.setRedPlayerId(1001);
        contest.setBluePlayerId(2002);
        contest.setDeadlineRound(99);
        matchState.getActiveContests().add(contest);

        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isRetired()).isTrue();
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(blue.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(blue.getProcessTargetNodeId()).isEqualTo("S07");
        assertThat(blue.getProcessResourceType()).isEqualTo("FAST_HORSE");
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(matchState.getNodes().get("S07").getResourceStock()).containsEntry("FAST_HORSE", 1);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(blue.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(matchState.getNodes().get("S07").getResourceStock()).containsEntry("FAST_HORSE", 0);
    }
    @Test
    void serverGeneratedWaitCountsAsMissingActionButClientWaitDoesNot() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRetirement().setWarningAfterMissingRounds(2);
        ruleSet.getRetirement().setRetireAfterMissingRounds(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        GameActions serverWait = new GameActions();
        serverWait.setRound(1);
        serverWait.setPlayerId(1001);
        serverWait.setServerGeneratedMissingAction(true);
        serverWait.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        context.getRequiredBean(GameRoundManager.class).appendActions(serverWait);
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(1);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isZero();
        assertThat(red.isRetired()).isFalse();
    }
    @Test
    void taskClaimWhileOpponentProcessingSameTaskIsRejectedAsObjectBusyWithoutIllegalPenalty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_BUSY_TASK", "STATION_PROCESS", "S07", 4, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_BUSY", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "TASK:" + task.getTaskId())
                        .containsEntry("ownerPlayerId", 1001));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }
}
