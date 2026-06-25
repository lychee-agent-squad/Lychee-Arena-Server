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

class LycheeGateWindowContestRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void sameRoundVerifyGateBeforeRushDoesNotCreateGateContest() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(390);
        ruleSet.getRush().getTrigger().setForceRound(450);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }
    @Test
    void verifyGateBusyRejectsOpponentStartingSameGateReadBar() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        red.setCurrentProcessType("VERIFY_GATE");
        red.setProcessTargetNodeId("S14");
        red.setProcessRemainingRound(3);
        red.setProcessTotalRound(6);
        blue.setCurrentNodeId("S14");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("errorCode", "OBJECT_BUSY");
                });
    }
    @Test
    void breakOrderBoundGateWindowDrawDoesNotConsumeTacticOrFruit() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        red.setBadFruit(2);
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getBadFruit()).isEqualTo(2);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND"));
    }
    @Test
    void breakOrderBoundGateWindowWinConsumesAndReducesVerifyRound() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        red.setBadFruit(2);
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(red.getBadFruit()).isZero();
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("bindAction", "VERIFY_GATE")
                        .containsEntry("costType", "BAD_FRUIT"));
    }

    @Test
    void gateWindowBreakOrderDoesNotDowngradeToNormalVerifyWhenFrozenGoodFruitTurnsBad() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        red.setGoodFruit(1);
        red.setBadFruit(0);
        red.setFreshness(90.01D);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getBreakOrderCostTypes()).containsEntry(1001, "GOOD_FRUIT");
        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isZero();
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", 1001)
                        .containsEntry("errorCode", "RESOURCE_NOT_ENOUGH"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("GATE_CONTEST_WIN"));
    }

    @Test
    void gateContestWinnerStartsVerifyGateProcessAfterThreeWindowCards() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        blue.getResources().put("FAST_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("GATE");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getState()).isEqualTo("VERIFYING");
        assertThat(blue.getCurrentProcessType()).isNull();
    }
    @Test
    void processNodesOverrideArbitratesSameRoundGateReadBarConflict() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getProcess().setVerifyGateRound(6);
        ruleSet.getProcessNodes().add(processNode("S14", "VERIFY", 2, false));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").isCanWindow()).isFalse();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        List<LycheeTeamState> verifying = Arrays.asList(red, blue)
                .stream()
                .filter(state -> "VERIFY_GATE".equals(state.getCurrentProcessType()))
                .collect(Collectors.toList());
        List<LycheeTeamState> idle = Arrays.asList(red, blue)
                .stream()
                .filter(state -> state.getCurrentProcessType() == null)
                .collect(Collectors.toList());
        assertThat(verifying).hasSize(1);
        assertThat(verifying.get(0).getProcessTotalRound()).isEqualTo(2);
        assertThat(idle).hasSize(1);
        assertThat(idle.get(0).getProcessTotalRound()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "GATE:S14")
                        .containsEntry("ownerPlayerId", verifying.get(0).getPlayerId())
                        .containsEntry("ownerProcessType", "VERIFY_GATE"));
    }
    @Test
    void gateWindowDrawCancelsVerifyAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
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
        assertThat(red.isVerified()).isFalse();
        assertThat(blue.isVerified()).isFalse();
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }
    @Test
    void gateDrawRetrySuppressionUsesShortCooldownAndAllowsRetryAfterSixRounds() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getWindow().setDrawRepeatSuppressRound(18);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        appendMain(context, 1, 2002, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        playRound(context);
        LycheeContestState firstContest = lastContest(context);
        nextRound(context);
        playDrawWindowCards(context, 1, firstContest);
        playWaitRounds(context, 5, 10);

        appendMain(context, 11, 1001, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        appendMain(context, 11, 2002, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .hasSize(1)
                .allSatisfy(contest -> assertThat(contest.getContestType()).isEqualTo("GATE"));
    }
}
