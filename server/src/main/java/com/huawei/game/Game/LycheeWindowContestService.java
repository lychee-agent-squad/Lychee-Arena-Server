package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.model.GameActions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Collectors;

/**
 * 负责窗口争夺的创建、出牌、判胜和胜后结果分发。
 */
class LycheeWindowContestService {
    private static final int WINDOW_DRAW_REST_ROUND = 3;
    private static final String WINDOW_DRAW_RETRY_LIMIT = "WINDOW_DRAW_RETRY_LIMIT";

    private static final class ObstacleContestEntry {
        private final GameActions actions;
        private final String targetNodeId;
        private final String sourceActionType;
        private final String taskId;

        private ObstacleContestEntry(GameActions actions, String targetNodeId,
                                     String sourceActionType, String taskId) {
            this.actions = actions;
            this.targetNodeId = targetNodeId;
            this.sourceActionType = sourceActionType;
            this.taskId = taskId;
        }
    }

    /** 执行器。 */
    private final LycheeGameRoleKeeper keeper;
    /** 皇榜任务服务。 */
    private final LycheeTaskService taskService;
    /** 关隘设卡服务。 */
    private final LycheeGuardService guardService;
    /** 悬赏服务。 */
    private final LycheeBountyService bountyService;
    /** 天气与新鲜度服务。 */
    private final LycheeWeatherFreshnessService weatherFreshnessService;

    /** 创建对象实例。 */
    LycheeWindowContestService(LycheeGameRoleKeeper keeper,
                               LycheeTaskService taskService,
                               LycheeGuardService guardService,
                               LycheeBountyService bountyService,
                               LycheeWeatherFreshnessService weatherFreshnessService) {
        this.keeper = keeper;
        this.taskService = taskService;
        this.guardService = guardService;
        this.bountyService = bountyService;
        this.weatherFreshnessService = weatherFreshnessService;
    }

    // 创建资源争夺窗口：同资源同点且多人时进入争夺。
    Set<Integer> createResourceContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                        int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> claims = new LinkedHashMap<>();
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.RESOURCE_CONTEST, round)) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.CLAIM_RESOURCE) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(state)) {
                continue;
            }
            String targetNodeId = validResourceClaimTarget(gameContext, state, action);
            if (targetNodeId == null) {
                continue;
            }
            String key = targetNodeId + "#" + action.getResourceType();
            claims.computeIfAbsent(key, ignored -> new ArrayList<>()).add(actions);
        }
        Set<Integer> contestedPlayers = new HashSet<>();
        for (Map.Entry<String, List<GameActions>> entry : claims.entrySet()) {
            if (entry.getValue().size() < 2) {
                String[] keyParts = entry.getKey().split("#", 2);
                String targetNodeId = keyParts[0];
                String resourceType = keyParts.length > 1 ? keyParts[1] : "";
                createLateResourceContest(gameContext, entry.getValue().get(0), targetNodeId, resourceType,
                        contestedPlayers, round, roundEvents);
                continue;
            }
            String[] keyParts = entry.getKey().split("#", 2);
            String targetNodeId = keyParts[0];
            String resourceType = keyParts.length > 1 ? keyParts[1] : "";
            if (rejectIfDrawRepeatSuppressed(gameContext, "RESOURCE", targetNodeId, resourceType, null,
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            if (rejectIfDrawRetryLimitReached(gameContext, resourceObjectKey(targetNodeId, resourceType),
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "RESOURCE", targetNodeId, resourceType);
            for (GameActions actions : entry.getValue()) {
                contestedPlayers.add(actions.getPlayerId());
                addContestPlayer(gameContext, contest, actions.getPlayerId());
            }
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId())
                    .put("resourceType", contest.getResourceType());
        }
        return contestedPlayers;
    }

    private boolean createLateResourceContest(GameContext gameContext, GameActions actions, String targetNodeId,
                                              String resourceType, Set<Integer> contestedPlayers, int round,
                                              LycheeRoundEvents roundEvents) {
        LycheeTeamState claimant = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
        if (claimant == null || contestedPlayers.contains(claimant.getPlayerId())) {
            return false;
        }
        String objectKey = resourceObjectKey(targetNodeId, resourceType);
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        if (matchState.getLateResourceContestKeys().contains(objectKey)) {
            return false;
        }
        LycheeTeamState owner = LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .filter(state -> state.getPlayerId() != claimant.getPlayerId())
                .filter(state -> state.getProcessRemainingRound() > 0)
                .filter(state -> "CLAIM_RESOURCE".equals(state.getCurrentProcessType()))
                .filter(state -> Objects.equals(state.getProcessTargetNodeId(), targetNodeId))
                .filter(state -> Objects.equals(state.getProcessResourceType(), resourceType))
                .findFirst()
                .orElse(null);
        if (owner == null) {
            return false;
        }
        int redPlayerId = claimant.getCamp() == CampType.RED ? claimant.getPlayerId() : owner.getPlayerId();
        int bluePlayerId = claimant.getCamp() == CampType.BLUE ? claimant.getPlayerId() : owner.getPlayerId();
        if (rejectIfDrawRepeatSuppressed(gameContext, "RESOURCE", targetNodeId, resourceType, null,
                redPlayerId, bluePlayerId, Collections.singletonList(claimant.getPlayerId()),
                contestedPlayers, round, roundEvents)) {
            return true;
        }
        if (rejectIfDrawRetryLimitReached(gameContext, objectKey, Collections.singletonList(actions),
                contestedPlayers, round, roundEvents)) {
            return true;
        }
        LycheeContestState contest = createContest(gameContext, round, "RESOURCE", targetNodeId, resourceType);
        contest.setInitiatorPlayerId(claimant.getPlayerId());
        addContestPlayer(gameContext, contest, owner.getPlayerId());
        addContestPlayer(gameContext, contest, claimant.getPlayerId());
        matchState.getActiveContests().add(contest);
        matchState.getLateResourceContestKeys().add(objectKey);
        keeper.cancelProcessForWindow(owner);
        contestedPlayers.add(owner.getPlayerId());
        contestedPlayers.add(claimant.getPlayerId());
        addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                .put("contestId", contest.getContestId())
                .put("contestType", contest.getContestType())
                .put("targetNodeId", contest.getTargetNodeId())
                .put("resourceType", contest.getResourceType())
                .put("lateContest", true)
                .put("interruptedPlayerId", owner.getPlayerId())
                .put("initiatorPlayerId", claimant.getPlayerId());
        return true;
    }

    // 创建任务争夺窗口：任务有效且可窗口时才进入。
    Set<Integer> createTaskContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> taskClaims = new LinkedHashMap<>();
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.TASK_CONTEST, round)) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.CLAIM_TASK) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(state)) {
                continue;
            }
            LycheeTaskState task = taskService.validTaskClaimForContest(gameContext, state, action, round).orElse(null);
            if (task == null || !canWindowAt(gameContext, task.getNodeId())) {
                continue;
            }
            taskClaims.computeIfAbsent(task.getTaskId(), ignored -> new ArrayList<>()).add(actions);
        }
        Set<Integer> contestedPlayers = new HashSet<>();
        for (Map.Entry<String, List<GameActions>> entry : taskClaims.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            LycheeTaskState task = taskService.findTask(gameContext, entry.getKey()).orElse(null);
            if (task == null) {
                continue;
            }
            if (rejectIfDrawRepeatSuppressed(gameContext, "TASK", task.getNodeId(), null, task.getTaskId(),
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            if (rejectIfDrawRetryLimitReached(gameContext, taskObjectKey(task.getTaskId()),
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "TASK", task.getNodeId(), null);
            contest.setTaskId(task.getTaskId());
            for (GameActions actions : entry.getValue()) {
                addContestPlayer(gameContext, contest, actions.getPlayerId());
                contestedPlayers.add(actions.getPlayerId());
            }
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId())
                    .put("taskId", contest.getTaskId());
        }
        return contestedPlayers;
    }

    // 创建障碍争夺窗口：同一障碍点多人清障才开窗。
    Set<Integer> createObstacleContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                        int round, LycheeRoundEvents roundEvents) {
        Map<String, List<ObstacleContestEntry>> clears = new LinkedHashMap<>();
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.OBSTACLE_CONTEST, round)) {
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(state)) {
                continue;
            }
            ObstacleContestEntry contestEntry = obstacleContestEntry(gameContext, state, actions, round);
            if (contestEntry == null || !canWindowAt(gameContext, contestEntry.targetNodeId)) {
                continue;
            }
            clears.computeIfAbsent(contestEntry.targetNodeId, ignored -> new ArrayList<>()).add(contestEntry);
        }
        Set<Integer> contestedPlayers = new HashSet<>();
        for (Map.Entry<String, List<ObstacleContestEntry>> entry : clears.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            if (rejectIfDrawRepeatSuppressed(gameContext, "OBSTACLE", entry.getKey(), null, null,
                    actionsOf(entry.getValue()), contestedPlayers, round, roundEvents)) {
                continue;
            }
            if (rejectIfDrawRetryLimitReached(gameContext, nodeObjectKey("OBSTACLE", entry.getKey()),
                    actionsOf(entry.getValue()), contestedPlayers, round, roundEvents)) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "OBSTACLE", entry.getKey(), null);
            for (ObstacleContestEntry contestEntry : entry.getValue()) {
                GameActions actions = contestEntry.actions;
                addContestPlayer(gameContext, contest, actions.getPlayerId());
                contest.getSourceActionTypes().put(actions.getPlayerId(), contestEntry.sourceActionType);
                if (contestEntry.taskId != null) {
                    contest.getSourceTaskIds().put(actions.getPlayerId(), contestEntry.taskId);
                }
                contestedPlayers.add(actions.getPlayerId());
            }
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId());
        }
        return contestedPlayers;
    }

    // 创建验宫争夺窗口：未验宫队伍在宫门点重复行动会触发。
    Set<Integer> createGateContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> verifies = new LinkedHashMap<>();
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.GATE_CONTEST, round)) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.VERIFY_GATE) {
                continue;
            }
            if (!LycheeGameRoleKeeper.isRushPhase(gameContext, round)) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(state)) {
                continue;
            }
            String targetNodeId = gateTargetNodeId(gameContext, state, action);
            if (state == null || targetNodeId == null || state.isVerified() || !canWindowAt(gameContext, targetNodeId)) {
                continue;
            }
            verifies.computeIfAbsent(targetNodeId, ignored -> new ArrayList<>()).add(actions);
        }
        Set<Integer> contestedPlayers = new HashSet<>();
        for (Map.Entry<String, List<GameActions>> entry : verifies.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            if (rejectIfDrawRepeatSuppressed(gameContext, "GATE", entry.getKey(), null, null,
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            if (rejectIfDrawRetryLimitReached(gameContext, nodeObjectKey("GATE", entry.getKey()),
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "GATE", entry.getKey(), null);
            for (GameActions actions : entry.getValue()) {
                addContestPlayer(gameContext, contest, actions.getPlayerId());
                reserveBreakOrderForGateContest(gameContext, contest, actions, round, roundEvents);
                contestedPlayers.add(actions.getPlayerId());
            }
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId());
        }
        return contestedPlayers;
    }

    // 创建码头/处理站争夺窗口：处理动作在可争夺节点时才参与。
    Set<Integer> createDockContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> boards = new LinkedHashMap<>();
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.DOCK_CONTEST, round)) {
            RoleAction action = firstAction(actions);
            if (action == null || !isProcessAction(action.getAction())) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(state)) {
                continue;
            }
            String targetNodeId = processTargetNodeId(gameContext, state, action);
            LycheeNodeState nodeState = targetNodeId == null ? null : LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
            if (state == null || targetNodeId == null || nodeState == null || !canWindowAt(gameContext, targetNodeId)) {
                continue;
            }
            if (!isDockWindowProcessType(gameContext, nodeState.getProcessType())) {
                continue;
            }
            boards.computeIfAbsent(targetNodeId, ignored -> new ArrayList<>()).add(actions);
        }
        Set<Integer> contestedPlayers = new HashSet<>();
        for (Map.Entry<String, List<GameActions>> entry : boards.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            if (rejectIfDrawRepeatSuppressed(gameContext, "DOCK", entry.getKey(), null, null,
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            if (rejectIfDrawRetryLimitReached(gameContext, nodeObjectKey("DOCK", entry.getKey()),
                    entry.getValue(), contestedPlayers, round, roundEvents)) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "DOCK", entry.getKey(), null);
            for (GameActions actions : entry.getValue()) {
                addContestPlayer(gameContext, contest, actions.getPlayerId());
                contestedPlayers.add(actions.getPlayerId());
            }
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId());
        }
        return contestedPlayers;
    }

    // 创建强行通过窗口：只有被敌军据点封锁、且不重复冲突者可进入。
    Set<Integer> createPassContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Set<Integer> contestedPlayers = new HashSet<>();
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.PASS_CONTEST, round)) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.FORCED_PASS) {
                continue;
            }
            LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(attacker)) {
                continue;
            }
            String targetNodeId = action.getTargetNodeId();
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
            if (attacker == null || targetNodeId == null || !guardService.isBlockedByEnemyGuard(attacker, nodeState, roundEvents)
                    || !canReachNodeTarget(gameContext, attacker, targetNodeId)
                    || guardService.isForcedPassRepeat(attacker, targetNodeId) || !canWindowAt(gameContext, targetNodeId)) {
                continue;
            }
            LycheeTeamState defender = findTeamByCamp(gameContext, nodeState.getGuard().getOwnerTeamId()).orElse(null);
            if (defender == null) {
                continue;
            }
            int redPlayerId = attacker.getCamp() == CampType.RED ? attacker.getPlayerId() : defender.getPlayerId();
            int bluePlayerId = attacker.getCamp() == CampType.BLUE ? attacker.getPlayerId() : defender.getPlayerId();
            if (rejectIfDrawRepeatSuppressed(gameContext, "PASS", targetNodeId, null, null,
                    redPlayerId, bluePlayerId, Collections.singletonList(attacker.getPlayerId()),
                    contestedPlayers, round, roundEvents)) {
                continue;
            }
            if (rejectIfDrawRetryLimitReached(gameContext, nodeObjectKey("PASS", targetNodeId),
                    Collections.singletonList(actions), contestedPlayers, round, roundEvents)) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "PASS", targetNodeId, null);
            contest.setInitiatorPlayerId(attacker.getPlayerId());
            contest.setInitialTimeTaxRound(guardService.activeForcedPassTax(gameContext, attacker, nodeState));
            contest.setInitialBlockType(guardService.activeForcedPassBlockType(gameContext, attacker, nodeState));
            lockInitialPassBlockers(gameContext, contest, attacker, nodeState);
            addContestPlayer(gameContext, contest, attacker.getPlayerId());
            addContestPlayer(gameContext, contest, defender.getPlayerId());
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            bountyService.recordKeyPassWindowStart(gameContext, nodeState, round, roundEvents);
            contestedPlayers.add(attacker.getPlayerId());
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId())
                    .put("initiatorPlayerId", contest.getInitiatorPlayerId());
        }
        return contestedPlayers;
    }

    // 逐轮结算窗口卡：到截止回合公开出牌/放弃，累计分数与加成。
    Set<Integer> resolveWindowCards(GameContext gameContext, Map<Integer, GameActions> actionMap, int round,
                                     LycheeRoundEvents roundEvents) {
        Set<Integer> resolvedPlayers = new HashSet<>();
        Set<Integer> conflictPlayers = windowCardConflictPlayers(gameContext, actionMap, round);
        Set<Integer> reportedConflictPlayers = new HashSet<>();
        // 严格三拍窗口：到 deadline 才揭示本拍，未出牌或成本不足都按 ABSTAIN。
        for (LycheeContestState contest : LycheeGameRoleKeeper.matchState(gameContext).getActiveContests()) {
            if (contest.isResolved() || round < contest.getDeadlineRound()) {
                continue;
            }
            LycheeTeamState red = gameContext.getBean(LycheeTeamState.class, contest.getRedPlayerId()).orElse(null);
            LycheeTeamState blue = gameContext.getBean(LycheeTeamState.class, contest.getBluePlayerId()).orElse(null);
            String redCard = consumeWindowCard(gameContext, red, actionMap.get(contest.getRedPlayerId()), contest,
                    roundEvents, round, conflictPlayers, reportedConflictPlayers);
            String blueCard = consumeWindowCard(gameContext, blue, actionMap.get(contest.getBluePlayerId()), contest,
                    roundEvents, round, conflictPlayers, reportedConflictPlayers);
            String winner = cardWinner(gameContext, redCard, blueCard);
            rejectBreakOrderWindowBinding(gameContext, red, actionMap.get(contest.getRedPlayerId()), contest, roundEvents, round);
            rejectBreakOrderWindowBinding(gameContext, blue, actionMap.get(contest.getBluePlayerId()), contest, roundEvents, round);
            if ("RED".equals(winner)) {
                contest.setRedPoint(contest.getRedPoint() + 1);
            } else if ("BLUE".equals(winner)) {
                contest.setBluePoint(contest.getBluePoint() + 1);
            }
            addEvent(roundEvents, round, "WINDOW_CARD_REVEAL")
                    .put("contestId", contest.getContestId())
                    .put("roundIndex", contest.getRoundIndex())
                    .put("redCard", redCard)
                    .put("blueCard", blueCard)
                    .put("winner", winner)
                    .put("redPoint", contest.getRedPoint())
                    .put("bluePoint", contest.getBluePoint());
            if (contest.getRoundIndex() >= contest.getTotalRounds()) {
                finishContest(gameContext, contest, red, blue, round, roundEvents);
                addResolvedContestPlayers(contest, resolvedPlayers);
            } else {
                contest.setRoundIndex(contest.getRoundIndex() + 1);
                contest.setDeadlineRound(round + 1);
            }
        }
        return resolvedPlayers;
    }

    private Set<Integer> windowCardConflictPlayers(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                                   int round) {
        Set<Integer> conflictPlayers = new HashSet<>();
        if (actionMap == null || actionMap.isEmpty()) {
            return conflictPlayers;
        }
        for (GameActions actions : actionsInResolveOrder(gameContext, actionMap, ResolvePhase.WINDOW_CARD, round)) {
            if (actions == null || actions.getActions() == null) {
                continue;
            }
            long cardCount = actions.getActions()
                    .stream()
                    .filter(action -> action.getAction() == ActionType.WINDOW_CARD)
                    .count();
            if (cardCount > 1) {
                conflictPlayers.add(actions.getPlayerId());
            }
        }
        return conflictPlayers;
    }

    // 窗口争夺收尾：先判胜/平，再按类型分发胜负后果与事件。
    void finishContest(GameContext gameContext, LycheeContestState contest, LycheeTeamState red,
                       LycheeTeamState blue, int round, LycheeRoundEvents roundEvents) {
        finishContest(gameContext, contest, red, blue, round, roundEvents, null);
    }

    // 带指定胜者的窗口收尾分支，兼容退役中止时直接覆写赢家。
    void finishContest(GameContext gameContext, LycheeContestState contest, LycheeTeamState red,
                       LycheeTeamState blue, int round, LycheeRoundEvents roundEvents,
                       String forcedWinnerTeamId) {
        // 窗口只决定胜负；DRAW 不触发资源销毁、休整、通行权等旧版极端平局副作用。
        contest.setResolved(true);
        if (forcedWinnerTeamId != null) {
            contest.setWinnerTeamId(forcedWinnerTeamId);
        } else {
            if (contest.getRedPoint() > contest.getBluePoint()) {
                contest.setWinnerTeamId("RED");
            } else if (contest.getBluePoint() > contest.getRedPoint()) {
                contest.setWinnerTeamId("BLUE");
            } else {
                contest.setWinnerTeamId("DRAW");
            }
            recordEffectiveWindowSignals(gameContext, contest, round, roundEvents);
        }
        recordPassWindowResultSignals(gameContext, contest, round, roundEvents);
        if ("DRAW".equals(contest.getWinnerTeamId())) {
            releaseBreakOrderReservations(gameContext, contest, null);
            boolean drawSuppressed = registerDrawRepeatSuppression(gameContext, contest, round);
            applyWindowDrawRest(contest, red, blue, round, roundEvents);
            if ("TASK".equals(contest.getContestType()) && !drawSuppressed) {
                LycheeTaskState task = taskService.findTask(gameContext, contest.getTaskId()).orElse(null);
                taskService.freezeTaskExpiryAfterWindowDraw(task, WINDOW_DRAW_REST_ROUND);
            }
        }
        if (!"DRAW".equals(contest.getWinnerTeamId()) && "RESOURCE".equals(contest.getContestType())) {
            releaseBreakOrderReservations(gameContext, contest, null);
            LycheeTeamState winner = "RED".equals(contest.getWinnerTeamId()) ? red : blue;
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null
                    && nodeState.getResourceStock().getOrDefault(contest.getResourceType(), 0) > 0) {
                keeper.queueResourceClaimAfterWindow(gameContext, winner, contest.getTargetNodeId(),
                        contest.getResourceType(), round, roundEvents);
                addEvent(roundEvents, round, "RESOURCE_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId())
                        .put("resourceType", contest.getResourceType());
            }
        } else if ("GATE".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            releaseBreakOrderReservations(gameContext, contest, winner);
            if (winner != null && !winner.isVerified()) {
                String reservedBreakOrderCostType = contest.getBreakOrderCostTypes().get(winner.getPlayerId());
                LycheeRuleSet.RushTacticRule breakOrder = keeper.consumeReservedBreakOrder(gameContext, winner,
                        ActionType.VERIFY_GATE, reservedBreakOrderCostType, round, roundEvents);
                if (reservedBreakOrderCostType != null && breakOrder == null) {
                    return;
                }
                int verifyRound = guardService.verifyGateRound(gameContext, winner, contest.getTargetNodeId(),
                        breakOrder, round, roundEvents);
                keeper.queueProcess(winner, "VERIFY_GATE", contest.getTargetNodeId(), verifyRound, round);
                addEvent(roundEvents, round, "GATE_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId());
            }
        } else if ("TASK".equals(contest.getContestType())) {
            releaseBreakOrderReservations(gameContext, contest, null);
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeTaskState task = taskService.findTask(gameContext, contest.getTaskId()).orElse(null);
            if (winner != null && task != null && task.isActive() && !task.isCompleted()) {
                LycheeRuleSet.TaskTemplateRule template = taskService.taskTemplateRule(gameContext, task).orElse(null);
                if (taskService.canStartTask(gameContext, winner, task, template) && taskService.consumeTaskStartCost(winner, template)) {
                    taskService.protectExpiredTaskForWinner(task, winner, round, roundEvents);
                    winner.setProcessTaskId(task.getTaskId());
                    int processTotalRound = keeper.processRound(gameContext, winner, task.getNodeId(), "CLAIM_TASK",
                            task.getProcessRound(), round, roundEvents);
                    keeper.queueProcess(winner, "CLAIM_TASK", task.getNodeId(), processTotalRound, round);
                    addEvent(roundEvents, round, "TASK_CONTEST_WIN")
                            .put("contestId", contest.getContestId())
                            .put("playerId", winner.getPlayerId())
                            .put("taskId", task.getTaskId())
                            .put("targetNodeId", task.getNodeId());
                } else {
                    taskService.expireTaskAfterProtectionInterrupt(gameContext, task, round, roundEvents);
                }
            }
        } else if ("OBSTACLE".equals(contest.getContestType())) {
            releaseBreakOrderReservations(gameContext, contest, null);
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null && nodeState.isHasObstacle()) {
                boolean queued = startObstacleWinnerProcess(gameContext, contest, winner, round, roundEvents);
                if (queued) {
                    addEvent(roundEvents, round, "OBSTACLE_CONTEST_WIN")
                            .put("contestId", contest.getContestId())
                            .put("playerId", winner.getPlayerId())
                            .put("targetNodeId", contest.getTargetNodeId())
                            .put("sourceAction", contest.getSourceActionTypes().get(winner.getPlayerId()));
                }
            }
        } else if ("DOCK".equals(contest.getContestType())) {
            releaseBreakOrderReservations(gameContext, contest, null);
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null && nodeState.getProcessType() != null) {
                String processType = nodeState.getProcessType();
                int processTotalRound = keeper.processRound(gameContext, winner, contest.getTargetNodeId(), processType,
                        nodeState.getProcessRound(), round, roundEvents);
                keeper.queueProcess(winner, processType, contest.getTargetNodeId(), processTotalRound, round);
                addEvent(roundEvents, round, "DOCK_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId())
                        .put("processType", processType);
            }
        } else if (!"DRAW".equals(contest.getWinnerTeamId()) && "PASS".equals(contest.getContestType())) {
            releaseBreakOrderReservations(gameContext, contest, null);
            LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, contest.getInitiatorPlayerId()).orElse(null);
            if (attacker != null && Objects.equals(attacker.getCamp().name(), contest.getWinnerTeamId())) {
                LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
                if (nodeState != null) {
                    int tax = contest.getInitialTimeTaxRound() > 0
                            ? contest.getInitialTimeTaxRound()
                            : guardService.activeForcedPassTax(gameContext, attacker, nodeState);
                    String blockType = contest.getInitialBlockType() == null
                            ? guardService.activeForcedPassBlockType(gameContext, attacker, nodeState)
                            : contest.getInitialBlockType();
                    int totalRound = keeper.forcedPassTotalRound(gameContext, attacker, contest.getTargetNodeId(), tax, round);
                    keeper.queueForcedPassProcess(attacker, contest.getTargetNodeId(), tax, totalRound, round, contest);
                    addEvent(roundEvents, round, "PASS_CONTEST_WIN")
                            .put("contestId", contest.getContestId())
                            .put("playerId", attacker.getPlayerId())
                            .put("targetNodeId", contest.getTargetNodeId())
                            .put("timeTax", tax)
                            .put("blockType", blockType)
                            .put("totalRound", totalRound);
                }
            } else if (attacker != null) {
                int tax = contest.getInitialTimeTaxRound() > 0 ? contest.getInitialTimeTaxRound() : 0;
                int restRound = passDefendedRestRound(tax);
                keeper.queueProcess(attacker, "RESTING", attacker.getCurrentNodeId(), restRound, round);
                addEvent(roundEvents, round, "PASS_CONTEST_DEFENDED")
                        .put("contestId", contest.getContestId())
                        .put("playerId", attacker.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId())
                        .put("timeTax", tax)
                        .put("restRound", restRound);
            }
        }
        addEvent(roundEvents, round, "WINDOW_CONTEST_END")
                .put("contestId", contest.getContestId())
                .put("winnerTeamId", contest.getWinnerTeamId())
                .put("redPoint", contest.getRedPoint())
                .put("bluePoint", contest.getBluePoint())
                .put("redCostCount", contest.getRedCostCount())
                .put("blueCostCount", contest.getBlueCostCount());
    }

    private boolean startObstacleWinnerProcess(GameContext gameContext, LycheeContestState contest,
                                               LycheeTeamState winner, int round,
                                               LycheeRoundEvents roundEvents) {
        String sourceAction = contest.getSourceActionTypes().get(winner.getPlayerId());
        if (ActionType.CLAIM_TASK.name().equals(sourceAction)) {
            String taskId = contest.getSourceTaskIds().get(winner.getPlayerId());
            LycheeTaskState task = taskService.findTask(gameContext, taskId).orElse(null);
            LycheeRuleSet.TaskTemplateRule template = taskService.taskTemplateRule(gameContext, task).orElse(null);
            if (task == null || template == null || !task.isActive() || task.isCompleted()) {
                return false;
            }
            if (!taskService.canStartTask(gameContext, winner, task, template)
                    || !taskService.consumeTaskStartCost(winner, template)) {
                return false;
            }
            taskService.protectExpiredTaskForWinner(task, winner, round, roundEvents);
            winner.setProcessTaskId(task.getTaskId());
            int processTotalRound = keeper.processRound(gameContext, winner, task.getNodeId(), "CLAIM_TASK",
                    task.getProcessRound(), round, roundEvents);
            keeper.queueProcess(winner, "CLAIM_TASK", task.getNodeId(), processTotalRound, round);
            return true;
        }
        return keeper.queueClearObstacleAfterWindow(gameContext, winner, contest.getTargetNodeId(), round, roundEvents);
    }

    private int passDefendedRestRound(int timeTaxRound) {
        return Math.min(8, Math.max(3, (int) Math.ceil(Math.max(0, timeTaxRound) * 0.25D)));
    }

    private void lockInitialPassBlockers(GameContext gameContext, LycheeContestState contest,
                                         LycheeTeamState attacker, LycheeNodeState nodeState) {
        if (contest == null || attacker == null || nodeState == null) {
            return;
        }
        LycheeGuardState guard = nodeState.getGuard();
        String teamId = attacker.getCamp() == null ? null : attacker.getCamp().name();
        if (guard != null && guard.isActive() && !Objects.equals(guard.getOwnerTeamId(), teamId)) {
            contest.setInitialGuardOwnerTeamId(guard.getOwnerTeamId());
            contest.setInitialGuardCompleteRound(guard.getCompleteRound());
            contest.setInitialGuardTaxRound(guardService.activeForcedPassGuardTax(gameContext, attacker, nodeState));
        }
        if (nodeState.isHasObstacle()) {
            contest.setInitialObstacle(true);
            contest.setInitialObstacleType(nodeState.getObstacleType());
            contest.setInitialObstacleTaxRound(guardService.forcedPassObstacleTax(gameContext, nodeState));
        }
    }

    private boolean canReachNodeTarget(GameContext gameContext, LycheeTeamState state, String targetNodeId) {
        if (state == null || targetNodeId == null || Objects.equals(state.getCurrentNodeId(), targetNodeId)) {
            return false;
        }
        return LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), targetNodeId).isPresent();
    }

    private void applyWindowDrawRest(LycheeContestState contest, LycheeTeamState red, LycheeTeamState blue,
                                     int round, LycheeRoundEvents roundEvents) {
        if ("PASS".equals(contest.getContestType())) {
            restAfterWindowDraw(contest.getInitiatorPlayerId() == contest.getRedPlayerId() ? red : blue, round);
        } else {
            restAfterWindowDraw(red, round);
            restAfterWindowDraw(blue, round);
        }
        addEvent(roundEvents, round, "WINDOW_CONTEST_DRAW")
                .put("contestId", contest.getContestId())
                .put("contestType", contest.getContestType())
                .put("targetNodeId", contest.getTargetNodeId())
                .put("resourceType", contest.getResourceType())
                .put("taskId", contest.getTaskId())
                .put("redPlayerId", contest.getRedPlayerId())
                .put("bluePlayerId", contest.getBluePlayerId())
                .put("restRound", WINDOW_DRAW_REST_ROUND);
    }

    private void restAfterWindowDraw(LycheeTeamState state, int round) {
        if (state == null || state.isDelivered() || state.isRetired()) {
            return;
        }
        // 平局后注销本次窗口动作，休整结束后客户端必须重新提交动作。
        keeper.queueProcess(state, "RESTING", state.getCurrentNodeId(), WINDOW_DRAW_REST_ROUND, round);
    }

    // 刚结算完窗口的双方本 Tick 不再推进读条，保护机会与休整从下一 Tick 开始。
    private void addResolvedContestPlayers(LycheeContestState contest, Set<Integer> resolvedPlayers) {
        if ("PASS".equals(contest.getContestType())) {
            if (contest.getInitiatorPlayerId() > 0) {
                resolvedPlayers.add(contest.getInitiatorPlayerId());
            }
            return;
        }
        if (contest.getRedPlayerId() > 0) {
            resolvedPlayers.add(contest.getRedPlayerId());
        }
        if (contest.getBluePlayerId() > 0) {
            resolvedPlayers.add(contest.getBluePlayerId());
        }
    }

    // 校验资源争夺目标：必须在当前点、可窗口且有对应库存。
    private String validResourceClaimTarget(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        if (state == null || action == null || action.getResourceType() == null) {
            return null;
        }
        String targetNodeId = action.getTargetNodeId();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId()) || !canWindowAt(gameContext, targetNodeId)) {
            return null;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || nodeState.getResourceStock().getOrDefault(action.getResourceType(), 0) <= 0) {
            return null;
        }
        return targetNodeId;
    }

    // 校验障碍争夺目标：支持当前点或单跳相邻点并确保节点仍有障碍。
    private String validObstacleClearTarget(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        if (state == null || action == null) {
            return null;
        }
        String targetNodeId = action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        LycheeNodeState target = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (target == null || !target.isHasObstacle()) {
            return null;
        }
        if (!Objects.equals(state.getCurrentNodeId(), targetNodeId)
                && !LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), targetNodeId).isPresent()) {
            return null;
        }
        return targetNodeId;
    }

    // 只把 PROCESS 与 dock 视为处理类动作参与窗口。
    private ObstacleContestEntry obstacleContestEntry(GameContext gameContext, LycheeTeamState state,
                                                      GameActions actions, int round) {
        RoleAction action = firstAction(actions);
        if (action == null) {
            return null;
        }
        if (action.getAction() == ActionType.CLEAR) {
            String targetNodeId = validObstacleClearTarget(gameContext, state, action);
            return targetNodeId == null ? null
                    : new ObstacleContestEntry(actions, targetNodeId, ActionType.CLEAR.name(), null);
        }
        if (action.getAction() != ActionType.CLAIM_TASK) {
            return null;
        }
        LycheeTaskState task = taskService.validTaskClaimForContest(gameContext, state, action, round).orElse(null);
        LycheeRuleSet.TaskTemplateRule template = taskService.taskTemplateRule(gameContext, task).orElse(null);
        if (task == null || template == null || !"CLEAR_OBSTACLE".equals(template.getProcessType())) {
            return null;
        }
        LycheeNodeState target = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(task.getNodeId());
        if (target == null || !target.isHasObstacle()) {
            return null;
        }
        return new ObstacleContestEntry(actions, task.getNodeId(), ActionType.CLAIM_TASK.name(), task.getTaskId());
    }

    private List<GameActions> actionsOf(List<ObstacleContestEntry> entries) {
        return entries.stream().map(entry -> entry.actions).collect(Collectors.toList());
    }

    private boolean isProcessAction(ActionType actionType) {
        return actionType == ActionType.PROCESS || actionType == ActionType.dock;
    }

    // 处理动作的争夺目标标准化：默认当前点，且不允许偏移。
    private String processTargetNodeId(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        if (state == null) {
            return null;
        }
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            return null;
        }
        return targetNodeId;
    }

    // 判断处理点是否允许进入码头窗口，支持全局默认BOARD兜底。
    private boolean isDockWindowProcessType(GameContext gameContext, String processType) {
        List<String> configuredTypes = LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getDockProcessTypes();
        if (configuredTypes.isEmpty()) {
            return "BOARD".equals(processType);
        }
        return configuredTypes.contains(processType);
    }

    // 验宫窗口目标规范化：默认当前点且必须为宫门类型。
    private String gateTargetNodeId(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        if (state == null) {
            return null;
        }
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            return null;
        }
        return LycheeGameRoleKeeper.findNode(LycheeGameRoleKeeper.getStartMap(gameContext), targetNodeId)
                .filter(guardService::isGateNode)
                .map(GameMapNode::getNodeId)
                .orElse(null);
    }

    // 统一构造窗口争夺实体，初始化轮次和截止回合。
    private LycheeContestState createContest(GameContext gameContext, int round, String contestType,
                                             String targetNodeId, String resourceType) {
        LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
        int sequence = matchState.getContestSequence() + 1;
        matchState.setContestSequence(sequence);
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId(String.format("C_%03d_%03d", round, sequence));
        contest.setContestType(contestType);
        contest.setTargetNodeId(targetNodeId);
        contest.setResourceType(resourceType);
        contest.setTotalRounds(LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getTotalRounds());
        contest.setDeadlineRound(round + 1);
        return contest;
    }

    private boolean rejectIfDrawRepeatSuppressed(GameContext gameContext, String contestType, String targetNodeId,
                                                 String resourceType, String taskId,
                                                 List<GameActions> actionsList, Set<Integer> handledPlayers,
                                                 int round, LycheeRoundEvents roundEvents) {
        String suppressKey = drawRepeatSuppressKey(gameContext, contestType, targetNodeId, resourceType, taskId,
                actionsList);
        if (suppressKey == null || !isDrawRepeatSuppressed(gameContext, suppressKey, round)) {
            return false;
        }
        Set<Integer> rejectedPlayers = new HashSet<>();
        for (GameActions actions : actionsList) {
            if (actions == null || !rejectedPlayers.add(actions.getPlayerId())) {
                continue;
            }
            handledPlayers.add(actions.getPlayerId());
            gameContext.getBean(LycheeTeamState.class, actions.getPlayerId())
                    .ifPresent(state -> keeper.addActionRejectedEvent(roundEvents, round,
                            state, WINDOW_DRAW_RETRY_LIMIT));
        }
        addEvent(roundEvents, round, "WINDOW_CONTEST_REPEAT_SUPPRESSED")
                .put("contestType", contestType)
                .put("targetNodeId", targetNodeId)
                .put("resourceType", resourceType)
                .put("taskId", taskId)
                .put("suppressUntilRound", LycheeGameRoleKeeper.matchState(gameContext)
                        .getWindowDrawSuppressUntilRound().get(suppressKey));
        return true;
    }

    private boolean rejectIfDrawRepeatSuppressed(GameContext gameContext, String contestType, String targetNodeId,
                                                 String resourceType, String taskId,
                                                 int redPlayerId, int bluePlayerId, List<Integer> rejectedPlayerIds,
                                                 Set<Integer> handledPlayers, int round,
                                                 LycheeRoundEvents roundEvents) {
        String suppressKey = drawRepeatSuppressKey(contestType, targetNodeId, resourceType, taskId,
                redPlayerId, bluePlayerId);
        if (suppressKey == null || !isDrawRepeatSuppressed(gameContext, suppressKey, round)) {
            return false;
        }
        for (Integer playerId : rejectedPlayerIds) {
            if (playerId == null || playerId <= 0) {
                continue;
            }
            handledPlayers.add(playerId);
            gameContext.getBean(LycheeTeamState.class, playerId)
                    .ifPresent(state -> keeper.addActionRejectedEvent(roundEvents, round,
                            state, WINDOW_DRAW_RETRY_LIMIT));
        }
        addEvent(roundEvents, round, "WINDOW_CONTEST_REPEAT_SUPPRESSED")
                .put("contestType", contestType)
                .put("targetNodeId", targetNodeId)
                .put("resourceType", resourceType)
                .put("taskId", taskId)
                .put("suppressUntilRound", LycheeGameRoleKeeper.matchState(gameContext)
                        .getWindowDrawSuppressUntilRound().get(suppressKey));
        return true;
    }

    private boolean isDrawRepeatSuppressed(GameContext gameContext, String suppressKey, int round) {
        Map<String, Integer> suppressions = LycheeGameRoleKeeper.matchState(gameContext)
                .getWindowDrawSuppressUntilRound();
        Integer suppressUntilRound = suppressions.get(suppressKey);
        if (suppressUntilRound == null) {
            return false;
        }
        if (round > suppressUntilRound) {
            suppressions.remove(suppressKey);
            LycheeGameRoleKeeper.matchState(gameContext).getWindowDrawCycleResetRound()
                    .put(suppressKey, suppressUntilRound);
            String objectKey = objectKeyFromDrawSuppressKey(suppressKey);
            if (objectKey != null) {
                LycheeGameRoleKeeper.matchState(gameContext).getWindowDrawCycleResetRound()
                        .put(objectKey, suppressUntilRound);
            }
            return false;
        }
        return true;
    }

    private boolean registerDrawRepeatSuppression(GameContext gameContext, LycheeContestState contest, int round) {
        if (!isDrawRetryLimitReached(gameContext, contestObjectKey(contest))) {
            return false;
        }
        int suppressRound = drawRepeatSuppressRound(gameContext, contest);
        if (suppressRound <= 0) {
            return false;
        }
        String suppressKey = drawRepeatSuppressKey(contest);
        if (suppressKey == null) {
            return false;
        }
        LycheeGameRoleKeeper.matchState(gameContext).getWindowDrawSuppressUntilRound()
                .put(suppressKey, round + suppressRound);
        if ("TASK".equals(contest.getContestType())) {
            LycheeTaskState task = taskService.findTask(gameContext, contest.getTaskId()).orElse(null);
            taskService.pauseTaskExpiryForDrawCooldown(task, round, suppressRound);
        }
        return true;
    }

    private int drawRepeatSuppressRound(GameContext gameContext, LycheeContestState contest) {
        LycheeRuleSet.WindowRules windowRules = LycheeGameRoleKeeper.ruleSet(gameContext).getWindow();
        if (contest != null && "GATE".equals(contest.getContestType())) {
            return Math.max(0, windowRules.getGateDrawRepeatSuppressRound());
        }
        return Math.max(0, windowRules.getDrawRepeatSuppressRound());
    }

    private String drawRepeatSuppressKey(GameContext gameContext, String contestType, String targetNodeId,
                                         String resourceType, String taskId, List<GameActions> actionsList) {
        int redPlayerId = 0;
        int bluePlayerId = 0;
        for (GameActions actions : actionsList) {
            if (actions == null) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (state == null) {
                continue;
            }
            if (state.getCamp() == CampType.RED) {
                redPlayerId = state.getPlayerId();
            } else if (state.getCamp() == CampType.BLUE) {
                bluePlayerId = state.getPlayerId();
            }
        }
        return drawRepeatSuppressKey(contestType, targetNodeId, resourceType, taskId, redPlayerId, bluePlayerId);
    }

    private String drawRepeatSuppressKey(LycheeContestState contest) {
        return drawRepeatSuppressKey(contest.getContestType(), contest.getTargetNodeId(), contest.getResourceType(),
                contest.getTaskId(), contest.getRedPlayerId(), contest.getBluePlayerId());
    }

    private String drawRepeatSuppressKey(String contestType, String targetNodeId, String resourceType, String taskId,
                                         int redPlayerId, int bluePlayerId) {
        if (redPlayerId <= 0 || bluePlayerId <= 0) {
            return null;
        }
        return String.valueOf(contestType) + ":" + String.valueOf(targetNodeId)
                + ":" + String.valueOf(resourceType) + ":" + String.valueOf(taskId)
                + ":RED=" + redPlayerId + ":BLUE=" + bluePlayerId;
    }

    // 同一对象多次平局后不再创建新窗口，避免双方策略相同时反复进入三拍循环。
    private boolean rejectIfDrawRetryLimitReached(GameContext gameContext, String objectKey,
                                                  List<GameActions> actionsList, Set<Integer> handledPlayers,
                                                  int round, LycheeRoundEvents roundEvents) {
        if (!isDrawRetryLimitReached(gameContext, objectKey)) {
            return false;
        }
        Set<Integer> rejectedPlayers = new HashSet<>();
        for (GameActions actions : actionsList) {
            if (actions == null || !rejectedPlayers.add(actions.getPlayerId())) {
                continue;
            }
            handledPlayers.add(actions.getPlayerId());
            gameContext.getBean(LycheeTeamState.class, actions.getPlayerId())
                    .ifPresent(state -> keeper.addActionRejectedEvent(roundEvents, round,
                            state, WINDOW_DRAW_RETRY_LIMIT));
        }
        return true;
    }

    // 按设计配置读取对象级平局上限，0 表示完全关闭该兜底。
    private boolean isDrawRetryLimitReached(GameContext gameContext, String objectKey) {
        int maxDrawRepeats = Math.max(0,
                LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getMaxDrawRepeatsPerObject());
        if (maxDrawRepeats <= 0) {
            return false;
        }
        long drawCount = LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().stream()
                .filter(LycheeContestState::isResolved)
                .filter(contest -> "DRAW".equals(contest.getWinnerTeamId()))
                .filter(contest -> Objects.equals(objectKey, contestObjectKey(contest)))
                .filter(contest -> contest.getDeadlineRound() > drawCycleResetRound(gameContext, objectKey))
                .count();
        return drawCount >= maxDrawRepeats;
    }

    private int drawCycleResetRound(GameContext gameContext, String objectKey) {
        return LycheeGameRoleKeeper.matchState(gameContext).getWindowDrawCycleResetRound()
                .getOrDefault(objectKey, 0);
    }

    private String objectKeyFromDrawSuppressKey(String suppressKey) {
        if (suppressKey == null) {
            return null;
        }
        String[] parts = suppressKey.split(":", -1);
        if (parts.length < 4) {
            return null;
        }
        if ("TASK".equals(parts[0])) {
            return taskObjectKey(parts[3]);
        }
        if ("RESOURCE".equals(parts[0])) {
            return resourceObjectKey(parts[1], parts[2]);
        }
        return nodeObjectKey(parts[0], parts[1]);
    }

    private String contestObjectKey(LycheeContestState contest) {
        if ("TASK".equals(contest.getContestType())) {
            return taskObjectKey(contest.getTaskId());
        }
        if ("RESOURCE".equals(contest.getContestType())) {
            return resourceObjectKey(contest.getTargetNodeId(), contest.getResourceType());
        }
        return nodeObjectKey(contest.getContestType(), contest.getTargetNodeId());
    }

    private String taskObjectKey(String taskId) {
        return "TASK:" + String.valueOf(taskId);
    }

    private String resourceObjectKey(String targetNodeId, String resourceType) {
        return "RESOURCE:" + String.valueOf(targetNodeId) + ":" + String.valueOf(resourceType);
    }

    private String nodeObjectKey(String contestType, String targetNodeId) {
        return String.valueOf(contestType) + ":" + String.valueOf(targetNodeId);
    }

    // 节点是否可争夺：默认开启，规则可配置禁用。
    private boolean canWindowAt(GameContext gameContext, String nodeId) {
        return Optional.ofNullable(LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(nodeId))
                .map(LycheeNodeState::isCanWindow)
                .orElse(true);
    }

    // 将玩家按阵营挂入红蓝槽位。
    private boolean canStartWindowAction(LycheeTeamState state) {
        return state != null
                && !state.isDelivered()
                && !state.isRetired()
                && (state.getRouteEdgeId() == null || state.getRouteEdgeId().trim().isEmpty())
                && state.getProcessRemainingRound() <= 0
                && state.getCurrentProcessType() == null;
    }

    private void addContestPlayer(GameContext gameContext, LycheeContestState contest, int playerId) {
        LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, playerId).orElse(null);
        if (state == null) {
            return;
        }
        if (state.getCamp() == CampType.RED) {
            contest.setRedPlayerId(playerId);
        } else if (state.getCamp() == CampType.BLUE) {
            contest.setBluePlayerId(playerId);
        }
    }

    // 按阵营查队伍，供PASS争夺推断对手。
    private Optional<LycheeTeamState> findTeamByCamp(GameContext gameContext, String teamId) {
        return LycheeGameRoleKeeper.getTeamStates(gameContext).stream()
                .filter(state -> Objects.equals(state.getCamp().name(), teamId))
                .findFirst();
    }

    // 窗口牌不允许绑定破关令；出牌仍正常结算，但急策绑定记为非法。
    private void rejectBreakOrderWindowBinding(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                               LycheeContestState contest, LycheeRoundEvents roundEvents, int round) {
        if (state == null) {
            return;
        }
        RoleAction cardAction = windowCardAction(actions, contest).orElse(null);
        if (cardAction != null && "BREAK_ORDER".equals(cardAction.getRushTactic())) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "RUSH_TACTIC_INVALID_BINDING");
        }
    }

    // 取窗口卡动作：窗口回合只允许绑定到同一争夺实例。
    private void reserveBreakOrderForGateContest(GameContext gameContext, LycheeContestState contest,
                                                 GameActions actions, int round,
                                                 LycheeRoundEvents roundEvents) {
        if (actions == null) {
            return;
        }
        LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
        RoleAction action = firstAction(actions);
        String costType = keeper.reserveBreakOrderForWindow(gameContext, state, action,
                ActionType.VERIFY_GATE, round, roundEvents);
        if (costType != null) {
            contest.getBreakOrderCostTypes().put(actions.getPlayerId(), costType);
        }
    }

    private void releaseBreakOrderReservations(GameContext gameContext, LycheeContestState contest,
                                               LycheeTeamState exceptWinner) {
        if (contest == null || contest.getBreakOrderCostTypes().isEmpty()) {
            return;
        }
        for (Map.Entry<Integer, String> entry : contest.getBreakOrderCostTypes().entrySet()) {
            if (exceptWinner != null && exceptWinner.getPlayerId() == entry.getKey()) {
                continue;
            }
            gameContext.getBean(LycheeTeamState.class, entry.getKey())
                    .ifPresent(state -> keeper.releaseReservedBreakOrder(gameContext, state, entry.getValue()));
        }
    }

    private Optional<RoleAction> windowCardAction(GameActions actions, LycheeContestState contest) {
        if (actions == null || actions.getActions() == null) {
            return Optional.empty();
        }
        return actions.getActions()
                .stream()
                .filter(action -> action.getAction() == ActionType.WINDOW_CARD)
                .filter(action -> Objects.equals(action.getContestId(), contest.getContestId()))
                .findFirst();
    }

    // 消费窗口卡资源并计算支出：冲突或非法卡按弃权处理。
    private String consumeWindowCard(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                     LycheeContestState contest, LycheeRoundEvents roundEvents, int round,
                                     Set<Integer> conflictPlayers, Set<Integer> reportedConflictPlayers) {
        if (state == null) {
            return "ABSTAIN";
        }
        if (passDefenderCannotPlayCard(contest, state)) {
            return "ABSTAIN";
        }
        if (conflictPlayers != null && conflictPlayers.contains(state.getPlayerId())) {
            if (reportedConflictPlayers == null || reportedConflictPlayers.add(state.getPlayerId())) {
                keeper.addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_CONFLICT");
            }
            return "ABSTAIN";
        }
        List<RoleAction> cards = actions == null || actions.getActions() == null ? Collections.emptyList()
                : actions.getActions().stream()
                .filter(action -> action.getAction() == ActionType.WINDOW_CARD)
                .filter(action -> Objects.equals(action.getContestId(), contest.getContestId()))
                .collect(Collectors.toList());
        if (cards.size() > 1) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_CONFLICT");
            return "ABSTAIN";
        }
        String card = cards.isEmpty() ? "ABSTAIN" : Objects.toString(cards.get(0).getCard(), "ABSTAIN");
        if (!isKnownWindowCard(gameContext, card)) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return "ABSTAIN";
        }
        int costCount = payCardCost(gameContext, state, card);
        if (costCount < 0) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return "ABSTAIN";
        }
        recordWindowCost(contest, state, costCount);
        return card;
    }

    // 校验窗口卡是否在配置内；ABSTAIN始终合法。
    private boolean passDefenderCannotPlayCard(LycheeContestState contest, LycheeTeamState state) {
        if (contest == null || state == null || !"PASS".equals(contest.getContestType())
                || state.getPlayerId() == contest.getInitiatorPlayerId()) {
            return false;
        }
        if (state.isDelivered() || state.isRetired()) {
            return true;
        }
        return state.getProcessRemainingRound() > 0 && state.getCurrentProcessType() != null;
    }

    private boolean isKnownWindowCard(GameContext gameContext, String card) {
        if ("ABSTAIN".equals(card)) {
            return true;
        }
        return LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getBeats().containsKey(card);
    }

    // 按卡片类型扣费：兵丁令、强行、烟碟、仙功三类分支。
    private int payCardCost(GameContext gameContext, LycheeTeamState state, String card) {
        if ("ABSTAIN".equals(card)) {
            return 0;
        }
        if ("BING_ZHENG".equals(card)) {
            if (state.getGuardActionPoint() <= 0) {
                return -1;
            }
            state.setGuardActionPoint(state.getGuardActionPoint() - 1);
            return 1;
        }
        if ("QIANG_XING".equals(card)) {
            if (hasQiangXingFreeBuff(state)) {
                return 0;
            }
            if (state.getResources().getOrDefault("FAST_HORSE", 0) > 0) {
                LycheeResourceService.decrementResource(state.getResources(), "FAST_HORSE", 1);
                return 1;
            }
            if (state.getResources().getOrDefault("SHORT_HORSE", 0) > 0) {
                LycheeResourceService.decrementResource(state.getResources(), "SHORT_HORSE", 1);
                return 1;
            }
            return -1;
        }
        if ("YAN_DIE".equals(card)) {
            if (LycheeResourceService.consumeResourceByEffect(gameContext, state, "WINDOW_COST")) {
                return 1;
            }
            if (state.getResources().getOrDefault("PASS_TOKEN", 0) > 0) {
                LycheeResourceService.decrementResource(state.getResources(), "PASS_TOKEN", 1);
                return 1;
            }
            if (state.getResources().getOrDefault("OFFICIAL_PERMIT", 0) > 0) {
                LycheeResourceService.decrementResource(state.getResources(), "OFFICIAL_PERMIT", 1);
                return 1;
            }
            return -1;
        }
        if ("XIAN_GONG".equals(card)) {
            int availableGoodFruit = Math.max(0, state.getGoodFruit() - state.getFrozenGoodFruit());
            if (state.getFreshness() < 80 || availableGoodFruit <= 0) {
                return -1;
            }
            state.setGoodFruit(state.getGoodFruit() - 1);
            return 1;
        }
        return -1;
    }

    // 强行牌可由马类资源支付；已有马类速移或疾行令生效时免费。
    private boolean hasQiangXingFreeBuff(LycheeTeamState state) {
        return weatherFreshnessService.hasHorseBuff(state)
                || state.getBuffs().stream().anyMatch(buff -> "RUSH_SPEED".equals(buff.getType()));
    }

    // Tracks real window-card costs for events and diagnostics.
    private void recordWindowCost(LycheeContestState contest, LycheeTeamState state, int costCount) {
        if (costCount <= 0 || state == null) {
            return;
        }
        if (state.getCamp() == CampType.RED) {
            contest.setRedCostCount(contest.getRedCostCount() + costCount);
        } else if (state.getCamp() == CampType.BLUE) {
            contest.setBlueCostCount(contest.getBlueCostCount() + costCount);
        }
    }

    // 红蓝出牌关系对照：按胜负规则表决定该轮胜负。
    private String cardWinner(GameContext gameContext, String redCard, String blueCard) {
        if (Objects.equals(redCard, blueCard)) {
            return "DRAW";
        }
        if ("ABSTAIN".equals(redCard)) {
            return "BLUE";
        }
        if ("ABSTAIN".equals(blueCard)) {
            return "RED";
        }
        Map<String, List<String>> beats = LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getBeats();
        if (beats.getOrDefault(redCard, Collections.emptyList()).contains(blueCard)) {
            return "RED";
        }
        if (beats.getOrDefault(blueCard, Collections.emptyList()).contains(redCard)) {
            return "BLUE";
        }
        return "DRAW";
    }

    // 只有双方都有效消耗时才算有效交火，触发悬赏与额外打点事件。
    private void recordEffectiveWindowSignals(GameContext gameContext, LycheeContestState contest, int round,
                                              LycheeRoundEvents roundEvents) {
        if (contest.getRedCostCount() <= 0 || contest.getBlueCostCount() <= 0) {
            return;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
        if (nodeState == null) {
            return;
        }
        // 有效窗口定义为双方都非弃权且都实际付出成本；只有 PASS 窗口计入关隘交火信号。
        if ("PASS".equals(contest.getContestType())) {
            bountyService.recordEffectiveCombat(gameContext, nodeState);
        }
        addEvent(roundEvents, round, "WINDOW_EFFECTIVE_COMBAT")
                .put("contestId", contest.getContestId())
                .put("contestType", contest.getContestType())
                .put("targetNodeId", contest.getTargetNodeId());
    }

    private void recordPassWindowResultSignals(GameContext gameContext, LycheeContestState contest, int round,
                                               LycheeRoundEvents roundEvents) {
        if (!"PASS".equals(contest.getContestType())) {
            return;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
        if (nodeState == null) {
            return;
        }
        LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, contest.getInitiatorPlayerId()).orElse(null);
        if (attacker != null && !Objects.equals(attacker.getCamp().name(), contest.getWinnerTeamId())) {
            bountyService.recordGuardBlock(gameContext, nodeState, round, roundEvents);
        }
    }

    // 按 winnerTeamId 映射具体队伍实体，供后续结算读取。
    private LycheeTeamState contestWinnerState(LycheeContestState contest, LycheeTeamState red, LycheeTeamState blue) {
        if ("RED".equals(contest.getWinnerTeamId())) {
            return red;
        }
        if ("BLUE".equals(contest.getWinnerTeamId())) {
            return blue;
        }
        return null;
    }

    // 取动作列表第一项，调用端已保证有序与合法性。
    private RoleAction firstAction(GameActions gameActions) {
        if (gameActions == null || gameActions.getActions() == null || gameActions.getActions().isEmpty()) {
            return null;
        }
        return gameActions.getActions().get(0);
    }

    // 统一构造回放事件序号，保持顺序稳定。
    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.add(event);
        return event;
    }

    private List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                                    ResolvePhase phase, int round) {
        return LycheeGameRoleKeeper.resolveOrderPolicy(gameContext)
                .actionsInResolveOrder(gameContext, actionMap, phase, round);
    }
}
