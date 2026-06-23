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

class LycheeObstacleRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void t04ClaimAndClearSameObstacleArbitratesWithoutClearingTarget() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_CLEAR", "CLEAR_OBSTACLE", "S10", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S09");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S10");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");
        LycheeTaskState task = addTask(context, template, "TASK_CLEAR_LOCK", "S10", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .singleElement()
                .satisfies(contest -> {
                    assertThat(contest.getContestType()).isEqualTo("OBSTACLE");
                    assertThat(contest.getTargetNodeId()).isEqualTo("S10");
                    assertThat(contest.getSourceActionTypes()).containsEntry(1001, ActionType.CLAIM_TASK.name())
                            .containsEntry(2002, ActionType.CLEAR.name());
                });
        assertThat(context.getRequiredBean(LycheeTeamState.class, 1001).getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeTeamState.class, 2002).getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
    }
    @Test
    void obstacleNodeSetGuardUsesObstacleCapAndZeroBaseCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setHasObstacle(true);
        node.setObstacleType("ROCKFALL");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(2)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        LycheeGuardState guard = node.getGuard();
        assertThat(guard).isNotNull();
        assertThat(guard.getDefense()).isEqualTo(5);
        assertThat(guard.getMaxDefense()).isEqualTo(5);
        assertThat(red.getGoodFruit()).isEqualTo(98);
    }
    @Test
    void mainClearUsesConfiguredFrozenCostAndReadBar() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        red.setGoodFruit(3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(red.getCurrentProcessType()).isEqualTo("CLEAR_OBSTACLE");
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isEqualTo(1);
        assertThat(red.getGoodFruit()).isEqualTo(3);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(red.getGoodFruit()).isEqualTo(2);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("OBSTACLE_CLEAR");
                    assertThat(event.getPayload()).containsEntry("action", ActionType.CLEAR.name());
                });
    }
    @Test
    void mainClearCanBankruptWhenFreshnessConsumesFrozenCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        red.setGoodFruit(1);
        red.setFreshness(90.01D);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("COST_BANKRUPT");
        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("COST_BANKRUPT");
                    assertThat(event.getPayload()).containsEntry("processType", "CLEAR_OBSTACLE");
                });
    }
    @Test
    void mainClearActionUsesObstacleClearActionsFromRuleSet() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("OBSTACLE_CLEAR"));
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
    }
    @Test
    void obstacleContestWinnerClearsObstacleWithoutSubmitOrderBias() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(3);
        ruleSet.getObstacles().setMainClearGoodFruitCost(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S09");
        blue.setCurrentNodeId("S09");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("OBSTACLE");
        assertThat(target.isHasObstacle()).isTrue();
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("CLEAR_OBSTACLE");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S10");
        assertThat(target.isHasObstacle()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("OBSTACLE_CONTEST_WIN"));
        playWaitRounds(context, 5, 7);
        assertThat(target.isHasObstacle()).isFalse();
    }
    @Test
    void initSeedsConfiguredObstacleCandidatesWithDeterministicTypes() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getCandidateNodeIds().add("S10");
        ruleSet.getObstacles().getTypes().add("ROCKFALL");
        context.putBean(ruleSet);

        keeper.init(context);

        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        assertThat(node.isHasObstacle()).isTrue();
        assertThat(node.getObstacleType()).isEqualTo("ROCKFALL");
    }
    @Test
    void nonCleanerPaysResidualTaxWhenUsingRecentlyClearedObstacleNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(0);
        ruleSet.getObstacles().setResidualPassTaxRound(6);
        ruleSet.getObstacles().setResidualPassTaxDurationRound(30);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S09");
        blue.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(target.getResidualPassTaxOwnerPlayerId()).isEqualTo(1001);
        assertThat(target.getResidualPassTaxUntilRound()).isEqualTo(32);
        nextRound(context);

        appendWait(context, 3, 1001);
        appendMain(context, 3, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(blue.getNextNodeId()).isEqualTo("S10");
        assertThat(blue.getEdgeTotalMs()).isEqualTo(7000);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("OBSTACLE_RESIDUAL_TAX");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("clearedByPlayerId", 1001)
                            .containsEntry("extraRound", 6);
                });
    }
    @Test
    void cleanerDoesNotPayResidualTaxForOwnClearedObstacleNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(0);
        ruleSet.getObstacles().setResidualPassTaxRound(6);
        ruleSet.getObstacles().setResidualPassTaxDurationRound(30);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isFalse();
        nextRound(context);

        appendMain(context, 3, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 3, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", 1001)
                        .containsEntry("extraRound", 6));
    }
}
