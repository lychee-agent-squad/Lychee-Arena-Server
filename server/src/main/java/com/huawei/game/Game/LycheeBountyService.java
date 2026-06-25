package com.huawei.game.Game;

import com.huawei.game.config.LycheeRuleSet;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 悬赏相关规则的创建、结算与奖励发放。
 */
class LycheeBountyService {

    /**
     * 每回合检测守卫驻守悬赏触发条件并创建悬赏。
     *
     * 优先判断满防御驻守，其次是同队持续占领。
     */
    Map<String, Integer> preWeatherGuardDefenseSnapshot(GameContext gameContext) {
        Map<String, Integer> snapshot = new LinkedHashMap<>();
        for (LycheeNodeState nodeState : LycheeGameRoleKeeper.matchState(gameContext).getNodes().values()) {
            LycheeGuardState guard = nodeState.getGuard();
            if (guard != null && guard.isActive()) {
                snapshot.put(nodeState.getNodeId(), guard.getDefense());
            }
        }
        return snapshot;
    }

    void triggerGuardHoldBounties(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        triggerGuardHoldBounties(gameContext, round, roundEvents, preWeatherGuardDefenseSnapshot(gameContext));
    }

    void triggerGuardHoldBounties(GameContext gameContext, int round, LycheeRoundEvents roundEvents,
                                  Map<String, Integer> preWeatherGuardDefense) {
        LycheeRuleSet.BountyRules bountyRules = LycheeGameRoleKeeper.ruleSet(gameContext).getBounty();
        for (LycheeNodeState nodeState : LycheeGameRoleKeeper.matchState(gameContext).getNodes().values()) {
            LycheeGuardState guard = nodeState.getGuard();
            if (guard == null || !guard.isActive()) {
                continue;
            }
            int preDefense = preWeatherGuardDefense == null ? guard.getDefense()
                    : preWeatherGuardDefense.getOrDefault(nodeState.getNodeId(), guard.getDefense());
            int elapsed = round - guard.getCompleteRound();
            if (bountyRules.getFullDefenseHoldRound() > 0
                    && preDefense > 0
                    && elapsed >= bountyRules.getFullDefenseHoldRound()) {
                createBounty(gameContext, nodeState, "FULL_DEFENSE_HOLD", round, roundEvents);
            } else if (bountyRules.getSameOwnerHoldRound() > 0
                    && elapsed >= bountyRules.getSameOwnerHoldRound()) {
                createBounty(gameContext, nodeState, "SAME_OWNER_HOLD", round, roundEvents);
            }
        }
    }

    void expireInvalidBounties(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        for (LycheeNodeState nodeState : LycheeGameRoleKeeper.matchState(gameContext).getNodes().values()) {
            LycheeGuardState guard = nodeState.getGuard();
            if (guard != null && guard.isActive()) {
                continue;
            }
            resetBountyPressure(nodeState);
            expireActiveBounties(gameContext, nodeState.getNodeId(), round, roundEvents, "GUARD_INACTIVE");
        }
    }

    void resetBountyPressure(LycheeNodeState nodeState) {
        if (nodeState == null) {
            return;
        }
        nodeState.setGuardBlockCount(0);
        nodeState.setKeyPassCombatCount(0);
        nodeState.setEffectiveCombatCount(0);
    }

    /**
     * 记录被阻挡一次，达到阈值后可触发阻挡悬赏。
     */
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

    /**
     * 记录关键关隘的交战次数，达到阈值后可触发关隘作战悬赏。
     */
    void recordKeyPassCombat(GameContext gameContext, LycheeNodeState nodeState, int round,
                             LycheeRoundEvents roundEvents) {
        recordKeyPassCombat(gameContext, nodeState, round, roundEvents, true);
    }

    void recordKeyPassWindowStart(GameContext gameContext, LycheeNodeState nodeState, int round,
                                  LycheeRoundEvents roundEvents) {
        recordKeyPassCombat(gameContext, nodeState, round, roundEvents, false);
    }

    void recordEffectiveCombat(GameContext gameContext, LycheeNodeState nodeState) {
        if (nodeState == null || !"KEY_PASS".equals(nodeState.getNodeType())) {
            return;
        }
        nodeState.setEffectiveCombatCount(nodeState.getEffectiveCombatCount() + 1);
    }

    private void recordKeyPassCombat(GameContext gameContext, LycheeNodeState nodeState, int round,
                                     LycheeRoundEvents roundEvents, boolean includeEffectiveCombat) {
        if (nodeState == null || !"KEY_PASS".equals(nodeState.getNodeType())) {
            return;
        }
        if (includeEffectiveCombat) {
            nodeState.setEffectiveCombatCount(nodeState.getEffectiveCombatCount() + 1);
        }
        nodeState.setKeyPassCombatCount(nodeState.getKeyPassCombatCount() + 1);
        int threshold = Math.max(1, LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getKeyPassCombatTriggerCount());
        if (nodeState.getKeyPassCombatCount() >= threshold) {
            createBounty(gameContext, nodeState, "KEY_PASS_COMBAT", round, roundEvents);
        }
    }

    /**
     * 玩家经过争夺点到达时尝试领取悬赏。
     *
     * 以队伍对抗总分为比较基础，胜者得分，随后立即同步明细。
     */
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
        bounty.setCooldownUntilRound(cooldownUntilRound(gameContext, round));
        bounty.setWinnerPlayerId(state.getPlayerId());
        resetBountyPressure(nodeState);
        LycheeTeamState defender = findTeamByCamp(gameContext, bounty.getOwnerTeamId()).orElse(null);
        int attackerStartScore = roundStartScore(gameContext, state);
        int defenderStartScore = roundStartScore(gameContext, defender);
        boolean scoreGranted = defender != null && attackerStartScore < defenderStartScore;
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
                .put("attackerStartScore", attackerStartScore)
                .put("defenderStartScore", defenderStartScore)
                .put("bountyScore", state.getBountyScore());
    }

    /**
     * 创建悬赏实体：校验据点有活动守卫且无进行中的可领取悬赏且未处于冷却期。
     */
    private boolean createBounty(GameContext gameContext, LycheeNodeState nodeState, String reason, int round,
                                 LycheeRoundEvents roundEvents) {
        LycheeGuardState guard = nodeState.getGuard();
        if (guard == null || !guard.isActive()
                || hasActiveBounty(gameContext, nodeState.getNodeId())
                || isBountyCoolingDown(gameContext, nodeState.getNodeId(), round)) {
            return false;
        }
        String bountyType = bountyType(nodeState);
        LycheeRuleSet.BountyRewardRule rewardRule =
                LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getRewards().get(bountyType);
        if (rewardRule == null) {
            return false;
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
        bounty.setCooldownUntilRound(0);
        bounty.setRewardScore(Math.max(0, rewardRule.getScore()));
        matchState.getBounties().add(bounty);
        addEvent(roundEvents, round, "BOUNTY_CREATE")
                .put("bountyId", bounty.getBountyId())
                .put("bountyType", bounty.getBountyType())
                .put("nodeId", bounty.getNodeId())
                .put("triggerReason", reason)
                .put("rewardScore", bounty.getRewardScore());
        return true;
    }

    private void expireActiveBounties(GameContext gameContext, String nodeId, int round,
                                      LycheeRoundEvents roundEvents, String reason) {
        for (LycheeBountyState bounty : LycheeGameRoleKeeper.matchState(gameContext).getBounties()) {
            if (!bounty.isActive() || !Objects.equals(bounty.getNodeId(), nodeId)) {
                continue;
            }
            bounty.setActive(false);
            bounty.setCompleted(false);
            bounty.setCooldownUntilRound(cooldownUntilRound(gameContext, round));
            addEvent(roundEvents, round, "BOUNTY_EXPIRE")
                    .put("bountyId", bounty.getBountyId())
                    .put("nodeId", bounty.getNodeId())
                    .put("reason", reason)
                    .put("cooldownUntilRound", bounty.getCooldownUntilRound());
        }
    }

    /**
     * 指定节点当前是否已有未完成悬赏。
     */
    private boolean hasActiveBounty(GameContext gameContext, String nodeId) {
        return LycheeGameRoleKeeper.matchState(gameContext).getBounties()
                .stream()
                .anyMatch(bounty -> bounty.isActive() && Objects.equals(bounty.getNodeId(), nodeId));
    }

    /**
     * 指定节点是否处于悬赏冷却状态。
     */
    private boolean isBountyCoolingDown(GameContext gameContext, String nodeId, int round) {
        return LycheeGameRoleKeeper.matchState(gameContext).getBounties()
                .stream()
                .filter(bounty -> Objects.equals(bounty.getNodeId(), nodeId))
                .anyMatch(bounty -> round <= bounty.getCooldownUntilRound());
    }

    private int cooldownUntilRound(GameContext gameContext, int round) {
        return round + Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getBounty().getCooldownRound());
    }

    /**
     * 按节点类型映射悬赏大类（关键关隘或普通）用于查分配置。
     */
    private String bountyType(LycheeNodeState nodeState) {
        return "KEY_PASS".equals(nodeState.getNodeType()) ? "KEY_BOUNTY" : "NORMAL_BOUNTY";
    }

    /** 读取本帧开始时的公开分数预览；缺失快照时退回当前状态，兼容直接调用场景。 */
    private int roundStartScore(GameContext gameContext, LycheeTeamState state) {
        if (state == null) {
            return 0;
        }
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        if (state.getCamp() != null && matchState.getRoundStartScorePreview() != null
                && matchState.getRoundStartScorePreview().containsKey(state.getCamp().name())) {
            return Math.max(0, matchState.getRoundStartScorePreview().get(state.getCamp().name()));
        }
        return LycheeGameRoleKeeper.scorePreviewScore(state);
    }

    /**
     * 按阵营ID查队伍状态（用于悬赏争夺中的对手判定）。
     */
    private Optional<LycheeTeamState> findTeamByCamp(GameContext gameContext, String teamId) {
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .filter(team -> team.getCamp() != null && Objects.equals(team.getCamp().name(), teamId))
                .findFirst();
    }

    /**
     * 悬赏奖励结算成功后，若玩家已交付则重算明细总分。
     */
    private void applyBountyToScoreDetail(GameContext gameContext, LycheeTeamState state) {
        LycheeScoreDetail scoreDetail = state.getScoreDetail();
        if (scoreDetail == null) {
            return;
        }
        scoreDetail.setBounty(bountyScoreWithCompletionBonus(gameContext, state));
        scoreDetail.setTotal(totalScore(scoreDetail));
        state.setTotalScore(scoreDetail.getTotal());
    }

    /**
     * 按计分规则对悬赏分做上限保护，防止单点溢出。
     */
    private int cappedBountyScore(GameContext gameContext, LycheeTeamState state) {
        int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getBountyScoreCap());
        return Math.min(cap, Math.max(0, state.getBountyScore()));
    }

    /** 完成至少一个破关悬赏后追加一次性奖励。 */
    private int bountyScoreWithCompletionBonus(GameContext gameContext, LycheeTeamState state) {
        int bountyScore = cappedBountyScore(gameContext, state);
        if (bountyScore <= 0) {
            return 0;
        }
        int bonus = Math.max(0,
                LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getBountyCompletionBonus());
        return bountyScore + bonus;
    }

    /** 汇总当前得分明细，并保证最终总分不小于 0。 */
    private int totalScore(LycheeScoreDetail scoreDetail) {
        return Math.max(0, scoreDetail.getDelivery() + scoreDetail.getGoodFruit()
                + scoreDetail.getFreshness() + scoreDetail.getTime() + scoreDetail.getTasks()
                + scoreDetail.getBounty() - scoreDetail.getPenalty());
    }

    /** 添加回放事件。 */
    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.getEvents().add(event);
        return event;
    }
}
