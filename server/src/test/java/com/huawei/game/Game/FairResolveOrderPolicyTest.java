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
                .containsExactly(2002, 1001);
        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.MAIN_ACTION, 2)))
                .containsExactly(1001, 2002);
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

        assertThat(orderedPlayerIds).containsExactly(2002, 1001);
    }

    @Test
    void playerIdResolveOrderIgnoresCollectionIterationOrder() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        assertThat(policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(1001, 2002),
                ResolvePhase.MESSAGE_DISPATCH, 1)).containsExactly(2002, 1001);
        assertThat(policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(2002, 1001),
                ResolvePhase.MESSAGE_DISPATCH, 1)).containsExactly(2002, 1001);
    }

    @Test
    void objectScopedResolveOrderCanDifferWithinTheSameRoundAndPhase() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        List<Integer> objectA = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(1001, 2002),
                ResolvePhase.OBJECT_LOCK, 1, "OBJECT:A");
        List<Integer> objectB = policy.playerIdsInResolveOrder(context, java.util.Arrays.asList(1001, 2002),
                ResolvePhase.OBJECT_LOCK, 1, "OBJECT:B");

        assertThat(objectA).containsExactlyInAnyOrder(1001, 2002);
        assertThat(objectB).containsExactlyInAnyOrder(1001, 2002);
        assertThat(objectA).isNotEqualTo(objectB);
    }

    @Test
    void differentPhasesCanUseDifferentTieBreakOrdersInTheSameRound() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.MAIN_ACTION, 1)))
                .containsExactly(2002, 1001);
        assertThat(playerIds(policy.teamsInResolveOrder(context, ResolvePhase.RESOURCE_CONTEST, 1)))
                .containsExactly(1001, 2002);
    }

    @Test
    void eachPhaseSplitsFirstResolveOrderEvenlyAcrossRounds() {
        GameContext context = contextWithTeams(1001, 2002, 0L);

        for (ResolvePhase phase : ResolvePhase.values()) {
            Map<Integer, Integer> firstPlayerCounts = new LinkedHashMap<>();
            for (int round = 1; round <= 12; round++) {
                int firstPlayerId = policy.teamsInResolveOrder(context, phase, round)
                        .get(0)
                        .getPlayerId();
                firstPlayerCounts.merge(firstPlayerId, 1, Integer::sum);
            }

            assertThat(firstPlayerCounts)
                    .as("phase %s should not make one side first more often", phase)
                    .containsEntry(1001, 6)
                    .containsEntry(2002, 6);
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
