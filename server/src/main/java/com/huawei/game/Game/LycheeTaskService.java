package com.huawei.game.Game;

import com.huawei.game.action.RoleAction;
import com.huawei.game.config.LycheeRuleSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 负责皇榜任务刷新、任务门槛和任务完成规则。
 */
class LycheeTaskService {
    private final LycheeGameRoleKeeper keeper;

    LycheeTaskService(LycheeGameRoleKeeper keeper) {
        this.keeper = keeper;
    }

    void refreshTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeRuleSet.TaskRules taskRules = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks();
        if (taskRules.getTemplates().isEmpty()) {
            return;
        }
        for (LycheeRuleSet.TaskRefreshRule refresh : taskRules.getRefreshes()) {
            if (!shouldRefreshTasks(gameContext, refresh, round)) {
                continue;
            }
            Set<String> batchTargetNodeIds = new HashSet<>();
            for (int i = 0; i < refresh.getCount(); i++) {
                if (LycheeGameRoleKeeper.matchState(gameContext).getTasks().size() >= taskRules.getMaxInstances()
                        || (!refresh.isRush() && activeNormalTaskCount(gameContext) >= taskRules.getMaxActive())) {
                    return;
                }
                Optional<LycheeTaskState> taskOpt = createTask(gameContext, refresh, round, batchTargetNodeIds);
                if (!taskOpt.isPresent()) {
                    continue;
                }
                LycheeTaskState task = taskOpt.get();
                batchTargetNodeIds.add(task.getNodeId());
                LycheeGameRoleKeeper.matchState(gameContext).getTasks().add(task);
                addEvent(roundEvents, round, "TASK_REFRESH")
                        .put("taskId", task.getTaskId())
                        .put("taskTemplateId", task.getTaskTemplateId())
                        .put("nodeId", task.getNodeId())
                        .put("expireRound", task.getExpireRound());
            }
        }
    }

    void completeRushRetroTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        if (!matchState.isRushActive() || matchState.getRushTriggerRound() != round) {
            return;
        }
        LycheeTaskState retroTask = matchState.getTasks()
                .stream()
                .filter(task -> "RUSH_VERIFY_GATE".equals(task.getProcessType()))
                .findFirst()
                .orElse(null);
        int configuredScore = retroTask == null ? 20 : Math.max(0, retroTask.getScore());
        for (LycheeTeamState state : LycheeGameRoleKeeper.getTeamStates(gameContext)) {
            if (state.isRushRetroTaskCompleted() || (!state.isVerified() && !state.isDelivered())) {
                continue;
            }
            int before = state.getTaskScore();
            int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getTaskScoreCap());
            state.setTaskScore(Math.min(cap, state.getTaskScore() + configuredScore));
            int awarded = state.getTaskScore() - before;
            state.setRushRetroTaskCompleted(true);
            if (retroTask != null && !retroTask.isCompleted()) {
                retroTask.setActive(false);
                retroTask.setCompleted(true);
                retroTask.setOwnerPlayerId(state.getPlayerId());
            }
            addEvent(roundEvents, round, "TASK_RETRO_COMPLETE")
                    .put("taskId", retroTask == null ? "T09_RUSH" : retroTask.getTaskId())
                    .put("playerId", state.getPlayerId())
                    .put("reason", state.isDelivered()
                            ? "RUSH_TRIGGERED_AFTER_DELIVERED" : "RUSH_TRIGGERED_AFTER_VERIFIED")
                    .put("scoreAwarded", awarded)
                    .put("taskScore", state.getTaskScore());
        }
    }

    void expireTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        for (LycheeTaskState task : LycheeGameRoleKeeper.matchState(gameContext).getTasks()) {
            if (!task.isActive() || task.isCompleted() || task.getExpireRound() <= 0 || round <= task.getExpireRound()) {
                continue;
            }
            task.setActive(false);
            addEvent(roundEvents, round, "TASK_EXPIRE")
                    .put("taskId", task.getTaskId())
                    .put("nodeId", task.getNodeId());
        }
    }

    void claimTask(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                   LycheeRoundEvents roundEvents) {
        String taskId = action == null ? null : action.getTaskId();
        LycheeTaskState task = findTask(gameContext, taskId).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "TASK_NOT_FOUND");
            return;
        }
        if (task.getExpireRound() > 0 && round > task.getExpireRound()) {
            task.setActive(false);
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "TASK_EXPIRED");
            return;
        }
        if (!Objects.equals(state.getCurrentNodeId(), task.getNodeId())) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        // 任务附加门槛统一配置在模板中，避免散落在动作分支里。
        LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
        if (!canStartTask(gameContext, state, task, template)) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "TASK_REQUIREMENT_NOT_MET");
            return;
        }
        if (!consumeTaskStartCost(state, template)) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        state.setProcessTaskId(task.getTaskId());
        keeper.startProcess(gameContext, state, "CLAIM_TASK", task.getNodeId(), task.getProcessRound(), round, roundEvents);
    }

    Optional<LycheeTaskState> findTask(GameContext gameContext, String taskId) {
        return LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> Objects.equals(task.getTaskId(), taskId))
                .findFirst();
    }

    Optional<LycheeRuleSet.TaskTemplateRule> taskTemplateRule(GameContext gameContext, LycheeTaskState task) {
        return LycheeGameRoleKeeper.ruleSet(gameContext).getTasks().getTemplates()
                .stream()
                .filter(template -> Objects.equals(template.getTaskTemplateId(), task.getTaskTemplateId()))
                .findFirst();
    }

    boolean canStartTask(GameContext gameContext, LycheeTeamState state, LycheeTaskState task,
                         LycheeRuleSet.TaskTemplateRule template) {
        if (template != null && template.getRequiredFreshness() > 0
                && state.getFreshness() < template.getRequiredFreshness()) {
            return false;
        }
        if ("CLEAR_OBSTACLE".equals(task.getProcessType())) {
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(task.getNodeId());
            return nodeState != null && nodeState.isHasObstacle();
        }
        return true;
    }

    boolean consumeTaskStartCost(LycheeTeamState state, LycheeRuleSet.TaskTemplateRule template) {
        if (template == null || template.getRequiredResourceTypes().isEmpty()) {
            return true;
        }
        for (String resourceType : template.getRequiredResourceTypes()) {
            if (state.getResources().getOrDefault(resourceType, 0) > 0) {
                LycheeResourceService.decrementResource(state.getResources(), resourceType, 1);
                return true;
            }
        }
        return false;
    }

    boolean hasTaskStartCost(LycheeTeamState state, LycheeRuleSet.TaskTemplateRule template) {
        if (template == null || template.getRequiredResourceTypes().isEmpty()) {
            return true;
        }
        return template.getRequiredResourceTypes()
                .stream()
                .anyMatch(resourceType -> state.getResources().getOrDefault(resourceType, 0) > 0);
    }

    Optional<LycheeTaskState> validTaskClaimForContest(GameContext gameContext, LycheeTeamState state,
                                                       RoleAction action, int round) {
        if (state == null || action == null) {
            return Optional.empty();
        }
        LycheeTaskState task = findTask(gameContext, action.getTaskId()).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            return Optional.empty();
        }
        if (task.getExpireRound() > 0 && round > task.getExpireRound()) {
            return Optional.empty();
        }
        if (!Objects.equals(state.getCurrentNodeId(), task.getNodeId())) {
            return Optional.empty();
        }
        LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
        if (!canStartTask(gameContext, state, task, template) || !hasTaskStartCost(state, template)) {
            return Optional.empty();
        }
        return Optional.of(task);
    }

    void completeClaimTask(GameContext gameContext, LycheeTeamState state, int round,
                           LycheeRoundEvents roundEvents) {
        LycheeTaskState task = findTask(gameContext, state.getProcessTaskId()).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "TASK_NOT_FOUND");
            state.setState("IDLE");
            return;
        }
        if ("CLEAR_OBSTACLE".equals(task.getProcessType())) {
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(task.getNodeId());
            if (nodeState != null) {
                nodeState.setHasObstacle(false);
                nodeState.setObstacleType(null);
            }
        }
        completeTask(gameContext, state, task, round, roundEvents);
    }

    void completeAutoTasks(GameContext gameContext, LycheeTeamState state, String nodeId,
                           String processType, int round, LycheeRoundEvents roundEvents) {
        if ("RUSH_VERIFY_GATE".equals(processType) && !LycheeGameRoleKeeper.isRushPhase(gameContext, round)) {
            return;
        }
        List<LycheeTaskState> tasks = LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> task.isActive() && !task.isCompleted())
                .filter(task -> Objects.equals(task.getNodeId(), nodeId))
                .filter(task -> Objects.equals(task.getProcessType(), processType))
                .collect(Collectors.toList());
        for (LycheeTaskState task : tasks) {
            if (task.getExpireRound() > 0 && round > task.getExpireRound()) {
                task.setActive(false);
                continue;
            }
            LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
            // 事件型任务不走 CLAIM_TASK，但仍复用模板上的鲜度等完成门槛。
            if (canStartTask(gameContext, state, task, template)) {
                completeTask(gameContext, state, task, round, roundEvents);
            }
        }
    }

    void completeResourceWindowTasks(GameContext gameContext, LycheeTeamState winner,
                                     LycheeContestState contest, int round,
                                     LycheeRoundEvents roundEvents) {
        List<LycheeTaskState> tasks = LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> task.isActive() && !task.isCompleted())
                .filter(task -> Objects.equals(task.getNodeId(), contest.getTargetNodeId()))
                .filter(task -> "WIN_RESOURCE_WINDOW".equals(task.getProcessType())
                        || "WIN_HORSE_WINDOW".equals(task.getProcessType()))
                .collect(Collectors.toList());
        for (LycheeTaskState task : tasks) {
            LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
            if (template == null || !template.getRequiredResourceTypes().contains(contest.getResourceType())) {
                continue;
            }
            if (task.getExpireRound() > 0 && round > task.getExpireRound()) {
                task.setActive(false);
                continue;
            }
            completeTask(gameContext, winner, task, round, roundEvents);
        }
    }

    void completeDockWindowTasks(GameContext gameContext, LycheeTeamState winner,
                                 LycheeContestState contest, int round,
                                 LycheeRoundEvents roundEvents) {
        List<LycheeTaskState> tasks = LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> task.isActive() && !task.isCompleted())
                .filter(task -> Objects.equals(task.getNodeId(), contest.getTargetNodeId()))
                .filter(task -> "WIN_DOCK_WINDOW".equals(task.getProcessType()))
                .collect(Collectors.toList());
        for (LycheeTaskState task : tasks) {
            if (task.getExpireRound() > 0 && round > task.getExpireRound()) {
                task.setActive(false);
                continue;
            }
            completeTask(gameContext, winner, task, round, roundEvents);
        }
    }

    private boolean shouldRefreshTasks(GameContext gameContext, LycheeRuleSet.TaskRefreshRule refresh, int round) {
        // 普通任务按配置轮次刷新；RUSH 任务只在实际触发急策的 Tick 刷新一次。
        if (refresh.isRush()) {
            LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
            return matchState.isRushActive() && matchState.getRushTriggerRound() == round;
        }
        return refresh.getRound() == round;
    }

    private Optional<LycheeTaskState> createTask(GameContext gameContext, LycheeRuleSet.TaskRefreshRule refresh,
                                                 int round, Set<String> batchTargetNodeIds) {
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        int sequence = matchState.getTaskSequence() + 1;
        matchState.setTaskSequence(sequence);
        List<LycheeRuleSet.TaskTemplateRule> templates = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks().getTemplates();
        LycheeRuleSet.TaskTemplateRule template = templates.get((sequence - 1) % templates.size());
        String nodeId = selectTaskTargetNode(gameContext, template, refresh, sequence, batchTargetNodeIds);
        if (nodeId == null) {
            return Optional.empty();
        }
        LycheeTaskState task = new LycheeTaskState();
        task.setTaskId(String.format("T_%03d", sequence));
        task.setTaskTemplateId(template.getTaskTemplateId());
        task.setName(template.getName());
        task.setNodeId(nodeId);
        task.setProcessType(template.getProcessType());
        task.setProcessRound(template.getProcessRound());
        task.setScore(template.getScore());
        task.setRefreshRound(round);
        task.setExpireRound(round + Math.max(0, refresh.getExpireRound()));
        task.setRush(refresh.isRush());
        return Optional.of(task);
    }

    private String selectTaskTargetNode(GameContext gameContext, LycheeRuleSet.TaskTemplateRule template,
                                        LycheeRuleSet.TaskRefreshRule refresh, int sequence,
                                        Set<String> batchTargetNodeIds) {
        List<String> candidateNodeIds = template.getCandidateNodeIds();
        if (candidateNodeIds.isEmpty()) {
            return null;
        }
        Set<String> occupiedNodeIds = LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(LycheeTeamState::getCurrentNodeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int startIndex = Math.floorMod(sequence - 1, candidateNodeIds.size());
        for (int offset = 0; offset < candidateNodeIds.size(); offset++) {
            String nodeId = candidateNodeIds.get((startIndex + offset) % candidateNodeIds.size());
            // 公平任务目标不能刷在队伍脚下，同一刷新批次内也不能重复。
            if (nodeId != null && !occupiedNodeIds.contains(nodeId) && !batchTargetNodeIds.contains(nodeId)
                    && taskTargetFair(gameContext, nodeId, template, refresh)) {
                return nodeId;
            }
        }
        return null;
    }

    private boolean taskTargetFair(GameContext gameContext, String targetNodeId,
                                   LycheeRuleSet.TaskTemplateRule template,
                                   LycheeRuleSet.TaskRefreshRule refresh) {
        List<Integer> arrivalRounds = LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(state -> theoreticalArrivalRound(gameContext, state.getCurrentNodeId(), targetNodeId))
                .collect(Collectors.toList());
        if (arrivalRounds.isEmpty() || arrivalRounds.stream().anyMatch(round -> round == Integer.MAX_VALUE)) {
            return false;
        }
        LycheeRuleSet.TaskRules taskRules = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks();
        int minArrivalRound = Math.max(0, taskRules.getMinTheoreticalArrivalRound());
        if (minArrivalRound > 0 && arrivalRounds.stream().anyMatch(round -> round < minArrivalRound)) {
            return false;
        }
        int maxDiffRound = Math.max(0, taskRules.getMaxTheoreticalArrivalDiffRound());
        int min = arrivalRounds.stream().min(Integer::compareTo).orElse(0);
        int max = arrivalRounds.stream().max(Integer::compareTo).orElse(0);
        if (maxDiffRound > 0 && max - min > maxDiffRound) {
            return false;
        }
        int expireRound = Math.max(0, refresh.getExpireRound());
        if (expireRound <= 0) {
            return true;
        }
        int processRound = Math.max(0, template.getProcessRound());
        // 生成出的任务必须保证双方理论上都能在过期前抵达并完成。
        return arrivalRounds.stream().allMatch(arrivalRound -> arrivalRound + processRound <= expireRound);
    }

    static int theoreticalArrivalRound(GameContext gameContext, String fromNodeId, String targetNodeId) {
        if (Objects.equals(fromNodeId, targetNodeId)) {
            return 0;
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        Map<String, Integer> distance = new HashMap<>();
        PriorityQueue<String> queue = new PriorityQueue<>(
                Comparator.comparingInt(nodeId -> distance.getOrDefault(nodeId, Integer.MAX_VALUE)));
        distance.put(fromNodeId, 0);
        queue.add(fromNodeId);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            int currentDistance = distance.getOrDefault(current, Integer.MAX_VALUE);
            if (Objects.equals(current, targetNodeId)) {
                return currentDistance;
            }
            for (GameMapEdge edge : map.getEdges()) {
                String next = nextNodeOnEdge(edge, current);
                if (next == null) {
                    continue;
                }
                int candidate = currentDistance + theoreticalEdgeCost(gameContext, edge);
                if (candidate < distance.getOrDefault(next, Integer.MAX_VALUE)) {
                    distance.put(next, candidate);
                    queue.remove(next);
                    queue.add(next);
                }
            }
        }
        return Integer.MAX_VALUE;
    }

    private static String nextNodeOnEdge(GameMapEdge edge, String currentNodeId) {
        if (Objects.equals(edge.getFromNode(), currentNodeId)) {
            return edge.getToNode();
        }
        if (edge.isBidirectional() && Objects.equals(edge.getToNode(), currentNodeId)) {
            return edge.getFromNode();
        }
        return null;
    }

    private static int theoreticalEdgeCost(GameContext gameContext, GameMapEdge edge) {
        // 任务刷新公平性只使用静态路线成本；实时天气和 Buff 不参与估算。
        return Math.max(1, (int) Math.ceil(edge.getDistance()
                * LycheeWeatherFreshnessService.routeCostMultiplier(gameContext, edge.getRouteType())));
    }

    private long activeNormalTaskCount(GameContext gameContext) {
        return LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(LycheeTaskState::isActive)
                .filter(task -> !task.isRush())
                .count();
    }

    private void completeTask(GameContext gameContext, LycheeTeamState state, LycheeTaskState task, int round,
                              LycheeRoundEvents roundEvents) {
        task.setActive(false);
        task.setCompleted(true);
        task.setOwnerPlayerId(state.getPlayerId());
        int before = state.getTaskScore();
        int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getTaskScoreCap());
        state.setTaskScore(Math.min(cap, state.getTaskScore() + Math.max(0, task.getScore())));
        state.setState("IDLE");
        addEvent(roundEvents, round, "TASK_COMPLETE")
                .put("playerId", state.getPlayerId())
                .put("taskId", task.getTaskId())
                .put("score", state.getTaskScore() - before)
                .put("taskScore", state.getTaskScore());
    }

    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.getEvents().add(event);
        return event;
    }
}
