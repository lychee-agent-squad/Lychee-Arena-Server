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

class LycheeForcedPassRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void passContestDoesNotInterruptDefenderExistingProcess() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S03");
        red.setCurrentProcessType("CLAIM_RESOURCE");
        red.setProcessTargetNodeId("S03");
        red.setProcessResourceType("ICE_BOX");
        red.setProcessTotalRound(3);
        red.setProcessRemainingRound(2);
        blue.setCurrentNodeId("S09");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .anySatisfy(contest -> assertThat(contest.getContestType()).isEqualTo("PASS"));
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(red.getState()).isEqualTo("PROCESSING");
    }
    @Test
    void passDefenderBusyWindowCardIsTreatedAsAbstainWithoutCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S03");
        red.setCurrentProcessType("CLAIM_RESOURCE");
        red.setProcessTargetNodeId("S03");
        red.setProcessResourceType("ICE_BOX");
        red.setProcessTotalRound(10);
        red.setProcessRemainingRound(10);
        blue.setCurrentNodeId("S09");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getGuardActionPoint()).isEqualTo(4);
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CARD_REVEAL".equals(event.getType()))
                .allSatisfy(event -> assertThat(event.getPayload()).containsEntry("redCard", "ABSTAIN"));
    }
    @Test
    void passDefenderWinRestsAttackerByInitialTimeTax() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        blue.getResources().put("PASS_TOKEN", 3);
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "YAN_DIE");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getProcessTotalRound()).isEqualTo(8);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("PASS_CONTEST_DEFENDED");
                    assertThat(event.getPayload()).containsEntry("timeTax", 35)
                            .containsEntry("restRound", 8);
                });
    }
    @Test
    void forcedPassContestWinnerStartsTaxAndGetsOneMoveThroughGuard() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.getResources().put("FAST_HORSE", 3);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("PASS");
        assertThat(blue.getState()).isEqualTo("CONTESTING");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "QIANG_XING");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(blue.getState()).isEqualTo("FORCED_PASSING");
        blue.setProcessRemainingRound(1);

        appendWait(context, 5, 1001);
        appendWait(context, 5, 2002);
        playRound(context);
        assertThat(blue.getCurrentNodeId()).isEqualTo("S10");
        assertThat(blue.getForcedPassReadyNodeId()).isNull();
        nextRound(context);

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "FORCED_PASS_REPEAT"));
    }
    @Test
    void forcedPassContestTaxUsesHigherObstacleTaxWhenGuardAlsoPresent() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(28, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.getResources().put("FAST_HORSE", 3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "QIANG_XING");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("PASS_CONTEST_WIN");
                    assertThat(event.getPayload()).containsEntry("timeTax", 28)
                            .containsEntry("blockType", "OBSTACLE");
                });
    }

    @Test
    void passContestRejectsRemoteForcedPassBeforeCreatingWindow() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S01");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", 2002)
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }

    @Test
    void forcedPassAgainstGuardOnObstacleUsesObstacleTaxType() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S03");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");
        target.setCanWindow(false);
        target.setGuard(LycheeGuardState.of("BLUE", 6, 6, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S03")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(red.getForcedPassTimeTaxRound()).isEqualTo(28);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("FORCED_PASS_START");
                    assertThat(event.getPayload())
                            .containsEntry("timeTax", 28)
                            .containsEntry("blockType", "GUARD");
                });
    }

    @Test
    void forcedPassKeepsSubmittedTaxWhenLockedGuardDefenseChangesDuringProcess() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("KEY_PASS", tax(10, 50));
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.getResources().put("FAST_HORSE", 3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 4, 7, 1));
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "QIANG_XING");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(blue.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        int submittedTotalRound = blue.getProcessTotalRound();
        int submittedTimeTaxRound = blue.getForcedPassTimeTaxRound();
        target.getGuard().setDefense(1);

        appendWait(context, 5, 1001);
        appendWait(context, 5, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(blue.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(blue.getProcessTotalRound()).isEqualTo(submittedTotalRound);
        assertThat(blue.getForcedPassTimeTaxRound()).isEqualTo(submittedTimeTaxRound);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("FORCED_PASS_RECALCULATE"));
    }

    @Test
    void forcedPassRecalculatesRemainingTaxWhenLockedGuardExpiresButObstacleRemains() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        blue.getResources().put("FAST_HORSE", 3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 4, 7, 1));
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "XIAN_GONG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(blue.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        target.getGuard().setDefense(0);

        appendWait(context, 5, 1001);
        appendWait(context, 5, 2002);
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(blue.getForcedPassTimeTaxRound()).isEqualTo(8);
        assertThat(blue.getProcessTotalRound()).isEqualTo(9);
        assertThat(blue.getProcessRemainingRound()).isEqualTo(8);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("FORCED_PASS_RECALCULATE");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("timeTax", 8)
                            .containsEntry("blockType", "OBSTACLE");
                });
    }

    @Test
    void forcedPassCancelsUnpaidTaxWhenLockedObstacleIsCleared() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setCanWindow(false);
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(red.getForcedPassTimeTaxRound()).isEqualTo(8);
        target.setHasObstacle(false);
        target.setObstacleType(null);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getForcedPassTimeTaxRound()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("FORCED_PASS_RECALCULATE");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("timeTax", 0)
                            .containsEntry("blockType", "NONE");
                });
    }
    @Test
    void forcedPassRejectsAnySecondForcedPassBeforeLeavingNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S10");
        blue.setLastForcedPassNodeId("S10");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S09");
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S09")
                .build());
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "FORCED_PASS_REPEAT"));
    }

    @Test
    void forcedPassRejectsCurrentNodeTarget() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        LycheeNodeState current = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        current.setHasObstacle(true);
        current.setObstacleType("PASS_CROWD");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }

    @Test
    void forcedPassAgainstObstaclePaysTaxWithoutClearingObstacle() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S10");
        assertThat(red.getProcessTotalRound()).isGreaterThan(8);
        assertThat(red.getProcessRemainingRound()).isEqualTo(red.getProcessTotalRound() - 1);
        assertThat(target.isHasObstacle()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("FORCED_PASS_START");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("timeTax", 8);
                })
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("OBSTACLE_CLEAR"));
        red.setProcessRemainingRound(1);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(red.getForcedPassReadyNodeId()).isNull();
        assertThat(target.isHasObstacle()).isTrue();
    }

    @Test
    void obstacleForcedPassLocksAreScopedPerTeam() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S09");
        blue.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(blue.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY"));
    }

    @Test
    void passWindowDrawGrantsNoPassRightAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getForcedPassReadyNodeId()).isNull();
        assertThat(blue.getForcedPassReadyNodeId()).isNull();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getProcessTotalRound()).isEqualTo(3);
        assertThat(blue.getProcessRemainingRound()).isEqualTo(3);
    }
}
