package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 负责总分明细、非法动作惩罚和交付后惩罚结算。
 */
class LycheeScoringService {

    /**
     * 处理交付后违规动作的罚分统计。
     *
     * @param actions 当前玩家本回合提交的所有动作
     * @param round 当前回合
     */
    void applyPostDeliverPenalty(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                 int round, LycheeRoundEvents roundEvents) {
        if (actions == null || actions.getActions() == null || actions.getActions().isEmpty()) {
            return;
        }
        List<String> penaltyActions = LycheeGameRoleKeeper.ruleSet(gameContext)
                .getPenalty()
                .getPostDeliverPenaltyActions();
        long count = actions.getActions()
                .stream()
                .map(RoleAction::getAction)
                .filter(Objects::nonNull)
                .map(ActionType::name)
                .filter(penaltyActions::contains)
                .count();
        if (count <= 0) {
            return;
        }
        LycheeRuleSet.PenaltyRules penalty = LycheeGameRoleKeeper.ruleSet(gameContext).getPenalty();
        int before = state.getPostDeliverPenaltyScore();
        int after = Math.min(Math.max(0, penalty.getPostDeliverPenaltyCap()),
                before + (int) count * Math.max(0, penalty.getPostDeliverPenaltyPerAction()));
        state.setPostDeliverPenaltyScore(after);
        refreshPenaltyScore(state);
        applyPenaltyToScoreDetail(state);
        addEvent(roundEvents, round, "POST_DELIVER_PENALTY")
                .put("playerId", state.getPlayerId())
                .put("actionCount", count)
                .put("penaltyApplied", after - before)
                .put("penaltyScore", state.getPenaltyScore());
    }

    /**
     * 计算交付后最终得分。
     *
     * 使用规则集中的计分参数，按交付、果量、鲜度、时间、任务、悬赏和罚分生成明细，
     * 并同步更新队伍总分与明细快照。
     *
     * @param round 当前回合
     */
    void calculateScore(GameContext gameContext, LycheeTeamState state, int round) {
        // 分数明细保持可解释：交付、果量、鲜度、时间、任务、悬赏、罚分分别记录。
        int durationRound = Optional.ofNullable(gameContext.getBean(GameConfig.class).orElse(null))
                .map(GameConfig::getRuntimeSettings)
                .map(RuntimeSettings::getMaxTime)
                .orElse(600);
        if (durationRound <= 0) {
            durationRound = 600;
        }
        LycheeScoreDetail scoreDetail = new LycheeScoreDetail();
        LycheeRuleSet ruleSet = LycheeGameRoleKeeper.ruleSet(gameContext);
        LycheeRuleSet.ScoringRules scoring = ruleSet.getScoring();
        int taskScore = cappedTaskScore(gameContext, state);
        int bountyScore = cappedBountyScore(gameContext, state);
        scoreDetail.setDelivery(adjustedDeliveryScore(scoring, scoring.getDeliveryScore(), taskScore));
        scoreDetail.setGoodFruit((int) Math.floor(state.getGoodFruit()
                / (double) Math.max(1, ruleSet.getInitial().getGoodFruit()) * scoring.getGoodFruitScore()));
        scoreDetail.setFreshness((int) Math.floor(state.getFreshness()
                / Math.max(1.0D, ruleSet.getInitial().getFreshness()) * scoring.getFreshnessScore()));
        int rawTimeScore = (int) Math.floor(Math.max(0, durationRound - round)
                / (double) durationRound * scoring.getTimeScore());
        scoreDetail.setTime(adjustedTimeScore(scoring, rawTimeScore, taskScore));
        scoreDetail.setTasks(taskScoreWithMilestones(scoring, taskScore));
        scoreDetail.setBounty(bountyScoreWithCompletionBonus(scoring, bountyScore));
        scoreDetail.setPenalty(state.getPenaltyScore());
        scoreDetail.setTotal(totalScore(scoreDetail));
        state.setScoreDetail(scoreDetail);
        state.setTotalScore(scoreDetail.getTotal());
    }

    /**
     * 已交付队伍后续获得任务分时，只刷新任务分和总分。
     *
     * 不重新调用 calculateScore，避免用当前回合覆盖原始交付时间分。
     */
    void applyTaskScoreToScoreDetail(GameContext gameContext, LycheeTeamState state) {
        LycheeScoreDetail scoreDetail = state.getScoreDetail();
        if (scoreDetail == null) {
            return;
        }
        LycheeRuleSet.ScoringRules scoring = LycheeGameRoleKeeper.ruleSet(gameContext).getScoring();
        scoreDetail.setTasks(taskScoreWithMilestones(scoring, cappedTaskScore(gameContext, state)));
        scoreDetail.setTotal(totalScore(scoreDetail));
        state.setTotalScore(scoreDetail.getTotal());
    }

    /**
     * 处理通用非法动作罚分。
     *
     * 先累计非法次数，再根据免罚次数过滤后按每次罚分叠加，并同步到统一罚分。
     */
    void applyIllegalPenalty(GameContext gameContext, LycheeTeamState state) {
        state.setIllegalActionCount(state.getIllegalActionCount() + 1);
        LycheeRuleSet.PenaltyRules penalty = LycheeGameRoleKeeper.ruleSet(gameContext).getPenalty();
        int chargeableCount = Math.max(0, state.getIllegalActionCount() - Math.max(0, penalty.getIllegalFreeCount()));
        int illegalPenalty = Math.min(Math.max(0, penalty.getIllegalPenaltyCap()),
                chargeableCount * Math.max(0, penalty.getIllegalPenaltyPerAction()));
        state.setIllegalPenaltyScore(illegalPenalty);
        refreshPenaltyScore(state);
        if (state.isDelivered()) {
            applyPenaltyToScoreDetail(state);
        }
    }

    /**
     * 统一刷新最终 penaltyScore（非法罚分 + 交付后罚分）。
     */
    private void refreshPenaltyScore(LycheeTeamState state) {
        state.setPenaltyScore(state.getIllegalPenaltyScore() + state.getPostDeliverPenaltyScore());
    }

    /**
     * 将罚分同步回得分明细，并重新计算可见总分。
     */
    private void applyPenaltyToScoreDetail(LycheeTeamState state) {
        LycheeScoreDetail scoreDetail = state.getScoreDetail();
        if (scoreDetail == null) {
            return;
        }
        scoreDetail.setPenalty(state.getPenaltyScore());
        scoreDetail.setTotal(totalScore(scoreDetail));
        state.setTotalScore(scoreDetail.getTotal());
    }

    /**
     * 计算任务得分并按任务积分上限截断，避免超额计入总分。
     */
    private int cappedTaskScore(GameContext gameContext, LycheeTeamState state) {
        int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getTaskScoreCap());
        return Math.min(cap, Math.max(0, state.getTaskScore()));
    }

    /**
     * 计算悬赏得分并按悬赏积分上限截断，避免超额计入总分。
     */
    private int cappedBountyScore(GameContext gameContext, LycheeTeamState state) {
        int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getBountyScoreCap());
        return Math.min(cap, Math.max(0, state.getBountyScore()));
    }

    /**
     * 根据任务参与度折减送达基础分，让完全直冲交付只能拿到保底送达分。
     */
    private int adjustedDeliveryScore(LycheeRuleSet.ScoringRules scoring, int rawDeliveryScore, int taskScore) {
        int fullTaskScore = Math.max(0, scoring.getDeliveryScoreFullTaskScore());
        if (fullTaskScore <= 0) {
            return Math.max(0, rawDeliveryScore);
        }
        double minFactor = Math.max(0.0D, Math.min(1.0D, scoring.getDeliveryScoreMinFactor()));
        double taskFactor = Math.min(1.0D, Math.max(0, taskScore) / (double) fullTaskScore);
        double factor = Math.max(minFactor, taskFactor);
        return (int) Math.floor(Math.max(0, rawDeliveryScore) * factor);
    }

    /**
     * 根据任务参与度折减时间分，避免完全直冲交付仍拿满时间优势。
     */
    private int adjustedTimeScore(LycheeRuleSet.ScoringRules scoring, int rawTimeScore, int taskScore) {
        int fullTaskScore = Math.max(0, scoring.getTimeScoreFullTaskScore());
        if (fullTaskScore <= 0) {
            return rawTimeScore;
        }
        double factor = Math.min(1.0D, Math.max(0, taskScore) / (double) fullTaskScore);
        return (int) Math.floor(Math.max(0, rawTimeScore) * factor);
    }

    /**
     * 在任务基础分上追加里程碑奖励，鼓励持续完成皇榜任务。
     */
    private int taskScoreWithMilestones(LycheeRuleSet.ScoringRules scoring, int taskScore) {
        int result = Math.max(0, taskScore);
        Map<String, Integer> milestones = Optional.ofNullable(scoring.getTaskMilestoneBonuses())
                .orElse(Collections.emptyMap());
        for (Map.Entry<String, Integer> entry : milestones.entrySet()) {
            int threshold = parsePositiveInt(entry.getKey());
            if (threshold > 0 && taskScore >= threshold) {
                result += Math.max(0, Optional.ofNullable(entry.getValue()).orElse(0));
            }
        }
        return Math.min(Math.max(0, scoring.getTaskScoreCap()), result);
    }

    /**
     * 完成至少一个破关悬赏后追加一次性奖励，奖励对抗型路线。
     */
    private int bountyScoreWithCompletionBonus(LycheeRuleSet.ScoringRules scoring, int bountyScore) {
        int result = Math.max(0, bountyScore);
        if (result > 0) {
            result += Math.max(0, scoring.getBountyCompletionBonus());
        }
        return result;
    }

    /** 解析配置中的正整数门槛，非法配置按无效门槛处理。 */
    private int parsePositiveInt(String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ex) {
            return -1;
        }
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
