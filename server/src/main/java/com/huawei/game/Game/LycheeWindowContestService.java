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

    private final LycheeGameRoleKeeper keeper;
    private final LycheeTaskService taskService;
    private final LycheeGuardService guardService;
    private final LycheeBountyService bountyService;
    private final LycheeWeatherFreshnessService weatherFreshnessService;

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

    Set<Integer> createResourceContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                        int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> claims = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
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
                continue;
            }
            RoleAction first = firstAction(entry.getValue().get(0));
            LycheeContestState contest = new LycheeContestState();
            LycheeMatchState matchState = LycheeGameRoleKeeper.matchState(gameContext);
            int sequence = matchState.getContestSequence() + 1;
            matchState.setContestSequence(sequence);
            contest.setContestId(String.format("C_%03d_%03d", round, sequence));
            contest.setContestType("RESOURCE");
            contest.setTargetNodeId(first.getTargetNodeId());
            contest.setResourceType(first.getResourceType());
            contest.setTotalRounds(LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getTotalRounds());
            contest.setDeadlineRound(round + 1);
            for (GameActions actions : entry.getValue()) {
                contestedPlayers.add(actions.getPlayerId());
                LycheeTeamState state = gameContext.getRequiredBean(LycheeTeamState.class, actions.getPlayerId());
                if (state.getCamp() == CampType.RED) {
                    contest.setRedPlayerId(actions.getPlayerId());
                } else if (state.getCamp() == CampType.BLUE) {
                    contest.setBluePlayerId(actions.getPlayerId());
                }
            }
            matchState.getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId())
                    .put("resourceType", contest.getResourceType());
        }
        return contestedPlayers;
    }

    Set<Integer> createTaskContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> taskClaims = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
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

    Set<Integer> createObstacleContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                        int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> clears = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.CLEAR) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartWindowAction(state)) {
                continue;
            }
            String targetNodeId = validObstacleClearTarget(gameContext, state, action);
            if (targetNodeId == null || !canWindowAt(gameContext, targetNodeId)) {
                continue;
            }
            clears.computeIfAbsent(targetNodeId, ignored -> new ArrayList<>()).add(actions);
        }
        Set<Integer> contestedPlayers = new HashSet<>();
        for (Map.Entry<String, List<GameActions>> entry : clears.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "OBSTACLE", entry.getKey(), null);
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

    Set<Integer> createGateContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> verifies = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.VERIFY_GATE) {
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
            LycheeContestState contest = createContest(gameContext, round, "GATE", entry.getKey(), null);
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

    Set<Integer> createDockContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> boards = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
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

    Set<Integer> createPassContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                    int round, LycheeRoundEvents roundEvents) {
        Set<Integer> contestedPlayers = new HashSet<>();
        for (GameActions actions : actionMap.values()) {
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
                    || guardService.isForcedPassRepeat(attacker, targetNodeId) || !canWindowAt(gameContext, targetNodeId)) {
                continue;
            }
            LycheeTeamState defender = findTeamByCamp(gameContext, nodeState.getGuard().getOwnerTeamId()).orElse(null);
            if (defender == null) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "PASS", targetNodeId, null);
            contest.setInitiatorPlayerId(attacker.getPlayerId());
            addContestPlayer(gameContext, contest, attacker.getPlayerId());
            addContestPlayer(gameContext, contest, defender.getPlayerId());
            LycheeGameRoleKeeper.matchState(gameContext).getActiveContests().add(contest);
            contestedPlayers.add(attacker.getPlayerId());
            contestedPlayers.add(defender.getPlayerId());
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId())
                    .put("initiatorPlayerId", contest.getInitiatorPlayerId());
        }
        return contestedPlayers;
    }

    void resolveWindowCards(GameContext gameContext, Map<Integer, GameActions> actionMap, int round,
                            LycheeRoundEvents roundEvents) {
        // 严格三拍窗口：到 deadline 才揭示本拍，未出牌或成本不足都按 ABSTAIN。
        for (LycheeContestState contest : LycheeGameRoleKeeper.matchState(gameContext).getActiveContests()) {
            if (contest.isResolved() || round < contest.getDeadlineRound()) {
                continue;
            }
            LycheeTeamState red = gameContext.getBean(LycheeTeamState.class, contest.getRedPlayerId()).orElse(null);
            LycheeTeamState blue = gameContext.getBean(LycheeTeamState.class, contest.getBluePlayerId()).orElse(null);
            String redCard = consumeWindowCard(gameContext, red, actionMap.get(contest.getRedPlayerId()), contest, roundEvents, round);
            String blueCard = consumeWindowCard(gameContext, blue, actionMap.get(contest.getBluePlayerId()), contest, roundEvents, round);
            String winner = cardWinner(gameContext, redCard, blueCard);
            int redBreakOrderPointBonus = consumeBreakOrderWindowPointBonus(gameContext, red,
                    actionMap.get(contest.getRedPlayerId()), contest, redCard, roundEvents, round);
            int blueBreakOrderPointBonus = consumeBreakOrderWindowPointBonus(gameContext, blue,
                    actionMap.get(contest.getBluePlayerId()), contest, blueCard, roundEvents, round);
            if ("RED".equals(winner)) {
                contest.setRedPoint(contest.getRedPoint() + 1);
            } else if ("BLUE".equals(winner)) {
                contest.setBluePoint(contest.getBluePoint() + 1);
            }
            contest.setRedPoint(contest.getRedPoint() + redBreakOrderPointBonus);
            contest.setBluePoint(contest.getBluePoint() + blueBreakOrderPointBonus);
            addEvent(roundEvents, round, "WINDOW_CARD_REVEAL")
                    .put("contestId", contest.getContestId())
                    .put("roundIndex", contest.getRoundIndex())
                    .put("redCard", redCard)
                    .put("blueCard", blueCard)
                    .put("winner", winner)
                    .put("redBreakOrderPointBonus", redBreakOrderPointBonus)
                    .put("blueBreakOrderPointBonus", blueBreakOrderPointBonus)
                    .put("redPoint", contest.getRedPoint())
                    .put("bluePoint", contest.getBluePoint());
            if (contest.getRoundIndex() >= contest.getTotalRounds()) {
                finishContest(gameContext, contest, red, blue, round, roundEvents);
            } else {
                contest.setRoundIndex(contest.getRoundIndex() + 1);
                contest.setDeadlineRound(round + 1);
            }
        }
    }

    void finishContest(GameContext gameContext, LycheeContestState contest, LycheeTeamState red,
                       LycheeTeamState blue, int round, LycheeRoundEvents roundEvents) {
        finishContest(gameContext, contest, red, blue, round, roundEvents, null);
    }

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
                contest.setWinnerTeamId(tieBreak(contest, red, blue));
            }
            recordEffectiveWindowSignals(gameContext, contest, round, roundEvents);
        }
        if ("DRAW".equals(contest.getWinnerTeamId())) {
            applyWindowDrawRest(contest, red, blue, round, roundEvents);
        }
        if (!"DRAW".equals(contest.getWinnerTeamId()) && "RESOURCE".equals(contest.getContestType())) {
            LycheeTeamState winner = "RED".equals(contest.getWinnerTeamId()) ? red : blue;
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null
                    && nodeState.getResourceStock().getOrDefault(contest.getResourceType(), 0) > 0) {
                LycheeResourceService.decrementResource(nodeState.getResourceStock(), contest.getResourceType(), 1);
                LycheeResourceService.incrementResource(winner.getResources(), contest.getResourceType(), 1);
                taskService.completeResourceWindowTasks(gameContext, winner, contest, round, roundEvents);
            }
        } else if ("GATE".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            if (winner != null && !winner.isVerified()) {
                int verifyRound = guardService.verifyGateRound(gameContext, contest.getTargetNodeId(), null);
                keeper.queueProcess(winner, "VERIFY_GATE", contest.getTargetNodeId(), verifyRound);
                addEvent(roundEvents, round, "GATE_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId());
            }
        } else if ("TASK".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeTaskState task = taskService.findTask(gameContext, contest.getTaskId()).orElse(null);
            if (winner != null && task != null && task.isActive() && !task.isCompleted()) {
                LycheeRuleSet.TaskTemplateRule template = taskService.taskTemplateRule(gameContext, task).orElse(null);
                if (taskService.canStartTask(gameContext, winner, task, template) && taskService.consumeTaskStartCost(winner, template)) {
                    winner.setProcessTaskId(task.getTaskId());
                    keeper.queueProcess(winner, "CLAIM_TASK", task.getNodeId(), task.getProcessRound());
                    addEvent(roundEvents, round, "TASK_CONTEST_WIN")
                            .put("contestId", contest.getContestId())
                            .put("playerId", winner.getPlayerId())
                            .put("taskId", task.getTaskId())
                            .put("targetNodeId", task.getNodeId());
                }
            }
        } else if ("OBSTACLE".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null && nodeState.isHasObstacle()) {
                nodeState.setHasObstacle(false);
                nodeState.setObstacleType(null);
                addEvent(roundEvents, round, "OBSTACLE_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId());
                addEvent(roundEvents, round, "OBSTACLE_CLEAR")
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId())
                        .put("action", "WINDOW");
            }
        } else if ("DOCK".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null && nodeState.getProcessType() != null) {
                String processType = nodeState.getProcessType();
                int processTotalRound = keeper.processRound(gameContext, contest.getTargetNodeId(), processType,
                        nodeState.getProcessRound(), round);
                keeper.queueProcess(winner, processType, contest.getTargetNodeId(), processTotalRound);
                taskService.completeDockWindowTasks(gameContext, winner, contest, round, roundEvents);
                addEvent(roundEvents, round, "DOCK_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId())
                        .put("processType", processType);
            }
        } else if ("PASS".equals(contest.getContestType())) {
            LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, contest.getInitiatorPlayerId()).orElse(null);
            if (attacker != null && Objects.equals(attacker.getCamp().name(), contest.getWinnerTeamId())) {
                LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
                if (nodeState != null) {
                    int tax = guardService.forcedPassTax(gameContext, nodeState);
                    keeper.queueProcess(attacker, "FORCED_PASS", contest.getTargetNodeId(), tax);
                    addEvent(roundEvents, round, "PASS_CONTEST_WIN")
                            .put("contestId", contest.getContestId())
                            .put("playerId", attacker.getPlayerId())
                            .put("targetNodeId", contest.getTargetNodeId())
                            .put("timeTax", tax);
                }
            } else if (attacker != null) {
                addEvent(roundEvents, round, "PASS_CONTEST_DEFENDED")
                        .put("contestId", contest.getContestId())
                        .put("playerId", attacker.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId());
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

    private void applyWindowDrawRest(LycheeContestState contest, LycheeTeamState red, LycheeTeamState blue,
                                     int round, LycheeRoundEvents roundEvents) {
        restAfterWindowDraw(red);
        restAfterWindowDraw(blue);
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

    private void restAfterWindowDraw(LycheeTeamState state) {
        if (state == null || state.isDelivered() || state.isRetired()) {
            return;
        }
        // 平局后注销本次窗口动作，休整结束后客户端必须重新提交动作。
        keeper.queueProcess(state, "RESTING", state.getCurrentNodeId(), WINDOW_DRAW_REST_ROUND);
    }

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

    private boolean isProcessAction(ActionType actionType) {
        return actionType == ActionType.PROCESS || actionType == ActionType.dock;
    }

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

    private boolean isDockWindowProcessType(GameContext gameContext, String processType) {
        List<String> configuredTypes = LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getDockProcessTypes();
        if (configuredTypes.isEmpty()) {
            return "BOARD".equals(processType);
        }
        return configuredTypes.contains(processType);
    }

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

    private boolean canWindowAt(GameContext gameContext, String nodeId) {
        return Optional.ofNullable(LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(nodeId))
                .map(LycheeNodeState::isCanWindow)
                .orElse(true);
    }

    private boolean canStartWindowAction(LycheeTeamState state) {
        return state != null
                && !state.isDelivered()
                && !state.isRetired()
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

    private Optional<LycheeTeamState> findTeamByCamp(GameContext gameContext, String teamId) {
        return LycheeGameRoleKeeper.getTeamStates(gameContext).stream()
                .filter(state -> Objects.equals(state.getCamp().name(), teamId))
                .findFirst();
    }

    private int consumeBreakOrderWindowPointBonus(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                                  LycheeContestState contest, String card,
                                                  LycheeRoundEvents roundEvents, int round) {
        if ("ABSTAIN".equals(card) || !hasWindowCardAction(actions, contest)) {
            return 0;
        }
        RoleAction cardAction = windowCardAction(actions, contest).orElse(null);
        LycheeRuleSet.RushTacticRule breakOrder = keeper.consumeBreakOrder(gameContext, state, cardAction,
                ActionType.WINDOW_CARD, round, roundEvents);
        if (breakOrder == null) {
            return 0;
        }
        int bonus = Math.max(0, breakOrder.getWindowPointBonus());
        if (bonus > 0) {
            addEvent(roundEvents, round, "BREAK_ORDER_WINDOW_BONUS")
                    .put("playerId", state.getPlayerId())
                    .put("contestId", contest.getContestId())
                    .put("breakOrderPointBonus", bonus);
        }
        return bonus;
    }

    private boolean hasWindowCardAction(GameActions actions, LycheeContestState contest) {
        return windowCardAction(actions, contest).isPresent();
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

    private String consumeWindowCard(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                     LycheeContestState contest, LycheeRoundEvents roundEvents, int round) {
        if (state == null) {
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
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return "ABSTAIN";
        }
        recordWindowCost(contest, state, costCount);
        return card;
    }

    private boolean isKnownWindowCard(GameContext gameContext, String card) {
        if ("ABSTAIN".equals(card)) {
            return true;
        }
        return LycheeGameRoleKeeper.ruleSet(gameContext).getWindow().getBeats().containsKey(card);
    }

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
            if (weatherFreshnessService.hasHorseBuff(state)) {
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
            if (state.getFreshness() < 80 || state.getGoodFruit() <= 0) {
                return -1;
            }
            state.setGoodFruit(state.getGoodFruit() - 1);
            return 1;
        }
        return -1;
    }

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

    private String cardWinner(GameContext gameContext, String redCard, String blueCard) {
        if (Objects.equals(redCard, blueCard)) {
            return "DRAW";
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

    private void recordEffectiveWindowSignals(GameContext gameContext, LycheeContestState contest, int round,
                                              LycheeRoundEvents roundEvents) {
        if (contest.getRedCostCount() <= 0 || contest.getBlueCostCount() <= 0) {
            return;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(contest.getTargetNodeId());
        if (nodeState == null) {
            return;
        }
        // 有效窗口定义为双方都非弃权且都实际付出成本；KEY_PASS 要纳入破关悬赏交火计数。
        bountyService.recordKeyPassCombat(gameContext, nodeState, round, roundEvents);
        addEvent(roundEvents, round, "WINDOW_EFFECTIVE_COMBAT")
                .put("contestId", contest.getContestId())
                .put("contestType", contest.getContestType())
                .put("targetNodeId", contest.getTargetNodeId());
        if (!"PASS".equals(contest.getContestType())) {
            return;
        }
        LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, contest.getInitiatorPlayerId()).orElse(null);
        if (attacker != null && !"DRAW".equals(contest.getWinnerTeamId())
                && !Objects.equals(attacker.getCamp().name(), contest.getWinnerTeamId())) {
            bountyService.recordGuardBlock(gameContext, nodeState, round, roundEvents);
        }
    }

    private String tieBreak(LycheeContestState contest, LycheeTeamState red, LycheeTeamState blue) {
        if (red == null) {
            return "BLUE";
        }
        if (blue == null) {
            return "RED";
        }
        int freshnessCompare = Double.compare(red.getFreshness(), blue.getFreshness());
        if (freshnessCompare != 0) {
            return freshnessCompare > 0 ? "RED" : "BLUE";
        }
        if (red.getGoodFruit() != blue.getGoodFruit()) {
            return red.getGoodFruit() > blue.getGoodFruit() ? "RED" : "BLUE";
        }
        if (contest.getRedCostCount() != contest.getBlueCostCount()) {
            return contest.getRedCostCount() > contest.getBlueCostCount() ? "RED" : "BLUE";
        }
        return "DRAW";
    }

    private LycheeTeamState contestWinnerState(LycheeContestState contest, LycheeTeamState red, LycheeTeamState blue) {
        if ("RED".equals(contest.getWinnerTeamId())) {
            return red;
        }
        if ("BLUE".equals(contest.getWinnerTeamId())) {
            return blue;
        }
        return null;
    }

    private RoleAction firstAction(GameActions gameActions) {
        if (gameActions == null || gameActions.getActions() == null || gameActions.getActions().isEmpty()) {
            return null;
        }
        return gameActions.getActions().get(0);
    }

    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.add(event);
        return event;
    }
}
