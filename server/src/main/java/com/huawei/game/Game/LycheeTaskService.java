package com.huawei.game.Game;

import com.huawei.game.action.RoleAction;
import com.huawei.game.config.LycheeRuleSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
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
    /** 单路线桶最大补偿任务数，防止某一路线长期不可刷时无限累积。 */
    private static final int MAX_REFRESH_DEBT_PER_BUCKET = 3;

    /** 执行器。 */
    private final LycheeGameRoleKeeper keeper;

    /** 计分服务。 */
    private final LycheeScoringService scoringService;

    /** 创建对象实例。 */
    LycheeTaskService(LycheeGameRoleKeeper keeper, LycheeScoringService scoringService) {
        this.keeper = keeper;
        this.scoringService = scoringService;
    }

    // 刷新皇榜任务：按回合规则生成新任务并记日志。
    void refreshTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeRuleSet.TaskRules taskRules = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks();
        if (LycheeGameRoleKeeper.isRushPhase(gameContext, round)) {
            return;
        }
        if (taskRules.getTemplates().isEmpty()) {
            return;
        }
        boolean debtApplied = false;
        for (LycheeRuleSet.TaskRefreshRule refresh : taskRules.getRefreshes()) {
            if (!shouldRefreshTasks(refresh, round)) {
                continue;
            }
            List<LycheeRuleSet.TaskTemplateRule> templates = templatesForRefresh(gameContext);
            if (templates.isEmpty()) {
                continue;
            }
            Set<String> batchTargetNodeIds = new HashSet<>();
            List<String> plannedRouteBuckets = plannedRouteBuckets(gameContext, refresh, debtApplied);
            debtApplied = true;
            for (int i = 0; i < plannedRouteBuckets.size(); i++) {
                if (taskInstanceCount(gameContext) >= taskRules.getMaxInstances()
                        || activeTaskCount(gameContext, round) >= taskRules.getMaxActive()) {
                    recordRefreshDebt(gameContext, plannedRouteBuckets.subList(i, plannedRouteBuckets.size()));
                    return;
                }
                String routeBucket = plannedRouteBuckets.get(i);
                Optional<LycheeTaskState> taskOpt = createTask(gameContext, refresh, templates, routeBucket,
                        round, batchTargetNodeIds);
                if (!taskOpt.isPresent()) {
                    recordRefreshDebt(gameContext, routeBucket);
                    continue;
                }
                LycheeTaskState task = taskOpt.get();
                batchTargetNodeIds.add(task.getNodeId());
                LycheeGameRoleKeeper.matchState(gameContext).getTasks().add(task);
                addEvent(roundEvents, round, "TASK_REFRESH")
                        .put("taskId", task.getTaskId())
                        .put("taskTemplateId", task.getTaskTemplateId())
                        .put("nodeId", task.getNodeId())
                        .put("routeBucket", task.getRouteBucket())
                        .put("expireRound", task.getExpireRound());
            }
        }
    }

    // 急策触发后补发任务分：只在急策触发回合给已达门或已交付队伍结算。
    // 到期任务失效：过期的任务从活跃池移除。
    void expireTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        for (LycheeTaskState task : LycheeGameRoleKeeper.matchState(gameContext).getTasks()) {
            if (!task.isActive() || task.isCompleted() || task.getExpireRound() <= 0 || round < task.getExpireRound()) {
                continue;
            }
            if (isTaskInActiveContest(gameContext, task)) {
                continue;
            }
            if (isTaskInDrawRestFreeze(gameContext, task)) {
                continue;
            }
            if (isTaskInDrawCooldown(gameContext, task, round)) {
                continue;
            }
            if (isTaskProtected(task)) {
                if (isProtectionOwnerProcessing(gameContext, task)) {
                    continue;
                }
                expireTask(task, round, roundEvents, "EXPIRED_AFTER_PROTECTION_INTERRUPT", true);
                continue;
            }
            expireTask(task, round, roundEvents, "EXPIRED", false);
        }
    }

    // 处理 CLAIM_TASK 前置校验：任务存在、在位、未过期、资源与鲜度都满足才进入读条。
    void claimTask(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                   LycheeRoundEvents roundEvents) {
        String taskId = action == null ? null : action.getTaskId();
        LycheeTaskState task = findTask(gameContext, taskId).orElse(null);
        if (task == null) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_NOT_FOUND");
            return;
        }
        if (isTaskProtectedForOther(task, state)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_PROTECTED");
            return;
        }
        if (keeper.rejectIfTaskObjectBusy(gameContext, state, task.getTaskId(), round, roundEvents)) {
            return;
        }
        if (!task.isActive() || task.isCompleted()) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_NOT_FOUND");
            return;
        }
        if (task.getExpireRound() > 0 && round >= task.getExpireRound()) {
            task.setActive(false);
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_EXPIRED");
            return;
        }
        if (!canReachTaskStartNode(gameContext, state, task)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        // 任务附加门槛统一配置在模板中，避免散落在动作分支里。
        LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
        if (!canStartTask(gameContext, state, task, template)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_REQUIREMENT_NOT_MET");
            return;
        }
        if (!consumeTaskStartCost(state, template)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        state.setProcessTaskId(task.getTaskId());
        int processRound = keeper.processRound(gameContext, state, task.getNodeId(), "CLAIM_TASK",
                task.getProcessRound(), round, roundEvents);
        keeper.startProcess(gameContext, state, "CLAIM_TASK", task.getNodeId(), processRound, round, roundEvents);
    }

    // 按taskId查找任务，供动作和窗口争夺统一使用。
    Optional<LycheeTaskState> findTask(GameContext gameContext, String taskId) {
        return LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> Objects.equals(task.getTaskId(), taskId))
                .findFirst();
    }

    // 查找任务模板：任务执行/校验统一走模板定义。
    Optional<LycheeRuleSet.TaskTemplateRule> taskTemplateRule(GameContext gameContext, LycheeTaskState task) {
        if (task == null) {
            return Optional.empty();
        }
        return LycheeGameRoleKeeper.ruleSet(gameContext).getTasks().getTemplates()
                .stream()
                .filter(template -> Objects.equals(template.getTaskTemplateId(), task.getTaskTemplateId()))
                .findFirst();
    }

    // 判断任务是否可开始：鲜度和节点状态都满足才允许。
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

    // 消耗任务启动资源：仅扣减一类满足需求的资源。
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

    // 校验任务启动资源是否足够，但不修改状态。
    boolean hasTaskStartCost(LycheeTeamState state, LycheeRuleSet.TaskTemplateRule template) {
        if (template == null || template.getRequiredResourceTypes().isEmpty()) {
            return true;
        }
        return template.getRequiredResourceTypes()
                .stream()
                .anyMatch(resourceType -> state.getResources().getOrDefault(resourceType, 0) > 0);
    }

    // 供窗口争夺校验的任务领取逻辑：只允许满足到位条件和启动成本的任务进入争夺。
    Optional<LycheeTaskState> validTaskClaimForContest(GameContext gameContext, LycheeTeamState state,
                                                       RoleAction action, int round) {
        if (state == null || action == null) {
            return Optional.empty();
        }
        LycheeTaskState task = findTask(gameContext, action.getTaskId()).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            return Optional.empty();
        }
        if (isTaskProtected(task)) {
            return Optional.empty();
        }
        if (task.getExpireRound() > 0 && round >= task.getExpireRound()) {
            return Optional.empty();
        }
        if (!canReachTaskStartNode(gameContext, state, task)) {
            return Optional.empty();
        }
        LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
        if (!canStartTask(gameContext, state, task, template) || !hasTaskStartCost(state, template)) {
            return Optional.empty();
        }
        return Optional.of(task);
    }

    /** 清障类任务允许主车在目标节点或相邻节点启动，其他任务仍要求站在目标节点。 */
    private boolean canReachTaskStartNode(GameContext gameContext, LycheeTeamState state, LycheeTaskState task) {
        if (Objects.equals(state.getCurrentNodeId(), task.getNodeId())) {
            return true;
        }
        return "CLEAR_OBSTACLE".equals(task.getProcessType())
                && LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), task.getNodeId()).isPresent();
    }

    // 主/竞逐读条完成后，按任务模板收尾，处理清障类副作用并结算任务完成。
    void completeClaimTask(GameContext gameContext, LycheeTeamState state, int round,
                           LycheeRoundEvents roundEvents) {
        LycheeTaskState task = findTask(gameContext, state.getProcessTaskId()).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_NOT_FOUND");
            state.setState("IDLE");
            keeper.clearAppliedScoutMarker(state);
            return;
        }
        if (isTaskProtectedForOther(task, state)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TASK_PROTECTED");
            state.setState("IDLE");
            keeper.clearAppliedScoutMarker(state);
            return;
        }
        if ("CLEAR_OBSTACLE".equals(task.getProcessType())) {
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(task.getNodeId());
            if (nodeState != null) {
                nodeState.setHasObstacle(false);
                nodeState.setObstacleType(null);
                keeper.markObstacleResidue(gameContext, nodeState, state, round);
            }
        }
        completeTask(gameContext, state, task, round, roundEvents);
        keeper.consumeAppliedScoutMarker(gameContext, state, round, roundEvents);
    }

    // T04清障任务的目标障碍被任务外动作清除时，任务直接失败且不补刷。
    void failClearObstacleTasksForLostTarget(GameContext gameContext, String nodeId, int round,
                                             LycheeRoundEvents roundEvents) {
        LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> task.isActive() && !task.isCompleted() && !task.isFailed())
                .filter(task -> Objects.equals(task.getNodeId(), nodeId))
                .filter(task -> "CLEAR_OBSTACLE".equals(task.getProcessType()))
                .forEach(task -> {
                    task.setActive(false);
                    task.setFailed(true);
                    task.setFailureReason("FAILED_TARGET_LOST");
                    task.setProtectionPlayerId(0);
                    addEvent(roundEvents, round, "TASK_TARGET_LOST")
                            .put("taskId", task.getTaskId())
                            .put("targetNodeId", nodeId)
                            .put("reason", "OBSTACLE_CLEARED");
                });
    }

    // 自动完成类型任务：交付、验宫、窗口触发任务在到达目标时统一收口。
    void completeAutoTasks(GameContext gameContext, LycheeTeamState state, String nodeId,
                           String processType, int round, LycheeRoundEvents roundEvents) {
        List<LycheeTaskState> tasks = LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> task.isActive() && !task.isCompleted())
                .filter(task -> Objects.equals(task.getNodeId(), nodeId))
                .filter(task -> Objects.equals(task.getProcessType(), processType))
                .collect(Collectors.toList());
        for (LycheeTaskState task : tasks) {
            if (task.getExpireRound() > 0 && round >= task.getExpireRound()) {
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

    // 资源窗口胜利后触发对应任务：按资源类型匹配并结算对应任务目标。
    void completeResourceWindowTasks(GameContext gameContext, LycheeTeamState winner,
                                     LycheeContestState contest, int round,
                                     LycheeRoundEvents roundEvents) {
        // Window wins grant the window benefit only; task score still requires CLAIM_TASK.
    }

    // 码头窗口胜利后触发任务完成，按任务目标节点和类型过滤。
    void completeDockWindowTasks(GameContext gameContext, LycheeTeamState winner,
                                 LycheeContestState contest, int round,
                                 LycheeRoundEvents roundEvents) {
        // Window wins grant the window benefit only; task score still requires CLAIM_TASK.
    }

    // 窗口胜方在原过期时间之后获得唯一处理机会，处理成功前任务不自然过期。
    void protectExpiredTaskForWinner(LycheeTaskState task, LycheeTeamState winner, int round,
                                     LycheeRoundEvents roundEvents) {
        if (task == null || winner == null || !isTaskPastExpire(task, round)) {
            return;
        }
        task.setProtectionPlayerId(winner.getPlayerId());
        addEvent(roundEvents, round, "TASK_PROTECTION_START")
                .put("taskId", task.getTaskId())
                .put("playerId", winner.getPlayerId())
                .put("expireRound", task.getExpireRound());
    }

    // TASK 窗口平局后，只冻结双方休整期，不延长重复争夺抑制期。
    void freezeTaskExpiryAfterWindowDraw(LycheeTaskState task, int freezeRound) {
        if (task == null || !task.isActive() || task.isCompleted() || task.getExpireRound() <= 0 || freezeRound <= 0) {
            return;
        }
        task.setExpireRound(task.getExpireRound() + freezeRound);
    }

    void pauseTaskExpiryForDrawCooldown(LycheeTaskState task, int round, int cooldownRound) {
        if (task == null || !task.isActive() || task.isCompleted()
                || task.getExpireRound() <= 0 || cooldownRound <= 0) {
            return;
        }
        int remainingRound = Math.max(1, task.getExpireRound() - round);
        task.setExpireRound(round + cooldownRound + remainingRound);
    }

    // 胜方保护机会无法启动或中断时，任务进入保护失败过期。
    void expireTaskAfterProtectionInterrupt(GameContext gameContext, LycheeTaskState task, int round,
                                            LycheeRoundEvents roundEvents) {
        if (task != null && task.isActive() && !task.isCompleted() && isTaskPastExpire(task, round)) {
            expireTask(task, round, roundEvents, "EXPIRED_AFTER_PROTECTION_INTERRUPT", true);
        }
    }

    // 判断当前回合是否该执行这条刷新规则。
    private boolean shouldRefreshTasks(LycheeRuleSet.TaskRefreshRule refresh, int round) {
        return refresh.getRound() == round;
    }

    // 返回当前任务模板池。
    private List<LycheeRuleSet.TaskTemplateRule> templatesForRefresh(GameContext gameContext) {
        return LycheeGameRoleKeeper.ruleSet(gameContext).getTasks().getTemplates();
    }

    // 生成单条任务实例：分配唯一ID、刷新来源和过期回合。
    private Optional<LycheeTaskState> createTask(GameContext gameContext, LycheeRuleSet.TaskRefreshRule refresh,
                                                 List<LycheeRuleSet.TaskTemplateRule> templates,
                                                 String routeBucket, int round,
                                                 Set<String> batchTargetNodeIds) {
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        int sequence = matchState.getTaskSequence() + 1;
        TaskSpawnCandidate candidate = selectTaskSpawnCandidate(gameContext, templates, refresh, sequence,
                routeBucket, batchTargetNodeIds)
                .orElse(null);
        if (candidate == null) {
            return Optional.empty();
        }
        matchState.setTaskSequence(sequence);
        LycheeRuleSet.TaskTemplateRule template = candidate.template;
        String nodeId = candidate.nodeId;
        LycheeTaskState task = new LycheeTaskState();
        task.setTaskId(String.format("T_%03d", sequence));
        task.setTaskTemplateId(template.getTaskTemplateId());
        task.setName(template.getName());
        task.setNodeId(nodeId);
        task.setRouteBucket(routeBucketForNode(gameContext, routeBucket, nodeId));
        task.setProcessType(template.getProcessType());
        task.setProcessRound(template.getProcessRound());
        task.setScore(template.getScore());
        task.setRefreshRound(round);
        int expireOffset = Math.max(0, refresh.getExpireRound());
        task.setExpireRound(expireOffset == 0 ? 0 : round + expireOffset);
        return Optional.of(task);
    }

    private String routeBucketForRefresh(LycheeRuleSet.TaskRefreshRule refresh, int index) {
        if (refresh == null || refresh.getRouteBuckets() == null || refresh.getRouteBuckets().isEmpty()) {
            return null;
        }
        int routeIndex = Math.floorMod(index, refresh.getRouteBuckets().size());
        return normalizeRouteBucket(refresh.getRouteBuckets().get(routeIndex));
    }

    // 在同一路线桶内先轮转模板，再轮转节点；某个模板不可生成时继续尝试下一个模板。
    private Optional<TaskSpawnCandidate> selectTaskSpawnCandidate(GameContext gameContext,
                                                                  List<LycheeRuleSet.TaskTemplateRule> templates,
                                                                  LycheeRuleSet.TaskRefreshRule refresh,
                                                                  int sequence, String routeBucket,
                                                                  Set<String> batchTargetNodeIds) {
        for (LycheeRuleSet.TaskTemplateRule template : orderedTaskTemplates(gameContext, templates, sequence,
                routeBucket)) {
            String nodeId = selectTaskTargetNode(gameContext, template, refresh, sequence, routeBucket,
                    batchTargetNodeIds);
            if (nodeId != null) {
                return Optional.of(new TaskSpawnCandidate(template, nodeId));
            }
        }
        return Optional.empty();
    }

    // 根据任务序号生成模板轮转顺序，避免刷新始终从同一个模板开始。
    private List<LycheeRuleSet.TaskTemplateRule> orderedTaskTemplates(GameContext gameContext,
                                                                      List<LycheeRuleSet.TaskTemplateRule> templates,
                                                                      int sequence, String routeBucket) {
        List<LycheeRuleSet.TaskTemplateRule> ordered = new ArrayList<>();
        if (templates == null || templates.isEmpty()) {
            return ordered;
        }
        Set<String> routeNodeIds = routeNodeIds(gameContext, routeBucket);
        int startIndex = Math.floorMod(sequence - 1, templates.size());
        if (routeNodeIds.isEmpty()) {
            ordered.add(templates.get(startIndex));
            return ordered;
        }
        for (int offset = 0; offset < templates.size(); offset++) {
            LycheeRuleSet.TaskTemplateRule template = templates.get((startIndex + offset) % templates.size());
            if (templateMatchesRouteBucket(template, routeNodeIds)) {
                ordered.add(template);
            }
        }
        return ordered;
    }

    private boolean templateMatchesRouteBucket(LycheeRuleSet.TaskTemplateRule template, Set<String> routeNodeIds) {
        return template != null && template.getCandidateNodeIds()
                .stream()
                .anyMatch(routeNodeIds::contains);
    }

    private Set<String> routeNodeIds(GameContext gameContext, String routeBucket) {
        Set<String> nodeIds = new HashSet<>();
        String bucket = normalizeRouteBucket(routeBucket);
        if (bucket == null) {
            return nodeIds;
        }
        Map<String, List<String>> buckets = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks().getRouteTaskBuckets();
        if (buckets == null || buckets.isEmpty()) {
            return nodeIds;
        }
        List<String> configured = buckets.get(bucket);
        if (configured == null) {
            configured = buckets.entrySet()
                    .stream()
                    .filter(entry -> Objects.equals(normalizeRouteBucket(entry.getKey()), bucket))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
        }
        if (configured != null) {
            configured.stream()
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(value -> !value.isEmpty())
                    .forEach(nodeIds::add);
        }
        return nodeIds;
    }

    private String routeBucketForNode(GameContext gameContext, String routeBucket, String nodeId) {
        String bucket = normalizeRouteBucket(routeBucket);
        if (bucket != null) {
            return bucket;
        }
        if (nodeId == null) {
            return null;
        }
        Map<String, List<String>> buckets = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks().getRouteTaskBuckets();
        if (buckets == null || buckets.isEmpty()) {
            return null;
        }
        return buckets.entrySet()
                .stream()
                .filter(entry -> entry.getValue() != null && entry.getValue().contains(nodeId))
                .map(entry -> normalizeRouteBucket(entry.getKey()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String normalizeRouteBucket(String routeBucket) {
        if (routeBucket == null) {
            return null;
        }
        String normalized = routeBucket.trim();
        return normalized.isEmpty() ? null : normalized.toUpperCase(Locale.ROOT);
    }

    // 选目标节点：基于候选列表、当前占用、同批互斥和公平性约束。
    private String selectTaskTargetNode(GameContext gameContext, LycheeRuleSet.TaskTemplateRule template,
                                        LycheeRuleSet.TaskRefreshRule refresh, int sequence,
                                        String routeBucket, Set<String> batchTargetNodeIds) {
        List<String> candidateNodeIds = template.getCandidateNodeIds();
        if (candidateNodeIds.isEmpty()) {
            return null;
        }
        Set<String> routeNodeIds = routeNodeIds(gameContext, routeBucket);
        Set<String> occupiedNodeIds = LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(LycheeTeamState::getCurrentNodeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int startIndex = candidateStartIndex(gameContext, template, routeBucket, sequence, candidateNodeIds.size());
        for (int offset = 0; offset < candidateNodeIds.size(); offset++) {
            String nodeId = candidateNodeIds.get((startIndex + offset) % candidateNodeIds.size());
            // 公平任务目标不能刷在队伍脚下，同一刷新批次内也不能重复。
            if (nodeId != null && (routeNodeIds.isEmpty() || routeNodeIds.contains(nodeId))
                    && !occupiedNodeIds.contains(nodeId) && !batchTargetNodeIds.contains(nodeId)
                    && taskTargetRefreshable(gameContext, nodeId, template, batchTargetNodeIds)
                    && taskTargetFair(gameContext, nodeId, template, refresh)) {
                return nodeId;
            }
        }
        return null;
    }

    // 同模板同路线桶按已生成任务数轮转节点，避免全局任务序号影响首批 ROAD/WATER/MOUNTAIN 阶段点。
    private int candidateStartIndex(GameContext gameContext, LycheeRuleSet.TaskTemplateRule template,
                                    String routeBucket, int sequence, int candidateSize) {
        if (candidateSize <= 0) {
            return 0;
        }
        String bucket = normalizeRouteBucket(routeBucket);
        if (bucket == null || template == null) {
            return Math.floorMod(sequence - 1, candidateSize);
        }
        long sameTemplateBucketCount = LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(task -> Objects.equals(template.getTaskTemplateId(), task.getTaskTemplateId()))
                .filter(task -> Objects.equals(bucket, normalizeRouteBucket(task.getRouteBucket())))
                .count();
        return Math.floorMod((int) sameTemplateBucketCount, candidateSize);
    }

    /** 任务刷新候选：模板和最终节点必须同时确定后，才会真正消耗任务序号。 */
    private static final class TaskSpawnCandidate {
        /** 任务模板。 */
        private final LycheeRuleSet.TaskTemplateRule template;

        /** 任务目标节点。 */
        private final String nodeId;

        private TaskSpawnCandidate(LycheeRuleSet.TaskTemplateRule template, String nodeId) {
            this.template = template;
            this.nodeId = nodeId;
        }
    }

    // 本批刷新先偿还上一批失败的路线桶，再追加当前刷新规则中的路线桶。
    private List<String> plannedRouteBuckets(GameContext gameContext, LycheeRuleSet.TaskRefreshRule refresh,
                                             boolean debtApplied) {
        List<String> routeBuckets = new ArrayList<>();
        if (!debtApplied) {
            routeBuckets.addAll(drainRefreshDebt(gameContext));
        }
        for (int i = 0; i < refresh.getCount(); i++) {
            routeBuckets.add(routeBucketForRefresh(refresh, i));
        }
        return routeBuckets;
    }

    // 取出并清空补偿账本；按配置中的路线桶顺序偿还，保证 ROAD/WATER/MOUNTAIN 顺序稳定。
    private List<String> drainRefreshDebt(GameContext gameContext) {
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        Map<String, Integer> debtByBucket = matchState.getTaskRefreshDebtByBucket();
        List<String> debtBuckets = new ArrayList<>();
        if (debtByBucket.isEmpty()) {
            return debtBuckets;
        }
        LycheeRuleSet.TaskRules taskRules = LycheeGameRoleKeeper.ruleSet(gameContext).getTasks();
        Set<String> drainedBuckets = new HashSet<>();
        for (String configuredBucket : taskRules.getRouteTaskBuckets().keySet()) {
            String bucket = normalizeRouteBucket(configuredBucket);
            appendDebtBuckets(debtBuckets, debtByBucket, drainedBuckets, bucket);
        }
        for (String bucket : new ArrayList<>(debtByBucket.keySet())) {
            appendDebtBuckets(debtBuckets, debtByBucket, drainedBuckets, normalizeRouteBucket(bucket));
        }
        debtByBucket.clear();
        return debtBuckets;
    }

    private void appendDebtBuckets(List<String> debtBuckets, Map<String, Integer> debtByBucket,
                                   Set<String> drainedBuckets, String bucket) {
        if (bucket == null || drainedBuckets.contains(bucket)) {
            return;
        }
        int count = Math.max(0, debtByBucket.getOrDefault(bucket, 0));
        for (int i = 0; i < count; i++) {
            debtBuckets.add(bucket);
        }
        drainedBuckets.add(bucket);
    }

    private void recordRefreshDebt(GameContext gameContext, List<String> routeBuckets) {
        if (routeBuckets == null) {
            return;
        }
        routeBuckets.forEach(routeBucket -> recordRefreshDebt(gameContext, routeBucket));
    }

    // 记录刷新失败的路线桶，下一次计划刷新优先补偿；空桶沿用旧逻辑，不进入补偿账本。
    private void recordRefreshDebt(GameContext gameContext, String routeBucket) {
        String bucket = normalizeRouteBucket(routeBucket);
        if (bucket == null) {
            return;
        }
        Map<String, Integer> debtByBucket = LycheeGameRoleKeeper.matchState(gameContext).getTaskRefreshDebtByBucket();
        int nextDebt = Math.min(MAX_REFRESH_DEBT_PER_BUCKET, debtByBucket.getOrDefault(bucket, 0) + 1);
        debtByBucket.put(bucket, nextDebt);
    }

    // 刷新前校验任务目标是否仍可生成；T04 必须绑定仍存在的障碍，且合法处理站位不能已被任一队伍占用。
    private boolean taskTargetRefreshable(GameContext gameContext, String targetNodeId,
                                          LycheeRuleSet.TaskTemplateRule template,
                                          Set<String> batchTargetNodeIds) {
        if (targetNodeId == null || batchTargetNodeIds.contains(targetNodeId)) {
            return false;
        }
        Set<String> startNodeIds = taskStartNodeIds(gameContext, targetNodeId, template);
        if (template != null && "CLEAR_OBSTACLE".equals(template.getProcessType())) {
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
            if (nodeState == null || !nodeState.isHasObstacle()) {
                return false;
            }
        }
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(LycheeTeamState::getCurrentNodeId)
                .filter(Objects::nonNull)
                .noneMatch(startNodeIds::contains);
    }

    // 判断目标公平：校验双方到达区间差距、最小到达阈值和过期前完成窗口。
    private boolean taskTargetFair(GameContext gameContext, String targetNodeId,
                                   LycheeRuleSet.TaskTemplateRule template,
                                   LycheeRuleSet.TaskRefreshRule refresh) {
        Set<String> startNodeIds = taskStartNodeIds(gameContext, targetNodeId, template);
        List<Integer> arrivalRounds = LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(state -> theoreticalArrivalRound(gameContext, state, startNodeIds))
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

    // 任务刷新用最短路估算（静态边权），用于公平和可达性判断。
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

    // 从一条边找下一跳，兼容双向边定义。
    private static String nextNodeOnEdge(GameMapEdge edge, String currentNodeId) {
        if (Objects.equals(edge.getFromNode(), currentNodeId)) {
            return edge.getToNode();
        }
        if (edge.isBidirectional() && Objects.equals(edge.getToNode(), currentNodeId)) {
            return edge.getFromNode();
        }
        return null;
    }

    // 静态任务估算路权，不参与buff和动态天气修正。
    private static int theoreticalEdgeCost(GameContext gameContext, GameMapEdge edge) {
        // 任务刷新公平性只使用静态路线成本；实时天气和 Buff 不参与估算。
        return Math.max(1, (int) Math.ceil(edge.getDistance()
                * LycheeWeatherFreshnessService.routeCostMultiplier(gameContext, edge.getRouteType())));
    }

    // 只统计当前可由单方直接处理的任务；窗口、保护、DRAW 冷却中的任务不占刷新名额。
    private long activeTaskCount(GameContext gameContext, int round) {
        return LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .filter(LycheeTaskState::isActive)
                .filter(task -> !isTaskInActiveContest(gameContext, task))
                .filter(task -> !isTaskProtected(task))
                .filter(task -> !isTaskInDrawCooldown(gameContext, task, round))
                .count();
    }

    // 统计全部皇榜任务实例，用于控制任务池上限。
    private long taskInstanceCount(GameContext gameContext) {
        return LycheeGameRoleKeeper.matchState(gameContext).getTasks()
                .stream()
                .count();
    }

    // 判断任务是否已超过原过期回合；expireRound=0 表示不过期。
    private boolean isTaskPastExpire(LycheeTaskState task, int round) {
        return task != null && task.getExpireRound() > 0 && round >= task.getExpireRound();
    }

    // 是否正在窗口争夺中；窗口期间自然过期冻结。
    private boolean isTaskInActiveContest(GameContext gameContext, LycheeTaskState task) {
        return LycheeGameRoleKeeper.matchState(gameContext).getActiveContests()
                .stream()
                .anyMatch(contest -> !contest.isResolved()
                        && "TASK".equals(contest.getContestType())
                        && Objects.equals(contest.getTaskId(), task.getTaskId()));
    }

    // 任务对象处于重复平局冷却时不可单方处理，因此不占普通任务刷新名额。
    private boolean isTaskInDrawCooldown(GameContext gameContext, LycheeTaskState task, int round) {
        if (task == null || task.getTaskId() == null) {
            return false;
        }
        String taskMarker = ":" + task.getTaskId() + ":";
        return LycheeGameRoleKeeper.matchState(gameContext).getWindowDrawSuppressUntilRound()
                .entrySet()
                .stream()
                .anyMatch(entry -> entry.getValue() != null
                        && entry.getValue() >= round
                        && entry.getKey() != null
                        && entry.getKey().startsWith("TASK:")
                        && entry.getKey().contains(taskMarker));
    }

    private boolean isTaskInDrawRestFreeze(GameContext gameContext, LycheeTaskState task) {
        if (task == null || task.getTaskId() == null) {
            return false;
        }
        return LycheeGameRoleKeeper.matchState(gameContext).getActiveContests()
                .stream()
                .filter(contest -> contest.isResolved()
                        && "TASK".equals(contest.getContestType())
                        && "DRAW".equals(contest.getWinnerTeamId())
                        && Objects.equals(contest.getTaskId(), task.getTaskId()))
                .anyMatch(contest -> isContestParticipantInDrawRest(gameContext, contest, contest.getRedPlayerId())
                        || isContestParticipantInDrawRest(gameContext, contest, contest.getBluePlayerId()));
    }

    private boolean isContestParticipantInDrawRest(GameContext gameContext, LycheeContestState contest,
                                                   int playerId) {
        LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, playerId).orElse(null);
        return state != null
                && "RESTING".equals(state.getCurrentProcessType())
                && state.getProcessRemainingRound() > 0
                && state.getProcessStartedRound() == contest.getDeadlineRound()
                && Objects.equals(state.getProcessTargetNodeId(), contest.getTargetNodeId());
    }

    // 是否处于胜方保护期。
    private boolean isTaskProtected(LycheeTaskState task) {
        return task != null && task.getProtectionPlayerId() > 0;
    }

    // 保护期只允许窗口胜方继续完成。
    private boolean isTaskProtectedForOther(LycheeTaskState task, LycheeTeamState state) {
        return isTaskProtected(task) && (state == null || task.getProtectionPlayerId() != state.getPlayerId());
    }

    // 保护期要求胜方保持对应任务读条，否则视为保护机会中断。
    private boolean isProtectionOwnerProcessing(GameContext gameContext, LycheeTaskState task) {
        LycheeTeamState owner = gameContext.getBean(LycheeTeamState.class, task.getProtectionPlayerId()).orElse(null);
        return owner != null
                && !owner.isRetired()
                && "CLAIM_TASK".equals(owner.getCurrentProcessType())
                && Objects.equals(owner.getProcessTaskId(), task.getTaskId())
                && Objects.equals(owner.getProcessTargetNodeId(), task.getNodeId());
    }

    // T04 可在障碍节点或相邻节点启动，其他任务只能在目标节点启动。
    private Set<String> taskStartNodeIds(GameContext gameContext, String targetNodeId,
                                         LycheeRuleSet.TaskTemplateRule template) {
        Set<String> nodeIds = new HashSet<>();
        if (targetNodeId == null) {
            return nodeIds;
        }
        nodeIds.add(targetNodeId);
        if (template == null || !"CLEAR_OBSTACLE".equals(template.getProcessType())) {
            return nodeIds;
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        for (GameMapEdge edge : map.getEdges()) {
            if (Objects.equals(edge.getFromNode(), targetNodeId)) {
                nodeIds.add(edge.getToNode());
            }
            if (edge.isBidirectional() && Objects.equals(edge.getToNode(), targetNodeId)) {
                nodeIds.add(edge.getFromNode());
            }
        }
        return nodeIds;
    }

    // 任务刷新公平性使用队伍真实边上位置；继续向前或原路返回都要纳入最短估算。
    private int theoreticalArrivalRound(GameContext gameContext, LycheeTeamState state, Set<String> targetNodeIds) {
        if (state == null || targetNodeIds == null || targetNodeIds.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        if (state.getRouteEdgeId() == null || state.getCurrentNodeId() == null || state.getNextNodeId() == null) {
            return theoreticalArrivalRound(gameContext, state.getCurrentNodeId(), targetNodeIds);
        }
        int forward = safeAdd(remainingEdgeRound(state),
                theoreticalArrivalRound(gameContext, state.getNextNodeId(), targetNodeIds));
        int backward = safeAdd(completedEdgeRound(state),
                theoreticalArrivalRound(gameContext, state.getCurrentNodeId(), targetNodeIds));
        return Math.min(forward, backward);
    }

    private int theoreticalArrivalRound(GameContext gameContext, String fromNodeId, Set<String> targetNodeIds) {
        if (fromNodeId == null || targetNodeIds == null || targetNodeIds.isEmpty()) {
            return Integer.MAX_VALUE;
        }
        int best = Integer.MAX_VALUE;
        for (String targetNodeId : targetNodeIds) {
            best = Math.min(best, theoreticalArrivalRound(gameContext, fromNodeId, targetNodeId));
        }
        return best;
    }

    private int remainingEdgeRound(LycheeTeamState state) {
        int totalMs = Math.max(0, state.getEdgeTotalMs());
        int progressMs = Math.max(0, Math.min(totalMs, state.getEdgeProgressMs()));
        return (int) Math.ceil((totalMs - progressMs) / 1000.0D);
    }

    private int completedEdgeRound(LycheeTeamState state) {
        int totalMs = Math.max(0, state.getEdgeTotalMs());
        int progressMs = Math.max(0, Math.min(totalMs, state.getEdgeProgressMs()));
        return (int) Math.ceil(progressMs / 1000.0D);
    }

    private int safeAdd(int left, int right) {
        if (left == Integer.MAX_VALUE || right == Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        long sum = (long) left + right;
        return sum >= Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) sum;
    }

    // 统一任务过期事件，按原因区分自然过期、窗口平局过期和保护期中断。
    private void expireTask(LycheeTaskState task, int round, LycheeRoundEvents roundEvents,
                            String reason, boolean failed) {
        task.setActive(false);
        task.setFailed(failed);
        task.setFailureReason(reason);
        task.setProtectionPlayerId(0);
        addEvent(roundEvents, round, "TASK_EXPIRE")
                .put("taskId", task.getTaskId())
                .put("nodeId", task.getNodeId())
                .put("reason", reason);
    }

    // 通用任务完成流程：状态切换、任务积分上限、清理与事件记录。
    private void completeTask(GameContext gameContext, LycheeTeamState state, LycheeTaskState task, int round,
                              LycheeRoundEvents roundEvents) {
        task.setActive(false);
        task.setCompleted(true);
        task.setProtectionPlayerId(0);
        task.setOwnerPlayerId(state.getPlayerId());
        int before = state.getTaskScore();
        int cap = Math.max(0, LycheeGameRoleKeeper.ruleSet(gameContext).getScoring().getTaskScoreCap());
        state.setTaskScore(Math.min(cap, state.getTaskScore() + Math.max(0, task.getScore())));
        int scoreAdded = state.getTaskScore() - before;
        LycheeGameRoleKeeper.addCounter(state.getRouteTaskScore(),
                routeBucketForNode(gameContext, task.getRouteBucket(), task.getNodeId()), scoreAdded);
        state.setState("IDLE");
        addEvent(roundEvents, round, "TASK_COMPLETE")
                .put("playerId", state.getPlayerId())
                .put("taskId", task.getTaskId())
                .put("score", scoreAdded)
                .put("routeBucket", task.getRouteBucket())
                .put("taskScore", state.getTaskScore());
    }

    /** 添加事件。 */
    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.getEvents().add(event);
        return event;
    }
}
