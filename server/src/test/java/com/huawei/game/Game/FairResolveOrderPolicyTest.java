package com.huawei.game.Game;

import com.huawei.game.config.GameConfig;
import com.huawei.game.model.GameActions;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class FairResolveOrderPolicyTest {
    private final FairResolveOrderPolicy policy = new FairResolveOrderPolicy();

    @Test
    void identityOrderForSnapshotUsesPlayerIdOnlyForStableOutput() {
        GameContext context = contextWithTeams(2002, 1001, 0L);

        List<Integer> orderedPlayerIds = policy.teamsInIdentityOrderForSnapshot(context)
                .stream()
                .map(LycheeTeamState::getPlayerId)
                .collect(java.util.stream.Collectors.toList());

        assertThat(orderedPlayerIds).containsExactly(1001, 2002);
    }

    @Test
    void resolveOrderAlternatesBySeedRoundAndPhaseInsteadOfBindingToPlayerId() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.MAIN_ACTION, 1)))
                .containsExactlyInAnyOrder(1001, 2002);
        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.MAIN_ACTION, 2)))
                .containsExactlyInAnyOrder(1001, 2002);
    }

    @Test
    void actionResolveOrderIgnoresMapIterationOrder() {
        GameContext context = contextWithTeams(1001, 2002, 0L);
        Map<Integer, GameActions> actionMap = new LinkedHashMap<>();
        actionMap.put(1001, actions(1001));
        actionMap.put(2002, actions(2002));

        List<Integer> orderedPlayerIds = policy.actionsInResolveOrder(
                        context, actionMap, ResolvePhase.MAIN_ACTION, 1)
                .stream()
                .map(GameActions::getPlayerId)
                .collect(java.util.stream.Collectors.toList());

        assertThat(orderedPlayerIds).containsExactlyInAnyOrder(1001, 2002);
    }

    @Test
    void playerIdResolveOrderIgnoresCollectionIterationOrder() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        List<Integer> firstInputOrder = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(1001, 2002),
                ResolvePhase.MESSAGE_DISPATCH, 1);
        List<Integer> secondInputOrder = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(2002, 1001),
                ResolvePhase.MESSAGE_DISPATCH, 1);

        assertThat(firstInputOrder).containsExactlyElementsOf(secondInputOrder);
    }

    @Test
    void objectScopedResolveOrderCanDifferWithinTheSameRoundAndPhase() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        java.util.Set<List<Integer>> observedOrders = new java.util.HashSet<>();
        for (String objectKey : java.util.Arrays.asList("OBJECT:A", "OBJECT:B", "OBJECT:C", "OBJECT:D")) {
            List<Integer> order = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(1001, 2002),
                    ResolvePhase.OBJECT_LOCK, 1, objectKey);
            assertThat(order).containsExactlyInAnyOrder(1001, 2002);
            observedOrders.add(order);
        }

        assertThat(observedOrders).hasSizeGreaterThan(1);
    }

    @Test
    void differentPhasesCanUseDifferentTieBreakOrdersInTheSameRound() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.MAIN_ACTION, 1)))
                .containsExactlyInAnyOrder(1001, 2002);
        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.RESOURCE_CONTEST, 1)))
                .containsExactlyInAnyOrder(1001, 2002);
    }

    @Test
    void eachPhaseAvoidsLongTermFirstResolveOrderBiasAcrossRounds() {
        GameContext context = contextWithTeams(1001, 2002, 20260622L);

        for (ResolvePhase phase : ResolvePhase.values()) {
            Map<Integer, Integer> firstPlayerCounts = new LinkedHashMap<>();
            for (int round = 1; round <= 100; round++) {
                int firstPlayerId = policy.teamsInResolveOrder(context, phase, round)
                        .get(0)
                        .getPlayerId();
                firstPlayerCounts.merge(firstPlayerId, 1, Integer::sum);
            }

            assertThat(firstPlayerCounts)
                    .as("phase %s should not make one side first for nearly every round", phase)
                    .containsKeys(1001, 2002);
            assertThat(firstPlayerCounts.get(1001)).as("phase %s low-id first count", phase)
                    .isBetween(35, 65);
            assertThat(firstPlayerCounts.get(2002)).as("phase %s high-id first count", phase)
                    .isBetween(35, 65);
        }
    }

    @Test
    void repeatedOddRoundConflictsDoNotAlwaysPreferHigherPlayerId() {
        GameContext context = contextWithTeams(5, 25, 20260622L);
        Map<Integer, Integer> firstPlayerCounts = new LinkedHashMap<>();

        for (int round = 1; round <= 23; round += 2) {
            int firstPlayerId = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(5, 25),
                    ResolvePhase.OBJECT_LOCK, round, "PROCESS:S02:TRANSFER").get(0);
            firstPlayerCounts.merge(firstPlayerId, 1, Integer::sum);
        }

        assertThat(firstPlayerCounts)
                .as("same-strategy mirror conflicts must not be decided by higher playerId")
                .containsKeys(5, 25);
    }

    @Test
    void repeatedSameObjectOddRoundResolveOrderIsBalancedExactly() {
        GameContext context = contextWithTeams(5, 25, 20260622L);
        Map<Integer, Integer> firstPlayerCounts = new LinkedHashMap<>();
        Integer previousFirstPlayerId = null;

        for (int round = 1; round <= 23; round += 2) {
            int firstPlayerId = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(5, 25),
                    ResolvePhase.OBJECT_LOCK, round, "PROCESS:S14:VERIFY").get(0);
            if (previousFirstPlayerId != null) {
                assertThat(firstPlayerId)
                        .as("same object odd-round mirror conflicts should not give consecutive tempo to one player")
                        .isNotEqualTo(previousFirstPlayerId);
            }
            previousFirstPlayerId = firstPlayerId;
            firstPlayerCounts.merge(firstPlayerId, 1, Integer::sum);
        }

        assertThat(firstPlayerCounts)
                .as("same object repeated odd-round ordering should rotate slots instead of tracking playerId size")
                .containsEntry(5, 6)
                .containsEntry(25, 6);
    }

    @Test
    void repeatedSameObjectEveryRoundDoesNotTrackHigherOrLowerPlayerId() {
        GameContext context = contextWithTeams(5, 25, 20260622L);
        Map<Integer, Integer> firstPlayerCounts = new LinkedHashMap<>();

        for (int round = 1; round <= 24; round++) {
            int firstPlayerId = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(5, 25),
                    ResolvePhase.OBJECT_LOCK, round, "PROCESS:S14:VERIFY").get(0);
            firstPlayerCounts.merge(firstPlayerId, 1, Integer::sum);
        }

        assertThat(firstPlayerCounts)
                .as("same object repeated every round should not follow playerId size")
                .containsEntry(5, 12)
                .containsEntry(25, 12);
    }

    @Test
    void repeatedConflictOrderUsesObjectLedgerBeforeStableHashTieBreak() {
        GameContext context = contextWithTeams(5, 25, 20260622L);
        context.putBean(new LycheeMatchState());
        Map<Integer, Integer> winnerCounts = new LinkedHashMap<>();

        for (int round = 1; round <= 12; round++) {
            List<Integer> orderedPlayerIds = policy.playerIdsInFairConflictOrder(context,
                    java.util.Arrays.asList(5, 25), ResolvePhase.SQUAD_ACTION, round, "SQUAD:CLEAR_OBSTACLE:S06");
            int winnerPlayerId = orderedPlayerIds.get(0);
            winnerCounts.merge(winnerPlayerId, 1, Integer::sum);
            policy.recordFairConflictWinner(context, java.util.Arrays.asList(5, 25),
                    ResolvePhase.SQUAD_ACTION, round, "SQUAD:CLEAR_OBSTACLE:S06", winnerPlayerId);
        }

        assertThat(winnerCounts)
                .as("same object repeated conflicts should be balanced by historical wins")
                .containsEntry(5, 6)
                .containsEntry(25, 6);
    }

    @Test
    void conflictLedgerBalancesAcrossObjectsAndPhases() {
        GameContext context = contextWithTeams(5, 25, 20260622L);
        context.putBean(new LycheeMatchState());
        List<Integer> players = java.util.Arrays.asList(5, 25);

        int firstWinner = policy.playerIdsInFairConflictOrder(context, players,
                ResolvePhase.SQUAD_ACTION, 1, "SQUAD:CLEAR_OBSTACLE:S06").get(0);
        policy.recordFairConflictWinner(context, players,
                ResolvePhase.SQUAD_ACTION, 1, "SQUAD:CLEAR_OBSTACLE:S06", firstWinner);

        for (int index = 0; index < 20; index++) {
            int nextWinner = policy.playerIdsInFairConflictOrder(context, players,
                    ResolvePhase.OBJECT_LOCK, 2 + index, "TASK:T_" + index).get(0);
            assertThat(nextWinner)
                    .as("later mirror conflicts should compensate the player who lost the first tempo")
                    .isNotEqualTo(firstWinner);
        }
    }

    private GameContext contextWithTeams(int firstPlayerId, int secondPlayerId, long seed) {
        GenericGameContext context = new GenericGameContext();
        GameConfig config = new GameConfig();
        config.setSeed(seed);
        context.putBean(config);
        context.putBean(firstPlayerId, team(firstPlayerId));
        context.putBean(secondPlayerId, team(secondPlayerId));
        return context;
    }

    private LycheeTeamState team(int playerId) {
        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(playerId);
        return state;
    }

    private GameActions actions(int playerId) {
        GameActions actions = new GameActions();
        actions.setPlayerId(playerId);
        return actions;
    }

    private List<Integer> playerIds(List<LycheeTeamState> states) {
        return states.stream()
                .map(LycheeTeamState::getPlayerId)
                .collect(java.util.stream.Collectors.toList());
    }
}
