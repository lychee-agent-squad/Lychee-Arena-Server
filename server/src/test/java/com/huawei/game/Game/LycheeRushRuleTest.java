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

class LycheeRushRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void rushSpeedConsumesGoodFruitAndPreventsSecondRushTactic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_SPEED)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isEqualTo(98);
        assertThat(red.getBuffs()).anySatisfy(buff -> {
            assertThat(buff.getType()).isEqualTo("RUSH_SPEED");
            assertThat(buff.getRemainingRound()).isEqualTo(15);
            assertThat(buff.getMoveMultiplier()).isEqualTo(0.7D);
            assertThat(buff.getFreshnessMultiplier()).isEqualTo(1.25D);
        });
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }

    @Test
    void rushSpeedUsedWhileMovingAppliesToThisRoundProgress() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S01");
        red.setNextNodeId("S02");
        red.setRouteEdgeId("E01");
        red.setRouteType("ROAD");
        red.setEdgeTotalMs(2000);
        red.setState("MOVING");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_SPEED)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isEqualTo(98);
        assertThat(red.getEdgeProgressMs()).isEqualTo(1300);
        assertThat(red.getBuffs()).anySatisfy(buff -> assertThat(buff.getType()).isEqualTo("RUSH_SPEED"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("MOVE_PROGRESS");
                    assertThat(event.getPayload()).containsEntry("edgeProgressMs", 1300);
                })
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVING_ACTION_FORBIDDEN"));
    }

    @Test
    void rushSpeedPreventsHorseResourceUseWithoutConsumingHorse() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.getResources().put("FAST_HORSE", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_SPEED)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("FAST_HORSE")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(red.getBuffs()).anySatisfy(buff -> assertThat(buff.getType()).isEqualTo("RUSH_SPEED"));
        assertThat(red.getBuffs()).noneSatisfy(buff -> assertThat(buff.getType()).isEqualTo("FAST_HORSE"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "HORSE_BUFF_CONFLICT"));
    }
    @Test
    void rushPhasePersistsAfterTriggerWithoutTaskRefreshCompatibility() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(100);
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(0);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getTemplates().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .isEmpty();
        nextRound(context);

        red.setCurrentNodeId("S01");
        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("RUSH_TACTIC_USE"));
    }
    @Test
    void rushPhaseTriggersByTheoreticalRemainingDeliveryRound() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(100);
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(0);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("RUSH_START"));
    }
    @Test
    void rushGateRangeUsesRouteDistanceInsteadOfNodeCoordinateDistance() {
        GameContext context = createContext(defaultConfig(), nearCoordinateLongRouteGateMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(10);
        ruleSet.getRush().getTrigger().setForceRound(50);
        ruleSet.getRush().getTrigger().setGateNodeId("S14");
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(1);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(0);
        ruleSet.getResources().clear();
        context.putBean(ruleSet);
        keeper.init(context);

        assertThat(LycheeGameRoleKeeper.isRushPhase(context, 10)).isFalse();
    }
    @Test
    void rushRemainingDeliveryTriggerStillWaitsForMinRound() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(390);
        ruleSet.getRush().getTrigger().setForceRound(450);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(100);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }
    @Test
    void rushMaxTacticsPerTeamAllowsConfiguredSecondTactic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getRush().setMaxTacticsPerTeam(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getRushTacticUsedCount()).isEqualTo(2);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }
    @Test
    void verifyGateIsRejectedBeforeRushPhase() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(390);
        ruleSet.getRush().getTrigger().setForceRound(450);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.isVerified()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("INVALID_ACTION");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("errorCode", "INVALID_ACTION_TYPE");
                });
    }
    @Test
    void breakOrderReducesNextVerifyGateRoundFromRuleSet() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");
        red.setBadFruit(2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getBadFruit()).isZero();
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND");
                    assertThat(event.getPayload()).containsEntry("costType", "BAD_FRUIT");
                });
    }
    @Test
    void breakOrderUsesBadFruitFallbackWhenGoodFruitIsNotEnough() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        red.setGoodFruit(0);
        red.setBadFruit(2);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 3, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isZero();
        assertThat(target.getGuard().getDefense()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND");
                    assertThat(event.getPayload()).containsEntry("costType", "BAD_FRUIT");
                });
    }
    @Test
    void breakOrderBoundOnVerifyGateConsumesTacticImmediately() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(red.getGoodFruit()).isEqualTo(99);
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND");
                    assertThat(event.getPayload()).containsEntry("bindAction", "VERIFY_GATE")
                            .containsEntry("costType", "GOOD_FRUIT");
                });
    }
    @Test
    void breakOrderAddsConfiguredAttackBonusToNextBreakGuard() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 5, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(target.getGuard().getDefense()).isEqualTo(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("breakOrderAttackBonus", 3));
    }
    @Test
    void breakOrderCannotBindWindowCard() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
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
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contest.getContestId())
                .card("BING_ZHENG")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWindow(context, 2, 2002, contest.getContestId(), "QIANG_XING");
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(contest.getRedPoint()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND"))
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RUSH_TACTIC_INVALID_BINDING"));
    }
    @Test
    void rushTriggerDoesNotChangeDeliveredTeamScoreDetail() {
        GameContext context = createContext(defaultConfig(), taskScheduleMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(2);
        ruleSet.getRush().getTrigger().setForceRound(2);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(0);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getTemplates().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.DELIVER)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        int totalBeforeRush = red.getTotalScore();
        assertThat(red.getScoreDetail().getTasks()).isZero();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getTaskScore()).isZero();
        assertThat(red.getScoreDetail().getTasks()).isZero();
        assertThat(red.getTotalScore()).isEqualTo(totalBeforeRush);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }
}
