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

class LycheeResourceWindowContestRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void resourceContestResolvesAfterThreeWindowCards() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("RESOURCE");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S07");
        assertThat(red.getProcessResourceType()).isEqualTo("FAST_HORSE");
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        for (int round = 5; round <= 7; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }
        assertThat(red.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 0);
    }
    @Test
    void resourceClaimWhileOpponentProcessingSameResourceCreatesLateContest() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("CONTESTING");
        assertThat(blue.getState()).isEqualTo("CONTESTING");
        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .singleElement()
                .satisfies(contest -> {
                    assertThat(contest.getContestType()).isEqualTo("RESOURCE");
                    assertThat(contest.getTargetNodeId()).isEqualTo("S07");
                    assertThat(contest.getResourceType()).isEqualTo("FAST_HORSE");
                    assertThat(contest.getRedPlayerId()).isEqualTo(1001);
                    assertThat(contest.getBluePlayerId()).isEqualTo(2002);
                });
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }
    @Test
    void equalWindowPointsDrawEvenWhenBlueHasBetterState() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.setFreshness(70.0D);
        red.setGoodFruit(80);
        blue.setFreshness(95.0D);
        blue.setGoodFruit(100);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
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

        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07");
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getRedPoint()).isEqualTo(contest.getBluePoint());
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(node.getResourceStock()).containsEntry("FAST_HORSE", 1);
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }
    @Test
    void repeatedResourceWindowDrawsStopCreatingNewContestsAfterRetryLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        LycheeContestState firstContest = playResourceDrawContest(context, 1, "S07", "FAST_HORSE");
        playWaitRounds(context, 5, 7);
        LycheeContestState secondContest = playResourceDrawContest(context, 8, "S07", "FAST_HORSE");
        playWaitRounds(context, 12, 14);

        appendMain(context, 15, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 15, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(secondContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "WINDOW_DRAW_RETRY_LIMIT"));
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
    }
    @Test
    void resourceWindowDrawSuppressesRepeatOnlyAfterConfiguredDrawLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(12);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        LycheeContestState firstContest = playResourceDrawContest(context, 1, "S07", "FAST_HORSE");
        playWaitRounds(context, 5, 7);

        appendMain(context, 8, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 8, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState secondContest = lastContest(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(secondContest).isNotSameAs(firstContest);
        assertThat(secondContest.isResolved()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CONTEST_REPEAT_SUPPRESSED".equals(event.getType()))
                .isEmpty();
        nextRound(context);

        playDrawWindowCards(context, 8, secondContest);
        playWaitRounds(context, 12, 14);

        appendMain(context, 15, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 15, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(secondContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CONTEST_REPEAT_SUPPRESSED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("contestType", "RESOURCE")
                        .containsEntry("targetNodeId", "S07")
                        .containsEntry("resourceType", "FAST_HORSE"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "WINDOW_DRAW_RETRY_LIMIT"));
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();

        nextRound(context);
        playWaitRounds(context, 16, 27);

        appendMain(context, 28, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 28, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(3);
        assertThat(lastContest(context).isResolved()).isFalse();
        assertThat(lastContest(context).getContestType()).isEqualTo("RESOURCE");
        assertThat(lastContest(context).getTargetNodeId()).isEqualTo("S07");
        assertThat(lastContest(context).getResourceType()).isEqualTo("FAST_HORSE");
    }
    @Test
    void multipleWindowCardsConflictAndAbstainForThatBeat() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        GameActions redCards = new GameActions();
        redCards.setRound(2);
        redCards.setPlayerId(1001);
        redCards.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contest.getContestId())
                .card("BING_ZHENG")
                .build());
        redCards.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contest.getContestId())
                .card("QIANG_XING")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redCards);
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(red.getGuardActionPoint()).isEqualTo(4);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_CONFLICT"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "ABSTAIN");
                });
    }

    @Test
    void validWindowCardBeatsAbstainForEachBeat() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.setGuardActionPoint(3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.getRedPoint()).isEqualTo(3);
        assertThat(contest.getBluePoint()).isZero();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
    }

    @Test
    void xianGongBeatsYanDieAccordingToDesignTable() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.getResources().put("PASS_TOKEN", 1);
        blue.setGoodFruit(1);
        blue.setFreshness(100.0D);
        LycheeContestState contest = activeContest("C_RESOURCE", "RESOURCE", "S07");
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(contest);

        appendWindow(context, 1, 1001, contest.getContestId(), "YAN_DIE");
        appendWindow(context, 1, 2002, contest.getContestId(), "XIAN_GONG");
        playRound(context);

        assertThat(contest.getRedPoint()).isZero();
        assertThat(contest.getBluePoint()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "YAN_DIE")
                            .containsEntry("blueCard", "XIAN_GONG")
                            .containsEntry("winner", "BLUE");
                });
    }

    @Test
    void xianGongCannotSpendFrozenGoodFruitReservedByBreakOrder() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.getResources().put("PASS_TOKEN", 1);
        blue.setGoodFruit(1);
        blue.setFreshness(100.0D);
        blue.setFrozenGoodFruit(1);
        LycheeContestState contest = activeContest("C_GATE", "GATE", "S10");
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(contest);

        appendWindow(context, 1, 1001, contest.getContestId(), "YAN_DIE");
        appendWindow(context, 1, 2002, contest.getContestId(), "XIAN_GONG");
        playRound(context);

        assertThat(blue.getGoodFruit()).isEqualTo(1);
        assertThat(blue.getFrozenGoodFruit()).isEqualTo(1);
        assertThat(contest.getBlueCostCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("playerId", 2002)
                            .containsEntry("errorCode", "RESOURCE_NOT_ENOUGH");
                })
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("blueCard", "ABSTAIN");
                });
    }

    @Test
    void multipleWindowCardsForDifferentContestsConflictAndAbstainAllWindows() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeContestState resourceContest = activeContest("C_RESOURCE", "RESOURCE", "S07");
        resourceContest.setResourceType("FAST_HORSE");
        LycheeContestState passContest = activeContest("C_PASS", "PASS", "S10");
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(resourceContest);
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(passContest);

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(resourceContest.getContestId())
                .card("BING_ZHENG")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(passContest.getContestId())
                .card("XIAN_GONG")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);

        assertThat(resourceContest.getRedPoint()).isZero();
        assertThat(passContest.getRedPoint()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("INVALID_ACTION");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("errorCode", "INVALID_ACTION_CONFLICT");
                });
    }
    @Test
    void windowCardCostNotEnoughReportsResourceErrorAndAbstains() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "YAN_DIE");
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("playerId", 1001)
                            .containsEntry("errorCode", "RESOURCE_NOT_ENOUGH");
                })
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "ABSTAIN");
                });
    }
    @Test
    void qiangXingIsFreeWhenHorseBuffIsActiveInCurrentLogic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.getResources().put("FAST_HORSE", 1);
        LycheeBuffState horseBuff = new LycheeBuffState();
        horseBuff.setType("FAST_HORSE");
        horseBuff.setRemainingRound(5);
        red.getBuffs().add(horseBuff);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "QIANG_XING");
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(red.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(contest.getRedCostCount()).isEqualTo(0);
    }
    @Test
    void qiangXingIsFreeWhenRushSpeedBuffIsActive() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeBuffState rushSpeed = new LycheeBuffState();
        rushSpeed.setType("RUSH_SPEED");
        rushSpeed.setRemainingRound(5);
        red.getBuffs().add(rushSpeed);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "QIANG_XING");
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(contest.getRedCostCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("INVALID_ACTION"))
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "QIANG_XING");
                });
    }
    @Test
    void multiMainActionCreatesWindowContestFromFirstActionInCurrentLogic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S09")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());

        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(1);
    }
    @Test
    void resourceContestOnlyStartsForValidSameNodeClaims() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "NOT_AT_TARGET_NODE"));
    }
    @Test
    void resourceWindowWinnerDoesNotCompleteHorseTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_HORSE_WINDOW", "WIN_HORSE_WINDOW", "S07", 4, 15);
        template.getRequiredResourceTypes().add("FAST_HORSE");
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_HORSE_WINDOW", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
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
        assertThat(task.isCompleted()).isFalse();
        assertThat(red.getTaskScore()).isZero();
    }
    @Test
    void resourceWindowDrawLeavesResourceAvailableAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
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

        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07");
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(node.getResourceStock()).containsEntry("FAST_HORSE", 1);
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CONTEST_DRAW");
                    assertThat(event.getPayload()).containsEntry("contestId", contest.getContestId())
                            .containsEntry("resourceType", "FAST_HORSE")
                            .containsEntry("restRound", 3);
                })
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("WINDOW_EXTREME_TIE"));
    }
    @Test
    void windowDrawRestPreventsImmediateRepeatedContestDeadlock() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState firstContest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendMain(context, 5, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 5, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getState()).isEqualTo("RESTING");
        assertThat(blue.getState()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
    }
    @Test
    void equalWindowPointsDrawEvenWhenOneSidePaidMoreWindowCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.setGuardActionPoint(3);
        blue.setGuardActionPoint(1);
        LycheeBuffState blueRushSpeed = new LycheeBuffState();
        blueRushSpeed.setType("RUSH_SPEED");
        blueRushSpeed.setRemainingRound(5);
        blue.getBuffs().add(blueRushSpeed);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "BING_ZHENG");
        appendWindow(context, 2, 2002, contest.getContestId(), "QIANG_XING");
        playRound(context);
        nextRound(context);

        appendWindow(context, 3, 1001, contest.getContestId(), "BING_ZHENG");
        appendWindow(context, 3, 2002, contest.getContestId(), "BING_ZHENG");
        playRound(context);
        nextRound(context);

        appendWindow(context, 4, 1001, contest.getContestId(), "XIAN_GONG");
        appendWindow(context, 4, 2002, contest.getContestId(), "QIANG_XING");
        playRound(context);
        nextRound(context);

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(contest.getRedCostCount()).isEqualTo(3);
        assertThat(contest.getBlueCostCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("WINDOW_EXTREME_TIE"));
    }
    @Test
    void windowCardCostUsesConfiguredWindowCostResourceEffect() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.ResourceEffect customCost = new LycheeRuleSet.ResourceEffect();
        customCost.setEffectType("WINDOW_COST");
        ruleSet.getResourceEffects().put("CUSTOM_PERMIT", customCost);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.getResources().put("CUSTOM_PERMIT", 3);
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "YAN_DIE");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getResources()).containsEntry("CUSTOM_PERMIT", 0);
        assertThat(contest.getRedCostCount()).isEqualTo(3);
    }
}
