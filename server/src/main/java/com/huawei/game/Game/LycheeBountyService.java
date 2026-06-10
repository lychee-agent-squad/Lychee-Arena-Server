package com.huawei.game.Game;

import com.huawei.game.config.LycheeRuleSet;

import java.util.Objects;
import java.util.Optional;

/**
 * Handles bounty creation and score-only claim rules.
 */
class LycheeBountyService {

    void triggerGuardHoldBounties(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeRuleSet.BountyRules bountyRules = LycheeGameRoleKeeper.ruleSet(gameContext).getBounty();
        for (LycheeNodeState nodeState : LycheeGameRoleKeeper.matchState(gameContext).getNodes().values()) {
            LycheeGuardState guard = nodeState.getGuard();
            if (guard == null || !guard.isActive()) {
                continue;
            }
            int elapsed = round - guard.getCompleteRound();
            if (bountyRules.getFullDefenseHoldRound() > 0
                    && guard.getDefense() >= guard.getMaxDefense()
                    && elapsed >= bountyRules.getFullDefenseHoldRound()) {
                createBounty(gameContext, nodeState, "FULL_DEFENSE_HOLD", round, roundEvents);
            } else if (bountyRules.getSameOwnerHoldRound() > 0
                    && elapsed >= bountyRules.getSameOwnerHoldRound()) {
                createBounty(gameContext, nodeState, "SAME_OWNER_HOLD", round, roundEvents);
            }
        }
    }

    void recordGuardBlock(GameContext gameContext, LycheeNodeState nodeState, int round,
                          LycheeRoundEvents roundEvents) {
        if (nodeState == null || nodeState.getGuard() == null || !nodeState.getGuard().isActive()) {
            return;
        }
        nodeState.setGuardBlockCount(nodeState.getGuardBlockCount() + 1);
        int threshold = Math.max(1, LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getBlockTriggerCount());
        if (nodeState.getGuardBlockCount() >= threshold) {
            createBounty(gameContext, nodeState, "BLOCK_TRIGGER", round, roundEvents);
        }
    }

    void recordKeyPassCombat(GameContext gameContext, LycheeNodeState nodeState, int round,
                             LycheeRoundEvents roundEvents) {
        if (nodeState == null || !"KEY_PASS".equals(nodeState.getNodeType())) {
            return;
        }
        nodeState.setEffectiveCombatCount(nodeState.getEffectiveCombatCount() + 1);
        nodeState.setKeyPassCombatCount(nodeState.getKeyPassCombatCount() + 1);
        int threshold = Math.max(1, LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getKeyPassCombatTriggerCount());
        if (nodeState.getKeyPassCombatCount() >= threshold) {
            createBounty(gameContext, nodeState, "KEY_PASS_COMBAT", round, roundEvents);
        }
    }

    void claimBountyReward(GameContext gameContext, LycheeTeamState state, LycheeNodeState nodeState,
                           int round, LycheeRoundEvents roundEvents) {
        LycheeBountyState bounty = LycheeGameRoleKeeper.matchState(gameContext).getBounties()
                .stream()
                .filter(candidate -> candidate.isActive() && Objects.equals(candidate.getNodeId(), nodeState.getNodeId()))
                .findFirst()
                .orElse(null);
        if (bounty == null) {
            return;
        }
        bounty.setActive(false);
        bounty.setCompleted(true);
        bounty.setWinnerPlayerId(state.getPlayerId());
        LycheeTeamState defender = findTeamByCamp(gameContext, bounty.getOwnerTeamId()).orElse(null);
        boolean scoreGranted = defender != null && bountyComparableScore(state) < bountyComparableScore(defender);
        if (scoreGranted) {
            int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getBountyScoreCap());
            state.setBountyScore(Math.min(cap, state.getBountyScore() + Math.max(0, bounty.getRewardScore())));
        }
        if (scoreGranted && state.isDelivered()) {
            applyBountyToScoreDetail(gameContext, state);
        }
        addEvent(roundEvents, round, "BOUNTY_CLAIM")
                .put("bountyId", bounty.getBountyId())
                .put("playerId", state.getPlayerId())
                .put("nodeId", bounty.getNodeId())
                .put("rewardScore", bounty.getRewardScore())
                .put("scoreGranted", scoreGranted)
                .put("bountyScore", state.getBountyScore());
    }

    private void createBounty(GameContext gameContext, LycheeNodeState nodeState, String reason, int round,
                              LycheeRoundEvents roundEvents) {
        // A node has at most one active bounty; cooldown prevents farming the same guard repeatedly.
        LycheeGuardState guard = nodeState.getGuard();
        if (guard == null || !guard.isActive()
                || hasActiveBounty(gameContext, nodeState.getNodeId())
                || isBountyCoolingDown(gameContext, nodeState.getNodeId(), round)) {
            return;
        }
        String bountyType = bountyType(nodeState);
        LycheeRuleSet.BountyRewardRule rewardRule =
                LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getRewards().get(bountyType);
        if (rewardRule == null) {
            return;
        }
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        int sequence = matchState.getBountySequence() + 1;
        matchState.setBountySequence(sequence);
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId(String.format("B_%03d_%03d", round, sequence));
        bounty.setBountyType(bountyType);
        bounty.setNodeId(nodeState.getNodeId());
        bounty.setOwnerTeamId(guard.getOwnerTeamId());
        bounty.setTriggerReason(reason);
        bounty.setTriggerRound(round);
        bounty.setCooldownUntilRound(round
                + Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getCooldownRound()));
        bounty.setRewardScore(Math.max(0, rewardRule.getScore()));
        matchState.getBounties().add(bounty);
        addEvent(roundEvents, round, "BOUNTY_CREATE")
                .put("bountyId", bounty.getBountyId())
                .put("bountyType", bounty.getBountyType())
                .put("nodeId", bounty.getNodeId())
                .put("triggerReason", reason)
                .put("rewardScore", bounty.getRewardScore());
    }

    private boolean hasActiveBounty(GameContext gameContext, String nodeId) {
        return LycheeGameRoleKeeper.matchState(gameContext).getBounties()
                .stream()
                .anyMatch(bounty -> bounty.isActive() && Objects.equals(bounty.getNodeId(), nodeId));
    }

    private boolean isBountyCoolingDown(GameContext gameContext, String nodeId, int round) {
        return LycheeGameRoleKeeper.matchState(gameContext).getBounties()
                .stream()
                .filter(bounty -> Objects.equals(bounty.getNodeId(), nodeId))
                .anyMatch(bounty -> round <= bounty.getCooldownUntilRound());
    }

    private String bountyType(LycheeNodeState nodeState) {
        return "KEY_PASS".equals(nodeState.getNodeType()) ? "KEY_BOUNTY" : "NORMAL_BOUNTY";
    }

    private int bountyComparableScore(LycheeTeamState state) {
        if (state == null) {
            return 0;
        }
        if (state.isDelivered() || state.getTotalScore() > 0) {
            return state.getTotalScore();
        }
        return Math.max(0, state.getTaskScore() + state.getBountyScore() - state.getPenaltyScore());
    }

    private Optional<LycheeTeamState> findTeamByCamp(GameContext gameContext, String teamId) {
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .filter(team -> team.getCamp() != null && Objects.equals(team.getCamp().name(), teamId))
                .findFirst();
    }

    private void applyBountyToScoreDetail(GameContext gameContext, LycheeTeamState state) {
        LycheeScoreDetail scoreDetail = state.getScoreDetail();
        if (scoreDetail == null) {
            return;
        }
        scoreDetail.setBounty(cappedBountyScore(gameContext, state));
        scoreDetail.setTotal(Math.max(0, scoreDetail.getDelivery() + scoreDetail.getGoodFruit()
                + scoreDetail.getFreshness() + scoreDetail.getTime() + scoreDetail.getTasks()
                + scoreDetail.getBounty() - scoreDetail.getPenalty()));
        state.setTotalScore(scoreDetail.getTotal());
    }

    private int cappedBountyScore(GameContext gameContext, LycheeTeamState state) {
        int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getBountyScoreCap());
        return Math.min(cap, Math.max(0, state.getBountyScore()));
    }

    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.getEvents().add(event);
        return event;
    }
}
