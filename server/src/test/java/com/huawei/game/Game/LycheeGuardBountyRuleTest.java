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

class LycheeGuardBountyRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void moveBlockedByGuardIsBusinessRejectAndDoesNotCreateBountyPressure() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(pass.getGuardBlockCount()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVE_BLOCKED_BY_GUARD"));
    }
    @Test
    void guardBlocksEnemyMoveUntilBreakGuardClearsDefense() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S10");
        blue.setCurrentNodeId("S09");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S10")
                .extraGoodFruit(1)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);
        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }
        LycheeGuardState guard = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10").getGuard();
        assertThat(guard.getOwnerTeamId()).isEqualTo("RED");
        assertThat(guard.getDefense()).isEqualTo(4);

        appendWait(context, 5, 1001);
        appendMain(context, 5, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        playRound(context);
        assertThat(blue.getCurrentNodeId()).isEqualTo("S09");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVE_BLOCKED_BY_GUARD"));
        nextRound(context);

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        playRound(context);
        assertThat(guard.getDefense()).isEqualTo(0);
    }
    @Test
    void breakGuardRejectsRemoteTargetAndKeepsGuardUnchanged() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S01");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        playRound(context);

        assertThat(pass.getGuard().getDefense()).isEqualTo(4);
        assertThat(blue.getGoodFruit()).isEqualTo(100);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }
    @Test
    void breakGuardRejectsMissingEnemyGuardWithoutNoOpBreakEvent() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(blue.getGoodFruit()).isEqualTo(100);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_FOUND"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("GUARD_BREAK"));
    }

    @Test
    void setGuardRejectsOutOfRangeExtraGoodFruitInsteadOfClamping() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(3)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(node.getGuard()).isNull();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "PARAM_OUT_OF_RANGE"));
    }

    @Test
    void breakGuardRejectsOutOfRangeFruitInputsInsteadOfClamping() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 7, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(3)
                .build());
        playRound(context);

        assertThat(pass.getGuard().getDefense()).isEqualTo(7);
        assertThat(blue.getGoodFruit()).isEqualTo(100);
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "PARAM_OUT_OF_RANGE"));

        nextRound(context);
        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .badFruit(3)
                .build());
        playRound(context);

        assertThat(pass.getGuard().getDefense()).isEqualTo(7);
        assertThat(blue.getBadFruit()).isZero();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "PARAM_OUT_OF_RANGE"));
    }

    @Test
    void badFruitBreakGuardUsesThreeAttackPerFruit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        blue.setBadFruit(2);
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 7, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .badFruit(2)
                .build());
        playRound(context);

        assertThat(pass.getGuard().getDefense()).isEqualTo(1);
        assertThat(blue.getBadFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("GUARD_BREAK");
                    assertThat(event.getPayload()).containsEntry("attackValue", 6)
                            .containsEntry("result", "PARTIAL");
                });
    }
    @Test
    void failedBreakGuardAttemptsCreateBountyPressure() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S01");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 6, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S02")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(node.getGuardBlockCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        nextRound(context);

        playWaitRounds(context, 2, 5);

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S02")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("BLOCK_TRIGGER"));
    }
    @Test
    void passWindowDrawCountsBlockedAttackForBountyPressure() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(1);
        ruleSet.getBounty().setKeyPassCombatTriggerCount(99);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 4, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S02")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("BLOCK_TRIGGER"));
    }
    @Test
    void passWindowDrawWithoutCardCostsCountsBlockedAttackForBountyPressure() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(1);
        ruleSet.getBounty().setKeyPassCombatTriggerCount(99);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 4, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S02")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        playDrawWindowCards(context, 1, contest);

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("BLOCK_TRIGGER"));
    }
    @Test
    void keyPassForcedPassWindowCreationCountsCombatWithoutCardCosts() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(99);
        ruleSet.getBounty().setKeyPassCombatTriggerCount(1);
        context.putBean(ruleSet);
        keeper.init(context);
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

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .anySatisfy(contest -> assertThat(contest.getContestType()).isEqualTo("PASS"));
        assertThat(node.getKeyPassCombatCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("KEY_PASS_COMBAT"));
    }

    @Test
    void nonPassWindowOnKeyPassDoesNotCountKeyPassCombat() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setKeyPassCombatTriggerCount(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 1));
        LycheeContestState contest = activeContest("C_RESOURCE_KEY_PASS", "RESOURCE", "S10");
        contest.setResourceType("ICE_BOX");
        contest.setTotalRounds(1);
        contest.setDeadlineRound(1);
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(contest);

        appendWindow(context, 1, 1001, contest.getContestId(), "XIAN_GONG");
        appendWindow(context, 1, 2002, contest.getContestId(), "XIAN_GONG");
        playRound(context);

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getRedCostCount()).isEqualTo(1);
        assertThat(contest.getBlueCostCount()).isEqualTo(1);
        assertThat(node.getKeyPassCombatCount()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .noneSatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("KEY_PASS_COMBAT"));
    }

    @Test
    void bountyExpiresWhenGuardDefenseDropsToZeroAndStartsCooldown() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setCooldownRound(5);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 0, 6, 1));
        node.setGuardBlockCount(2);
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_EXPIRE");
        bounty.setBountyType("NORMAL_BOUNTY");
        bounty.setNodeId("S02");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(10);
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(bounty.isActive()).isFalse();
        assertThat(bounty.isCompleted()).isFalse();
        assertThat(bounty.getCooldownUntilRound()).isEqualTo(6);
        assertThat(node.getGuardBlockCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_EXPIRE");
                    assertThat(event.getPayload()).containsEntry("bountyId", "B_EXPIRE")
                            .containsEntry("reason", "GUARD_INACTIVE");
                });
    }
    @Test
    void bountyExpiresSameRoundWhenSquadWeakensGuardToZero() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setCooldownRound(5);
        ruleSet.getSquad().setDelayMinRound(1);
        ruleSet.getSquad().setDelayMaxRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 2, 6, 1));
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_SQUAD_EXPIRE");
        bounty.setBountyType("NORMAL_BOUNTY");
        bounty.setNodeId("S02");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(10);
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.SQUAD_WEAKEN)
                .targetNodeId("S02")
                .build());
        playRound(context);
        assertThat(bounty.isActive()).isTrue();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(node.getGuard().getDefense()).isZero();
        assertThat(bounty.isActive()).isFalse();
        assertThat(bounty.isCompleted()).isFalse();
        assertThat(bounty.getCooldownUntilRound()).isEqualTo(7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_EXPIRE");
                    assertThat(event.getPayload()).containsEntry("bountyId", "B_SQUAD_EXPIRE")
                            .containsEntry("reason", "GUARD_INACTIVE");
                });
    }
    @Test
    void newGuardResetsBountyPressureCounters() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuardBlockCount(2);
        node.setKeyPassCombatCount(2);
        node.setEffectiveCombatCount(2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(node.getGuard()).isNotNull();
        assertThat(node.getGuardBlockCount()).isZero();
        assertThat(node.getKeyPassCombatCount()).isZero();
        assertThat(node.getEffectiveCombatCount()).isZero();
    }
    @Test
    void oneTickSetGuardFreezesCostAndDefenseBeforeCompletion() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        LycheeGuardState guard = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02").getGuard();
        assertThat(guard).isNotNull();
        assertThat(guard.getDefense()).isEqualTo(4);
        assertThat(red.getGoodFruit()).isEqualTo(99);
        assertThat(red.getFrozenGoodFruit()).isZero();
    }

    @Test
    void invalidRemoteSetGuardDoesNotOccupyGuardObjectLock() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S02");
        blue.setCurrentNodeId("S09");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        playRound(context);

        assertThat(node.getGuard()).isNotNull();
        assertThat(node.getGuard().getOwnerTeamId()).isEqualTo("RED");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .singleElement()
                .satisfies(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", 2002)
                        .containsEntry("errorCode", "NOT_AT_TARGET_NODE"));
    }

    @Test
    void invalidSetGuardCostDoesNotOccupyGuardObjectLock() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S02");
        blue.setCurrentNodeId("S02");

        int firstPlayerId = LycheeGameRoleKeeper.resolveOrderPolicy(context)
                .playerIdsInFairConflictOrder(context, Arrays.asList(1001, 2002),
                        ResolvePhase.OBJECT_LOCK, 1, "GUARD:S02")
                .get(0);
        int legalPlayerId = firstPlayerId == 1001 ? 2002 : 1001;
        int invalidPlayerId = firstPlayerId;
        context.getRequiredBean(LycheeTeamState.class, invalidPlayerId).setGoodFruit(0);

        appendMain(context, 1, invalidPlayerId, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        appendMain(context, 1, legalPlayerId, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        playRound(context);

        LycheeTeamState legal = context.getRequiredBean(LycheeTeamState.class, legalPlayerId);
        assertThat(legal.getCurrentProcessType()).isEqualTo("SET_GUARD");
        assertThat(legal.getProcessTargetNodeId()).isEqualTo("S02");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", legalPlayerId)
                        .containsEntry("errorCode", "OBJECT_BUSY"));
    }

    @Test
    void invalidRemoteBreakGuardDoesNotOccupyGuardObjectLock() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S09");
        blue.setCurrentNodeId("S01");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 2, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(target.getGuard().getDefense()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .singleElement()
                .satisfies(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", 2002)
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }

    @Test
    void setGuardRejectsExistingEffectiveGuardInsteadOfOverwriting() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S02");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 4, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        playRound(context);

        assertThat(node.getGuard().getOwnerTeamId()).isEqualTo("RED");
        assertThat(node.getGuard().getDefense()).isEqualTo(4);
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "GUARD:S02"));
    }
    @Test
    void guardCompletedThisTickDoesNotBlockEnemyEnteringSameTick() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S01");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").getGuard()).isNotNull();
        assertThat(blue.getCurrentNodeId()).isEqualTo("S14");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVE_BLOCKED_BY_GUARD"));
    }
    @Test
    void freshnessThresholdCanBankruptFrozenSetGuardCost() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");
        red.setGoodFruit(1);
        red.setFreshness(90.01D);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("COST_BANKRUPT");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").getGuard()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("COST_BANKRUPT");
                    assertThat(event.getPayload()).containsEntry("processType", "SET_GUARD");
                });
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").getGuard()).isNull();
    }
    @Test
    void blockedMovesCreateNormalBountyAndSuccessfulBreakClaimsReward() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(2);
        ruleSet.getBounty().setCooldownRound(5);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setTaskScore(20);
        red.setTotalScore(20);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 4, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        assertThat(node.getGuardBlockCount()).isZero();
        nextRound(context);

        appendWait(context, 3, 1001);
        appendMain(context, 3, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S02")
                .goodFruit(2)
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        assertThat(blue.getBountyScore()).isZero();
        assertThat(blue.getResources()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM"));
    }
    @Test
    void repeatedKeyPassCombatCreatesKeyBountyAndClaimsScoreOnly() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setKeyPassCombatTriggerCount(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setTaskScore(20);
        red.setTotalScore(20);
        blue.setCurrentNodeId("S09");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 6, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        nextRound(context);

        for (int round = 2; round <= 5; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);
        LycheeBountyState bounty = context.getRequiredBean(LycheeMatchState.class).getBounties().get(0);
        assertThat(bounty.getBountyType()).isEqualTo("KEY_BOUNTY");
        assertThat(bounty.getTriggerReason()).isEqualTo("KEY_PASS_COMBAT");
        assertThat(bounty.getRewardResourceType()).isNull();
        nextRound(context);

        blue.setGoodFruit(100);
        for (int round = 7; round <= 10; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendWait(context, 11, 1001);
        appendMain(context, 11, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        playRound(context);

        assertThat(bounty.isCompleted()).isTrue();
        assertThat(blue.getBountyScore()).isEqualTo(18);
        assertThat(blue.getResources()).isEmpty();
    }
    @Test
    void bountyScoreOnlyAppliesWhenBreakerTrailsDefender() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.setTaskScore(5);
        red.setTotalScore(5);
        blue.setTaskScore(20);
        blue.setTotalScore(20);
        blue.setGoodFruit(100);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_TEST");
        bounty.setBountyType("KEY_BOUNTY");
        bounty.setNodeId("S10");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(15);
        bounty.setRewardResourceType("ICE_BOX");
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(bounty.isCompleted()).isTrue();
        assertThat(blue.getBountyScore()).isZero();
        assertThat(blue.getResources()).doesNotContainEntry("ICE_BOX", 1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM");
                    assertThat(event.getPayload()).containsEntry("scoreGranted", false);
                });
    }

    @Test
    void bountyTrailingCheckUsesRoundStartScorePreviewEvenIfScoreChangesThisRound() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setTaskScore(30);
        red.setTotalScore(30);
        blue.setTaskScore(20);
        blue.setTotalScore(20);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_ROUND_START_SCORE");
        bounty.setBountyType("KEY_BOUNTY");
        bounty.setNodeId("S10");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(15);
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        keeper.beforeAction(context);
        blue.setTaskScore(50);
        blue.setTotalScore(50);
        new LycheeBountyService().claimBountyReward(context, blue, node, 1,
                context.getRequiredBean(LycheeRoundEvents.class));

        assertThat(blue.getBountyScore()).isEqualTo(15);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM");
                    assertThat(event.getPayload()).containsEntry("scoreGranted", true);
                    assertThat(event.getPayload()).containsEntry("attackerStartScore", 20);
                    assertThat(event.getPayload()).containsEntry("defenderStartScore", 30);
                });
    }

    @Test
    void bountyTrailingCheckUsesUnfinishedComparableScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.setTotalScore(10);
        blue.setTaskScore(50);
        blue.setTotalScore(0);
        blue.setGoodFruit(100);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_PREVIEW_SCORE");
        bounty.setBountyType("KEY_BOUNTY");
        bounty.setNodeId("S10");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(15);
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(bounty.isCompleted()).isTrue();
        assertThat(blue.getBountyScore()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM");
                    assertThat(event.getPayload()).containsEntry("scoreGranted", false);
                });
    }
    @Test
    void nonFullActiveGuardCreatesThirtySecondHoldBounty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getGuard().setWeatheringIntervalRound(30);
        ruleSet.getGuard().setWeatheringDefenseLoss(1);
        ruleSet.getBounty().setFullDefenseHoldRound(30);
        ruleSet.getBounty().setSameOwnerHoldRound(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 3, 7, 0));

        playWaitRounds(context, 1, 30);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("FULL_DEFENSE_HOLD"));
    }
    @Test
    void effectivePassWindowOnKeyPassCountsCombatAndCanCreateBounty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(99);
        ruleSet.getBounty().setKeyPassCombatTriggerCount(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S10");
        blue.setCurrentNodeId("S09");
        blue.getResources().put("FAST_HORSE", 3);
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
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(node.getEffectiveCombatCount()).isEqualTo(1);
        assertThat(node.getKeyPassCombatCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> {
                    assertThat(bounty.getBountyType()).isEqualTo("KEY_BOUNTY");
                    assertThat(bounty.getTriggerReason()).isEqualTo("KEY_PASS_COMBAT");
                });
    }
    @Test
    void breakGuardRejectsDistantTargetInCurrentRules() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S01");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 3, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.getGuard().getDefense()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }
}
