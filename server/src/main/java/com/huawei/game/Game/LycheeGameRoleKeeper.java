package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.model.GameActions;
import com.huawei.game.replay.ReplayPlayer;
import com.huawei.game.utils.JsonUtils;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 红蓝双方、路线移动、鲜度损耗、好果转坏果、终点交付和基础得分。
 */
@Slf4j
public class LycheeGameRoleKeeper implements GameRoleKeeper {
    /** 常量：主车队动作集合。 */
    private static final Set<ActionType> MAIN_ACTIONS = new HashSet<>();

    /** 常量：小分队动作集合。 */
    private static final Set<ActionType> SQUAD_ACTIONS = new HashSet<>();

    /** 对战初始化服务。 */
    private final LycheeMatchInitializer matchInitializer = new LycheeMatchInitializer();

    /** 天气与新鲜度服务。 */
    private final LycheeWeatherFreshnessService weatherFreshnessService = new LycheeWeatherFreshnessService();

    /** 悬赏服务。 */
    private final LycheeBountyService bountyService = new LycheeBountyService();

    /** 计分服务。 */
    private final LycheeScoringService scoringService = new LycheeScoringService();

    /** 皇榜任务服务。 */
    private final LycheeTaskService taskService = new LycheeTaskService(this, scoringService);

    /** 关隘设卡服务。 */
    private final LycheeGuardService guardService = new LycheeGuardService(this, bountyService);

    /** 窗口争夺服务。 */
    private final LycheeWindowContestService windowContestService = new LycheeWindowContestService(
            this, taskService, guardService, bountyService, weatherFreshnessService);

    /** 公共对象读条锁服务。 */
    private final LycheeObjectProcessLockService objectProcessLockService =
            new LycheeObjectProcessLockService(taskService, guardService);

    static {
        Collections.addAll(MAIN_ACTIONS, ActionType.WAIT, ActionType.MOVE, ActionType.DELIVER,
                ActionType.VERIFY_GATE, ActionType.SET_GUARD, ActionType.BREAK_GUARD,
                ActionType.FORCED_PASS, ActionType.CLAIM_RESOURCE, ActionType.USE_RESOURCE,
                ActionType.CLAIM_TASK, ActionType.CLEAR, ActionType.PROCESS, ActionType.DOCK, ActionType.dock,
                ActionType.RUSH_SPEED, ActionType.RUSH_PROTECT, ActionType.BREAK_ORDER);
        Collections.addAll(SQUAD_ACTIONS, ActionType.SQUAD_SCOUT, ActionType.SQUAD_CLEAR,
                ActionType.SQUAD_REINFORCE, ActionType.SQUAD_WEAKEN);
    }

    /**
     * 初始化一场对局的基础状态：创建地图状态、玩家队伍状态和回合事件。
     */
    @Override
    public void init(GameContext gameContext) {
        LycheeRuleSet ruleSet = ruleSet(gameContext);
        GameStartMap map = getStartMap(gameContext);
        LycheeMapGameplayApplier.apply(map, ruleSet);
        GameMapNode startNode = findStartNode(map);
        gameContext.putBean(matchInitializer.initMatchState(gameContext, map));
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        Collection<GamePlayerMetadata> players = battlefield.getGamePlayers().isEmpty()
                ? gameContext.getBeansOfType(GamePlayerMetadata.class).values()
                : battlefield.getGamePlayers().values();
        for (GamePlayerMetadata player : players) {
            LycheeTeamState state = new LycheeTeamState();
            state.setPlayerId(player.getPlayerId());
            state.setPlayerName(player.getPlayerName());
            state.setCamp(player.getCamp());
            state.setOnline(player.isOnline());
            state.setCurrentNodeId(startNode.getNodeId());
            state.setGoodFruit(ruleSet.getInitial().getGoodFruit());
            state.setBadFruit(ruleSet.getInitial().getBadFruit());
            state.setFreshness(ruleSet.getInitial().getFreshness());
            state.setSquadAvailable(ruleSet.getInitial().getSquadAvailable());
            state.setGuardActionPoint(ruleSet.getInitial().getGuardActionPoint());
            state.setNextFreshnessThreshold(weatherFreshnessService.firstFreshnessThreshold(gameContext));
            gameContext.putBean(player.getPlayerId(), state);
            log.info("初始化荔枝贡运队，playerId={}, camp={}, startNode={}",
                    player.getPlayerId(), player.getCamp(), startNode.getNodeId());
        }
        gameContext.putBean(new LycheeRoundEvents());
    }

    /** 在回合动作执行前刷新状态。 */
    @Override
    public void beforeAction(GameContext gameContext) {
        gameContext.putBean(new LycheeRoundEvents());
        captureRoundStartScorePreview(gameContext);
    }

    /** 记录本帧开始时双方公开分数，供悬赏等同帧敏感规则使用。 */
    private void captureRoundStartScorePreview(GameContext gameContext) {
        LycheeMatchState matchState = gameContext.getBean(LycheeMatchState.class).orElse(null);
        if (matchState == null) {
            return;
        }
        Map<String, Integer> scorePreview = new LinkedHashMap<>();
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            if (state.getCamp() != null) {
                scorePreview.put(state.getCamp().name(), scorePreviewScore(state));
            }
        }
        matchState.setRoundStartScorePreview(scorePreview);
    }

    /** 计算公开分数预览：已交付取总分，未交付取任务、悬赏和罚分的当前可见合计。 */
    public static int scorePreviewScore(LycheeTeamState state) {
        if (state == null) {
            return 0;
        }
        if (state.isDelivered()) {
            return Math.max(0, state.getTotalScore());
        }
        return Math.max(0, state.getTaskScore() + state.getBountyScore() - state.getPenaltyScore());
    }

    /**
     * 主循环每回合入口：
     * 先执行系统层状态更新，再逐队处理缺失、交付、争夺、主动作。
     */
    @Override
    public void action(GameContext gameContext) {
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = roundManager.getRound();
        Map<Integer, GameActions> actionMap = roundManager.getCurrentRoundActions();
        LycheeRoundEvents roundEvents = gameContext.getRequiredBean(LycheeRoundEvents.class);
        // Tick 顺序很重要：先结算跨 Tick 状态，再创建新争夺，最后执行本 Tick 主动作。
        weatherFreshnessService.tickBuffs(gameContext);
        pruneExpiredScoutMarkers(gameContext, round, roundEvents);
        Map<String, Integer> preWeatherGuardDefense = bountyService.preWeatherGuardDefenseSnapshot(gameContext);
        weatherFreshnessService.weatherGuards(gameContext, round, roundEvents);
        updateRushPhase(gameContext, round, roundEvents);
        taskService.expireTasks(gameContext, round, roundEvents);
        bountyService.expireInvalidBounties(gameContext, round, roundEvents);
        bountyService.triggerGuardHoldBounties(gameContext, round, roundEvents, preWeatherGuardDefense);
        resolveSquadOrders(gameContext, round, roundEvents);
        bountyService.expireInvalidBounties(gameContext, round, roundEvents);
        Set<Integer> windowHandledPlayers = new HashSet<>(
                windowContestService.resolveWindowCards(gameContext, actionMap, round, roundEvents));
        dispatchSquadActions(gameContext, actionMap, round, roundEvents);
        windowHandledPlayers.addAll(windowContestService.createResourceContests(gameContext, actionMap, round, roundEvents));
        windowHandledPlayers.addAll(windowContestService.createTaskContests(gameContext, actionMap, round, roundEvents));
        windowHandledPlayers.addAll(windowContestService.createObstacleContests(gameContext, actionMap, round, roundEvents));
        windowHandledPlayers.addAll(windowContestService.createGateContests(gameContext, actionMap, round, roundEvents));
        windowHandledPlayers.addAll(windowContestService.createDockContests(gameContext, actionMap, round, roundEvents));
        windowHandledPlayers.addAll(windowContestService.createPassContests(gameContext, actionMap, round, roundEvents));
        objectProcessLockService.refreshRoundLocks(gameContext);
        windowHandledPlayers.addAll(objectProcessLockService.rejectSameRoundObjectConflicts(
                gameContext, actionMap, windowHandledPlayers, round, roundEvents, this));
        for (LycheeTeamState state : mainActionResolveOrder(gameContext, round)) {
            GameActions playerActions = actionMap.get(state.getPlayerId());
            if (state.isRetired()) {
                syncPlayerMetadata(gameContext, state);
                continue;
            }
            if (!state.isDelivered() && recordMissingAction(gameContext, state, playerActions, round, roundEvents)) {
                syncPlayerMetadata(gameContext, state);
                continue;
            }
            if (state.isDelivered()) {
                rejectRepeatedDeliver(playerActions, state, round, roundEvents);
                scoringService.applyPostDeliverPenalty(gameContext, state, playerActions, round, roundEvents);
                syncPlayerMetadata(gameContext, state);
                continue;
            }
            boolean contesting = isContesting(gameContext, state);
            if (windowHandledPlayers.contains(state.getPlayerId()) || contesting) {
                if (contesting) {
                    state.setState("CONTESTING");
                }
                weatherFreshnessService.applyFreshnessLoss(gameContext, state, false, round, roundEvents);
                syncPlayerMetadata(gameContext, state);
                continue;
            }
            RoleAction action = mainAction(gameContext, playerActions, state, round, roundEvents);
            boolean movingThisRound = executeAction(gameContext, state, action, playerActions, round, roundEvents);
            weatherFreshnessService.applyFreshnessLoss(gameContext, state, movingThisRound, round, roundEvents);
            syncPlayerMetadata(gameContext, state);
        }
        bountyService.expireInvalidBounties(gameContext, round, roundEvents);
        taskService.refreshTasks(gameContext, round, roundEvents);
    }

    /**
     * 生成主动作结算顺序。
     *
     * <p>公共窗口和窗口卡仍按各自规则独立结算；这里仅处理普通主动作的先后。
     * 使用对局 seed、回合、阶段和玩家身份盐生成稳定哈希顺序，避免长期固定低 playerId、
     * 高 playerId 或固定阵营先处理。</p>
     */
    private List<LycheeTeamState> mainActionResolveOrder(GameContext gameContext, int round) {
        return resolveOrderPolicy(gameContext)
                .teamsInResolveOrder(gameContext, ResolvePhase.MAIN_ACTION, round);
    }

    private void rejectRepeatedDeliver(GameActions actions, LycheeTeamState state, int round,
                                       LycheeRoundEvents roundEvents) {
        if (actions == null || actions.getActions() == null) {
            return;
        }
        boolean hasDeliver = actions.getActions()
                .stream()
                .filter(Objects::nonNull)
                .anyMatch(action -> action.getAction() == ActionType.DELIVER);
        if (hasDeliver) {
            addActionRejectedEvent(roundEvents, round, state, "ALREADY_DELIVERED");
        }
    }

    /**
     * 对局后处理钩子。
     *
     * <p>比赛结束由 Director 统一编排，确保 over 消息、replay 结束帧和 data.csv
     * 都完成写出后，才把全局状态切换为 OVER。</p>
     */
    @Override
    public void afterAction(GameContext gameContext) {
    }

    /** 获取顺序。 */
    @Override
    public int getOrder() {
        return 100;
    }

    /**
     * 处理缺失动作计数：
     * 到达警告阈值生成提示，超限则触发退场。
     */
    private boolean recordMissingAction(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                        int round, LycheeRoundEvents roundEvents) {
        // 缺失动作按连续轮数处理；玩家重新提交任意动作后连续计数清零。
        if (actions != null && !actions.isServerGeneratedMissingAction()) {
            state.setMissingActionRounds(0);
            return false;
        }
        int missingRounds = state.getMissingActionRounds() + 1;
        state.setMissingActionRounds(missingRounds);
        LycheeRuleSet.RetirementRules retirement = ruleSet(gameContext).getRetirement();
        int warningRound = Math.max(1, retirement.getWarningAfterMissingRounds());
        int retireRound = Math.max(warningRound, retirement.getRetireAfterMissingRounds());
        if (missingRounds == warningRound) {
            addEvent(roundEvents, round, "DISCONNECT_WARNING")
                    .put("playerId", state.getPlayerId())
                    .put("missingActionRounds", missingRounds)
                    .put("retireAfterMissingRounds", retireRound);
        }
        if (missingRounds >= retireRound) {
            retireTeam(gameContext, state, round, roundEvents, missingRounds);
            return true;
        }
        return false;
    }

    /**
     * 退场处理：清空移动、读条、守卫、争夺参与关系并回写事件。
     */
    private void retireTeam(GameContext gameContext, LycheeTeamState state, int round,
                            LycheeRoundEvents roundEvents, int missingRounds) {
        state.setRetired(true);
        state.setOnline(false);
        state.setState("RETIRED");
        state.setRetiredRound(round);
        // 退赛后主车队从地图投影中移除，同时清掉所有未完成移动/读条状态。
        state.setCurrentNodeId(null);
        state.setNextNodeId(null);
        state.setRouteEdgeId(null);
        state.setRouteType(null);
        state.setMoveProgressRound(0);
        state.setCurrentEdgeCost(0);
        state.setMoveProgress(0.0D);
        state.setEdgeProgressPermille(0);
        state.setEdgeProgressMs(0);
        state.setEdgeTotalMs(0);
        state.setCurrentProcessType(null);
        state.setProcessTargetNodeId(null);
        state.setProcessRemainingRound(0);
        state.setProcessTotalRound(0);
        state.setProcessStartedRound(0);
        state.setProcessResourceType(null);
        state.setProcessTaskId(null);
        state.setProcessDefense(0);
        state.setForcedPassReadyNodeId(null);
        state.setFrozenGoodFruit(0);

        String teamId = state.getCamp() == null ? null : state.getCamp().name();
        LycheeMatchState matchState = matchState(gameContext);
        int squadBefore = matchState.getSquadOrders().size();
        matchState.getSquadOrders().removeIf(order -> order.getPlayerId() == state.getPlayerId()
                || Objects.equals(order.getTeamId(), teamId));
        int cancelledSquads = squadBefore - matchState.getSquadOrders().size();

        int clearedGuards = 0;
        if (teamId != null) {
            for (LycheeNodeState nodeState : matchState.getNodes().values()) {
                LycheeGuardState guard = nodeState.getGuard();
                if (guard != null && Objects.equals(guard.getOwnerTeamId(), teamId) && guard.getDefense() > 0) {
                    guard.setDefense(0);
                    clearedGuards++;
                }
            }
        }

        int cancelledContests = 0;
        for (LycheeContestState contest : matchState.getActiveContests()) {
            if (contest.isResolved()) {
                continue;
            }
            if (contest.getRedPlayerId() == state.getPlayerId() || contest.getBluePlayerId() == state.getPlayerId()
                    || contest.getInitiatorPlayerId() == state.getPlayerId()) {
                String survivorTeamId = contestSurvivorTeamId(gameContext, contest, state.getPlayerId());
                if (survivorTeamId == null) {
                    contest.setResolved(true);
                    contest.setWinnerTeamId("CANCELLED_BY_RETIREMENT");
                } else {
                    windowContestService.finishContest(gameContext, contest,
                            gameContext.getBean(LycheeTeamState.class, contest.getRedPlayerId()).orElse(null),
                            gameContext.getBean(LycheeTeamState.class, contest.getBluePlayerId()).orElse(null),
                            round, roundEvents, survivorTeamId);
                }
                cancelledContests++;
            }
        }

        addEvent(roundEvents, round, "PLAYER_RETIRED")
                .put("playerId", state.getPlayerId())
                .put("missingActionRounds", missingRounds);
        addEvent(roundEvents, round, "RETIREMENT_CLEANUP")
                .put("playerId", state.getPlayerId())
                .put("cancelledSquadOrders", cancelledSquads)
                .put("clearedGuards", clearedGuards)
                .put("cancelledContests", cancelledContests);
    }

    /** 获取争夺中剩余一方队伍 ID。 */
    private String contestSurvivorTeamId(GameContext gameContext, LycheeContestState contest, int retiredPlayerId) {
        int survivorPlayerId;
        if (contest.getRedPlayerId() == retiredPlayerId) {
            survivorPlayerId = contest.getBluePlayerId();
        } else if (contest.getBluePlayerId() == retiredPlayerId) {
            survivorPlayerId = contest.getRedPlayerId();
        } else {
            return null;
        }
        LycheeTeamState survivor = gameContext.getBean(LycheeTeamState.class, survivorPlayerId).orElse(null);
        if (survivor == null || survivor.isRetired() || survivor.getCamp() == null) {
            return null;
        }
        return survivor.getCamp().name();
    }

    /**
     * 执行动作分发：优先续航读条，否则按动作类型落到具体处理器。
     */
    private boolean executeAction(GameContext gameContext, LycheeTeamState state, RoleAction action,
                                  GameActions gameActions, int round, LycheeRoundEvents roundEvents) {
        ActionType actionType = action == null || action.getAction() == null ? ActionType.WAIT : action.getAction();
        if (state.getProcessRemainingRound() > 0) {
            if ("RESTING".equals(state.getCurrentProcessType()) && !isPassiveWait(gameActions, action)) {
                addActionRejectedEvent(roundEvents, round, state, "RESTING_ACTION_FORBIDDEN");
            }
            advanceProcess(gameContext, state, round, roundEvents);
            return false;
        }
        if ("COST_BANKRUPT".equals(state.getState())) {
            state.setState("IDLE");
        }
        if (isMovingOnRouteEdge(state) && !isAllowedWhileMoving(gameContext, actionType, action)) {
            state.setState("WAITING");
            addActionRejectedEvent(roundEvents, round, state, "MOVING_ACTION_FORBIDDEN");
            return false;
        }
        if (objectProcessLockService.rejectIfActionObjectBusy(gameContext, state, action, round, roundEvents, this)) {
            state.setState("WAITING");
            return false;
        }
        if (isSafeZoneForbidden(gameContext, state, actionType)) {
            state.setState("WAITING");
            addActionRejectedEvent(roundEvents, round, state, "SAFE_ZONE_FORBIDDEN");
            return false;
        }
        if (actionType == ActionType.DELIVER) {
            deliver(gameContext, state, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.VERIFY_GATE) {
            guardService.verifyGate(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.CLAIM_RESOURCE) {
            claimResource(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.USE_RESOURCE) {
            boolean moveBuffApplied = useResource(gameContext, state, action, round, roundEvents);
            if (moveBuffApplied && canSystemWaitGlide(state)) {
                return move(gameContext, state, state.getNextNodeId(), round, roundEvents);
            }
            return false;
        }
        if (actionType == ActionType.CLAIM_TASK) {
            taskService.claimTask(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.CLEAR) {
            clearObstacle(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (isProcessAction(actionType)) {
            processNode(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.SET_GUARD) {
            guardService.setGuard(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.BREAK_GUARD) {
            guardService.breakGuard(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.FORCED_PASS) {
            guardService.forcedPass(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.RUSH_SPEED || actionType == ActionType.RUSH_PROTECT) {
            boolean tacticUsed = useRushTactic(gameContext, state, actionType, round, roundEvents);
            if (tacticUsed && actionType == ActionType.RUSH_SPEED && canSystemWaitGlide(state)) {
                return move(gameContext, state, state.getNextNodeId(), round, roundEvents);
            }
            return false;
        }
        if (actionType == ActionType.BREAK_ORDER) {
            useBreakOrder(gameContext, state, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.MOVE) {
            return move(gameContext, state, action.getTargetNodeId(), round, roundEvents);
        }
        if (isSystemWait(gameActions, action) && canSystemWaitGlide(state)) {
            return move(gameContext, state, state.getNextNodeId(), round, roundEvents);
        }
        state.setState("WAITING");
        addEvent(roundEvents, round, "WAIT")
                .put("playerId", state.getPlayerId())
                .put("nodeId", state.getCurrentNodeId());
        return false;
    }

    /**
     * 判断当前是否为服务端补动作场景下的等待请求。
     */
    private boolean isMovingOnRouteEdge(LycheeTeamState state) {
        return state != null && state.getRouteEdgeId() != null && !state.getRouteEdgeId().trim().isEmpty();
    }

    private boolean isAllowedWhileMoving(GameContext gameContext, ActionType actionType, RoleAction action) {
        if (actionType == null || actionType == ActionType.WAIT || actionType == ActionType.MOVE
                || actionType == ActionType.RUSH_SPEED) {
            return true;
        }
        if (actionType != ActionType.USE_RESOURCE) {
            return false;
        }
        String resourceType = action == null ? null : action.getResourceType();
        LycheeRuleSet.ResourceEffect effect = ruleSet(gameContext).getResourceEffects().get(resourceType);
        return effect != null && "MOVE_BUFF".equals(effect.getEffectType());
    }

    private boolean isSystemWait(GameActions gameActions, RoleAction action) {
        if (gameActions == null) {
            return true;
        }
        if (gameActions.isServerGeneratedMissingAction()) {
            return action == null || action.getAction() == null || action.getAction() == ActionType.WAIT;
        }
        return gameActions.getActions() != null
                && (gameActions.getActions().isEmpty()
                || gameActions.getActions().stream().allMatch(item -> item.getAction() == ActionType.WINDOW_CARD));
    }

    /** 判断当前输入是否只是等待或空心跳，不应打断 RESTING/COST_BANKRUPT 的倒计时。 */
    private boolean isPassiveWait(GameActions gameActions, RoleAction action) {
        if (gameActions != null && gameActions.getActions() != null && gameActions.getActions().isEmpty()) {
            return true;
        }
        return action == null || action.getAction() == null || action.getAction() == ActionType.WAIT;
    }

    /**
     * 是否可在不改变目标的情况下沿既定路径“自动滑行”。
     */
    private boolean canSystemWaitGlide(LycheeTeamState state) {
        if (state.getRouteEdgeId() == null || state.getNextNodeId() == null) {
            return false;
        }
        String stateName = Objects.toString(state.getState(), "");
        return !"PROCESSING".equals(stateName)
                && !"CONTESTING".equals(stateName)
                && !"RESTING".equals(stateName)
                && !"FORCED_PASSING".equals(stateName)
                && !"VERIFYING".equals(stateName)
                && !"DELIVERED".equals(stateName)
                && !"RETIRED".equals(stateName);
    }

    /** 判断是否安全区域禁止。 */
    private boolean isSafeZoneForbidden(GameContext gameContext, LycheeTeamState state, ActionType actionType) {
        if (actionType == null) {
            return false;
        }
        LycheeRuleSet.SafetyRules safety = ruleSet(gameContext).getSafety();
        if (!safety.getSafeZoneNodeIds().contains(state.getCurrentNodeId())) {
            return false;
        }
        if (containsConfiguredAction(safety.getSafeZoneForbiddenActions(), actionType)) {
            return true;
        }
        // 白名单为空时沿用黑名单模式；一旦配置白名单，安全区内只允许这些动作。
        return !safety.getSafeZoneAllowedActions().isEmpty()
                && !containsConfiguredAction(safety.getSafeZoneAllowedActions(), actionType);
    }

    /** 判断安全区移动目标是否禁止。 */
    private boolean containsConfiguredAction(List<String> configuredActions, ActionType actionType) {
        if (configuredActions == null || actionType == null) {
            return false;
        }
        String actionName = actionType.name();
        if (configuredActions.contains(actionName)) {
            return true;
        }
        return actionType.isDockAction()
                && (configuredActions.contains(ActionType.DOCK.name())
                || configuredActions.contains(ActionType.dock.name()));
    }

    private boolean isSafeZoneMoveTargetForbidden(GameContext gameContext, LycheeTeamState state,
                                                  String targetNodeId) {
        LycheeRuleSet.SafetyRules safety = ruleSet(gameContext).getSafety();
        if (!safety.getSafeZoneNodeIds().contains(state.getCurrentNodeId())) {
            return false;
        }
        String reverifyNodeId = safety.getReverifyNodeId();
        // S15 里的 MOVE 是特例动作：只能向配置的复验点撤出，避免安全区绕路。
        return reverifyNodeId != null && !reverifyNodeId.trim().isEmpty()
                && !Objects.equals(reverifyNodeId, targetNodeId);
    }

    /** 安全区回 S14 复验点时，不受 S14 现有设卡、障碍和强闯窗口阻断。 */
    private boolean isSafeZoneReturnMove(GameContext gameContext, LycheeTeamState state, String targetNodeId) {
        LycheeRuleSet.SafetyRules safety = ruleSet(gameContext).getSafety();
        return safety.getSafeZoneNodeIds().contains(state.getCurrentNodeId())
                && Objects.equals(safety.getReverifyNodeId(), targetNodeId);
    }

    /**
     * 执行主行动作 MOVE：
     * 校验目标、障碍、守卫阻挡并计算边上速度与进度。
     */
    private boolean move(GameContext gameContext, LycheeTeamState state, String targetNodeId, int round,
                         LycheeRoundEvents roundEvents) {
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "MOVE_MISSING_TARGET");
            return false;
        }
        if (rejectIfCurrentProcessRequired(gameContext, state, round, roundEvents)) {
            return false;
        }
        if (isSafeZoneMoveTargetForbidden(gameContext, state, targetNodeId)) {
            addActionRejectedEvent(roundEvents, round, state, "SAFE_ZONE_FORBIDDEN");
            return false;
        }
        boolean safeZoneReturnMove = isSafeZoneReturnMove(gameContext, state, targetNodeId);
        GameStartMap map = getStartMap(gameContext);
        Optional<GameMapEdge> edgeOpt = findEdge(map, state.getCurrentNodeId(), targetNodeId);
        if (!edgeOpt.isPresent()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "MOVE_EDGE_NOT_FOUND");
            log.warn("非法移动：playerId={} from={} to={}", state.getPlayerId(), state.getCurrentNodeId(), targetNodeId);
            return false;
        }
        GameMapEdge edge = edgeOpt.get();
        LycheeNodeState targetNodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (requiresGateVerificationBeforeEntering(gameContext, state, targetNodeState)) {
            addActionRejectedEvent(roundEvents, round, state, "VERIFY_REQUIRED");
            return false;
        }
        if (!safeZoneReturnMove && targetNodeState != null && targetNodeState.isHasObstacle()
                && !Objects.equals(state.getForcedPassReadyNodeId(), targetNodeId)) {
            addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_REACHABLE");
            return false;
        }
        if (!safeZoneReturnMove && guardService.isBlockedByEnemyGuard(state, targetNodeState, roundEvents)
                && !Objects.equals(state.getForcedPassReadyNodeId(), targetNodeId)) {
            addActionRejectedEvent(roundEvents, round, state, "MOVE_BLOCKED_BY_GUARD");
            return false;
        }
        if (!Objects.equals(state.getNextNodeId(), targetNodeId)) {
            // 改道或新出发时，未完成移动进度清零。
            int residualTaxRound = residualPassTaxRound(targetNodeState, state, round);
            int edgeTotalMs = travelCostMs(gameContext, edge) + residualTaxRound * 1000;
            state.setNextNodeId(targetNodeId);
            state.setRouteEdgeId(edge.getEdgeId());
            state.setRouteType(edge.getRouteType());
            state.setEdgeTotalMs(edgeTotalMs);
            state.setCurrentEdgeCost(Math.max(1, (int) Math.ceil(state.getEdgeTotalMs() / 1000.0D)));
            state.setMoveProgressRound(0);
            state.setEdgeProgressMs(0);
            state.setEdgeProgressPermille(0);
            if (residualTaxRound > 0) {
                addEvent(roundEvents, round, "OBSTACLE_RESIDUAL_TAX")
                        .put("playerId", state.getPlayerId())
                        .put("targetNodeId", targetNodeId)
                        .put("clearedByPlayerId", targetNodeState.getResidualPassTaxOwnerPlayerId())
                        .put("clearedByTeamId", targetNodeState.getResidualPassTaxOwnerTeamId())
                        .put("extraRound", residualTaxRound)
                        .put("untilRound", targetNodeState.getResidualPassTaxUntilRound());
            }
            log.info("队伍开始移动，playerId={}, from={}, to={}, cost={}",
                    state.getPlayerId(), state.getCurrentNodeId(), targetNodeId, state.getCurrentEdgeCost());
        }
        state.setState("MOVING");
        state.setFreshnessRouteTypeThisRound(edge.getRouteType());
        recordRouteProgress(state, edge.getRouteType());
        state.setEdgeProgressMs(Math.min(state.getEdgeTotalMs(),
                state.getEdgeProgressMs() + movementProgressMs(gameContext, state, edge, round)));
        state.setMoveProgressRound((int) Math.ceil(state.getEdgeProgressMs() / 1000.0D));
        state.setEdgeProgressPermille(edgeProgressPermille(state));
        state.setMoveProgress(state.getEdgeTotalMs() <= 0 ? 0.0D
                : Math.min(1.0D, state.getEdgeProgressMs() / (double) state.getEdgeTotalMs()));
        addEvent(roundEvents, round, "MOVE_PROGRESS")
                .put("playerId", state.getPlayerId())
                .put("fromNodeId", state.getCurrentNodeId())
                .put("toNodeId", targetNodeId)
                .put("routeEdgeId", edge.getEdgeId())
                .put("progress", state.getMoveProgress())
                .put("edgeProgressPermille", state.getEdgeProgressPermille())
                .put("edgeProgressMs", state.getEdgeProgressMs())
                .put("edgeTotalMs", state.getEdgeTotalMs());
        if (state.getEdgeProgressMs() >= state.getEdgeTotalMs()) {
            state.setCurrentNodeId(targetNodeId);
            state.getProcessedNodeIds().remove(targetNodeId);
            state.setNextNodeId(null);
            state.setRouteEdgeId(null);
            state.setRouteType(null);
            state.setCurrentEdgeCost(0);
            state.setMoveProgressRound(0);
            state.setMoveProgress(0.0D);
            state.setEdgeProgressPermille(0);
            state.setEdgeProgressMs(0);
            state.setEdgeTotalMs(0);
            state.setState("IDLE");
            if (Objects.equals(state.getForcedPassReadyNodeId(), targetNodeId)) {
                state.setForcedPassReadyNodeId(null);
            }
            addEvent(roundEvents, round, "NODE_ENTER")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", targetNodeId);
            log.info("队伍进入站点，playerId={}, node={}", state.getPlayerId(), targetNodeId);
        }
        return true;
    }

    /**
     * 计算移动耗时（毫秒）：
     * 基础路径距离乘路线倍率和天气倍率得到本回合边耗时。
     */
    private boolean rejectIfCurrentProcessRequired(GameContext gameContext, LycheeTeamState state, int round,
                                                   LycheeRoundEvents roundEvents) {
        LycheeNodeState currentNode = matchState(gameContext).getNodes().get(state.getCurrentNodeId());
        if (currentNode == null || currentNode.getProcessType() == null
                || currentNode.getProcessType().trim().isEmpty()
                || "VERIFY".equals(currentNode.getProcessType())) {
            return false;
        }
        if (state.getProcessedNodeIds().contains(state.getCurrentNodeId())) {
            return false;
        }
        addActionRejectedEvent(roundEvents, round, state, "PROCESS_REQUIRED");
        return true;
    }

    private boolean requiresGateVerificationBeforeEntering(GameContext gameContext, LycheeTeamState state,
                                                           LycheeNodeState targetNodeState) {
        if (state == null || state.isVerified() || targetNodeState == null || !targetNodeState.isTerminal()) {
            return false;
        }
        LycheeNodeState currentNode = matchState(gameContext).getNodes().get(state.getCurrentNodeId());
        if (currentNode == null) {
            return false;
        }
        String nodeType = Objects.toString(currentNode.getNodeType(), "");
        String processType = Objects.toString(currentNode.getProcessType(), "");
        return "GATE".equalsIgnoreCase(nodeType) || "VERIFY".equalsIgnoreCase(processType)
                || "S14".equals(state.getCurrentNodeId());
    }

    private int travelCostMs(GameContext gameContext, GameMapEdge edge) {
        double routeCostSeconds = LycheeWeatherFreshnessService.routeCostMultiplier(gameContext, edge.getRouteType());
        return Math.max(1, (int) Math.ceil(edge.getDistance() * routeCostSeconds * 1000.0D));
    }

    int forcedPassTotalRound(GameContext gameContext, LycheeTeamState state, String targetNodeId,
                             int timeTaxRound, int round) {
        Optional<GameMapEdge> edgeOpt = findEdge(getStartMap(gameContext), state.getCurrentNodeId(), targetNodeId);
        int routeRound = edgeOpt
                .map(edge -> (int) Math.ceil(travelCostMs(gameContext, edge)
                        / (double) tickProgressMs(gameContext, state, edge, round)))
                .orElse(0);
        return Math.max(1, routeRound + Math.max(0, timeTaxRound));
    }

    void startForcedPassProcess(GameContext gameContext, LycheeTeamState state, String targetNodeId,
                                int timeTaxRound, int totalRound, int round, LycheeRoundEvents roundEvents) {
        configureForcedPassSegments(state, timeTaxRound, totalRound);
        lockForcedPassBlockers(gameContext, state, targetNodeId);
        startProcess(gameContext, state, "FORCED_PASS", targetNodeId, totalRound, round, roundEvents);
    }

    void queueForcedPassProcess(LycheeTeamState state, String targetNodeId, int timeTaxRound,
                                int totalRound, int round) {
        configureForcedPassSegments(state, timeTaxRound, totalRound);
        queueProcess(state, "FORCED_PASS", targetNodeId, totalRound, round);
    }

    void queueForcedPassProcess(LycheeTeamState state, String targetNodeId, int timeTaxRound,
                                int totalRound, int round, LycheeContestState contest) {
        configureForcedPassSegments(state, timeTaxRound, totalRound);
        lockForcedPassBlockers(state, contest);
        queueProcess(state, "FORCED_PASS", targetNodeId, totalRound, round);
    }

    private void configureForcedPassSegments(LycheeTeamState state, int timeTaxRound, int totalRound) {
        if (state == null) {
            return;
        }
        int safeTaxRound = Math.max(0, timeTaxRound);
        int safeTotalRound = Math.max(1, totalRound);
        state.setForcedPassTimeTaxRound(safeTaxRound);
        state.setForcedPassRouteRound(Math.max(0, safeTotalRound - safeTaxRound));
    }

    private void clearForcedPassSegments(LycheeTeamState state) {
        if (state == null) {
            return;
        }
        state.setForcedPassTimeTaxRound(0);
        state.setForcedPassRouteRound(0);
        clearForcedPassBlockers(state);
    }

    private void lockForcedPassBlockers(GameContext gameContext, LycheeTeamState state, String targetNodeId) {
        if (state == null) {
            return;
        }
        clearForcedPassBlockers(state);
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            return;
        }
        LycheeGuardState guard = nodeState.getGuard();
        String teamId = state.getCamp() == null ? null : state.getCamp().name();
        if (guard != null && guard.isActive() && !Objects.equals(guard.getOwnerTeamId(), teamId)) {
            state.setForcedPassLockedGuardOwnerTeamId(guard.getOwnerTeamId());
            state.setForcedPassLockedGuardCompleteRound(guard.getCompleteRound());
            state.setForcedPassLockedGuardTaxRound(guardService.activeForcedPassGuardTax(gameContext, state, nodeState));
        }
        if (nodeState.isHasObstacle()) {
            state.setForcedPassLockedObstacle(true);
            state.setForcedPassLockedObstacleType(nodeState.getObstacleType());
            state.setForcedPassLockedObstacleTaxRound(guardService.forcedPassObstacleTax(gameContext, nodeState));
        }
    }

    private void lockForcedPassBlockers(LycheeTeamState state, LycheeContestState contest) {
        if (state == null) {
            return;
        }
        clearForcedPassBlockers(state);
        if (contest == null) {
            return;
        }
        state.setForcedPassLockedGuardOwnerTeamId(contest.getInitialGuardOwnerTeamId());
        state.setForcedPassLockedGuardCompleteRound(contest.getInitialGuardCompleteRound());
        state.setForcedPassLockedGuardTaxRound(contest.getInitialGuardTaxRound());
        state.setForcedPassLockedObstacle(contest.isInitialObstacle());
        state.setForcedPassLockedObstacleType(contest.getInitialObstacleType());
        state.setForcedPassLockedObstacleTaxRound(contest.getInitialObstacleTaxRound());
    }

    private void clearForcedPassBlockers(LycheeTeamState state) {
        state.setForcedPassLockedGuardOwnerTeamId(null);
        state.setForcedPassLockedGuardCompleteRound(0);
        state.setForcedPassLockedGuardTaxRound(0);
        state.setForcedPassLockedObstacle(false);
        state.setForcedPassLockedObstacleType(null);
        state.setForcedPassLockedObstacleTaxRound(0);
    }

    /**
     * 记录清障残留收益归属。
     * 清障方在持续期内免税，非清障方通过该节点时会额外支付配置的通行回合数。
     */
    void markObstacleResidue(GameContext gameContext, LycheeNodeState nodeState, LycheeTeamState clearer, int round) {
        if (nodeState == null || clearer == null) {
            return;
        }
        LycheeRuleSet.ObstacleRules obstacles = ruleSet(gameContext).getObstacles();
        int taxRound = Math.max(0, obstacles.getResidualPassTaxRound());
        int durationRound = Math.max(0, obstacles.getResidualPassTaxDurationRound());
        if (taxRound <= 0 || durationRound <= 0) {
            clearObstacleResidue(nodeState);
            return;
        }
        nodeState.setResidualPassTaxOwnerPlayerId(clearer.getPlayerId());
        nodeState.setResidualPassTaxOwnerTeamId(clearer.getCamp() == null ? null : clearer.getCamp().name());
        nodeState.setResidualPassTaxClearRound(round);
        nodeState.setResidualPassTaxUntilRound(round + durationRound);
        nodeState.setResidualPassTaxRound(taxRound);
        nodeState.setObstacleResidue(obstacleResidueView(nodeState, round));
    }

    /** 清理节点残留税状态，通常用于配置关闭残留税时兜底。 */
    private void clearObstacleResidue(LycheeNodeState nodeState) {
        nodeState.setResidualPassTaxOwnerPlayerId(0);
        nodeState.setResidualPassTaxOwnerTeamId(null);
        nodeState.setResidualPassTaxClearRound(0);
        nodeState.setResidualPassTaxUntilRound(0);
        nodeState.setResidualPassTaxRound(0);
        nodeState.setObstacleResidue(null);
    }

    /** 计算当前玩家通过目标节点时是否需要支付清障残留通行税。 */
    private int residualPassTaxRound(LycheeNodeState nodeState, LycheeTeamState state, int round) {
        if (nodeState == null || state == null || nodeState.getResidualPassTaxRound() <= 0) {
            return 0;
        }
        if (round > nodeState.getResidualPassTaxUntilRound()) {
            return 0;
        }
        if (nodeState.getResidualPassTaxOwnerPlayerId() == state.getPlayerId()) {
            return 0;
        }
        String campName = state.getCamp() == null ? null : state.getCamp().name();
        if (Objects.equals(nodeState.getResidualPassTaxOwnerTeamId(), campName)) {
            return 0;
        }
        return nodeState.getResidualPassTaxRound();
    }

    /** 生成清障残留视图，客户端据此判断近期通过成本。 */
    public static Map<String, Object> obstacleResidueView(LycheeNodeState nodeState, int round) {
        if (nodeState == null || nodeState.getResidualPassTaxRound() <= 0
                || round > nodeState.getResidualPassTaxUntilRound()) {
            return null;
        }
        Map<String, Object> residue = new LinkedHashMap<>();
        residue.put("clearedByPlayerId", nodeState.getResidualPassTaxOwnerPlayerId());
        residue.put("clearedByTeamId", nodeState.getResidualPassTaxOwnerTeamId());
        residue.put("clearRound", nodeState.getResidualPassTaxClearRound());
        residue.put("untilRound", nodeState.getResidualPassTaxUntilRound());
        residue.put("remainRound", Math.max(0, nodeState.getResidualPassTaxUntilRound() - round));
        residue.put("taxRound", nodeState.getResidualPassTaxRound());
        return residue;
    }

    /** 计算当前 Tick 推进毫秒数。 */
    private int tickProgressMs(GameContext gameContext, LycheeTeamState state, GameMapEdge edge, int round) {
        int progress = 1000;
        for (LycheeBuffState buff : state.getBuffs()) {
            if ("RUSH_SPEED".equals(buff.getType())) {
                progress = Math.max(progress, 1300);
            } else if ("FAST_HORSE".equals(buff.getType())) {
                progress = Math.max(progress, 1200);
            } else if ("SHORT_HORSE".equals(buff.getType())) {
                progress = Math.max(progress, 1150);
            }
        }
        double weatherMultiplier = weatherFreshnessService.weatherMoveMultiplier(gameContext, state, edge, round);
        return Math.max(1, (int) Math.floor(progress / Math.max(1.0D, weatherMultiplier)));
    }

    /** 残留通行税属于路线后的固定额外时间，不受快马、急策或天气速度倍率影响。 */
    private int movementProgressMs(GameContext gameContext, LycheeTeamState state, GameMapEdge edge, int round) {
        int routeTravelMs = travelCostMs(gameContext, edge);
        int currentProgressMs = Math.max(0, state.getEdgeProgressMs());
        if (currentProgressMs >= routeTravelMs) {
            return 1000;
        }
        int routeRemainingMs = Math.max(0, routeTravelMs - currentProgressMs);
        return Math.min(routeRemainingMs, tickProgressMs(gameContext, state, edge, round));
    }

    /** 处理路线进度千分比逻辑。 */
    private int edgeProgressPermille(LycheeTeamState state) {
        if (state.getEdgeTotalMs() <= 0) {
            return 0;
        }
        return Math.min(1000, (int) Math.floor(state.getEdgeProgressMs() * 1000.0D / state.getEdgeTotalMs()));
    }

    /** 记录主车队本回合实际走过的路线，用于赛后分析路线是否失衡。 */
    private void recordRouteProgress(LycheeTeamState state, String routeType) {
        String routeKey = routeStatKey(routeType);
        if (state == null || routeKey == null) {
            return;
        }
        if (state.getLastRouteStatType() != null && !Objects.equals(state.getLastRouteStatType(), routeKey)) {
            state.setRouteSwitchCount(state.getRouteSwitchCount() + 1);
        }
        state.setLastRouteStatType(routeKey);
        addCounter(state.getRouteRounds(), routeKey, 1);
    }

    /** 将地图路线类型归并为赛后统计使用的四类路线。 */
    public static String routeStatKey(String routeType) {
        if (routeType == null) {
            return null;
        }
        String normalized = routeType.trim().toUpperCase(java.util.Locale.ROOT);
        if (normalized.isEmpty()) {
            return null;
        }
        if ("ROAD".equals(normalized) || "WATER".equals(normalized)
                || "MOUNTAIN".equals(normalized) || "BRANCH".equals(normalized)) {
            return normalized;
        }
        return "BRANCH";
    }

    /** 累加统计计数。 */
    public static void addCounter(Map<String, Integer> counters, String key, int amount) {
        if (counters == null || key == null || amount == 0) {
            return;
        }
        counters.put(key, counters.getOrDefault(key, 0) + amount);
    }

    /** 返回队伍本局最主要的策略路线：优先看任务收益，再看资源收益，最后看移动回合数。 */
    public static String mainRoute(LycheeTeamState state) {
        if (state == null) {
            return "";
        }
        String taskRoute = maxPositiveRoute(state.getRouteTaskScore());
        if (!taskRoute.isEmpty()) {
            return taskRoute;
        }
        String resourceRoute = maxPositiveRoute(state.getRouteResourceCount());
        if (!resourceRoute.isEmpty()) {
            return resourceRoute;
        }
        return maxPositiveRoute(state.getRouteRounds());
    }

    /** 从路线统计表中选择数值最高的有效路线。 */
    private static String maxPositiveRoute(Map<String, Integer> routeValues) {
        if (routeValues == null || routeValues.isEmpty()) {
            return "";
        }
        return routeValues.entrySet()
                .stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() > 0)
                .max(Comparator.comparingInt(Map.Entry::getValue))
                .map(Map.Entry::getKey)
                .orElse("");
    }

    /** 返回指定路线的移动回合数。 */
    public static int routeRound(LycheeTeamState state, String routeKey) {
        if (state == null || routeKey == null) {
            return 0;
        }
        return state.getRouteRounds().getOrDefault(routeKey, 0);
    }

    /** 将路线统计转成 CSV 友好的紧凑文本。 */
    public static String routeStatsText(Map<String, Integer> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        return values.entrySet()
                .stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() != 0)
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .collect(Collectors.joining("|"));
    }

    /** 按地图配置的路线任务桶推断节点所属路线。 */
    private String routeBucketForNode(GameContext gameContext, String nodeId) {
        if (nodeId == null) {
            return null;
        }
        Map<String, List<String>> buckets = ruleSet(gameContext).getTasks().getRouteTaskBuckets();
        if (buckets == null || buckets.isEmpty()) {
            return null;
        }
        return buckets.entrySet()
                .stream()
                .filter(entry -> entry.getValue() != null && entry.getValue().contains(nodeId))
                .map(entry -> routeStatKey(entry.getKey()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    /**
     * 发起资源领取流程，先校验节点与库存，再根据资源类型计算读条时间并进入主流程。
     */
    private void claimResource(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                               LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        String resourceType = action == null ? null : action.getResourceType();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            addActionRejectedEvent(roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || resourceType == null
                || resourceType.trim().isEmpty()) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        if (objectProcessLockService.rejectIfResourceObjectBusy(gameContext, state, targetNodeId, resourceType,
                round, roundEvents, this)) {
            return;
        }
        if (nodeState.getResourceStock().getOrDefault(resourceType, 0) <= 0) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        state.setProcessResourceType(resourceType);
        startProcess(gameContext, state, "CLAIM_RESOURCE", targetNodeId,
                claimResourceRound(gameContext, state, targetNodeId, resourceType, round, roundEvents),
                round, roundEvents);
    }

    /** 领取资源回合。 */
    int claimResourceRound(GameContext gameContext, LycheeTeamState state, String nodeId, String resourceType,
                           int round, LycheeRoundEvents roundEvents) {
        int baseRound = ruleSet(gameContext).getResources()
                .stream()
                .filter(resource -> Objects.equals(resource.getNodeId(), nodeId))
                .filter(resource -> Objects.equals(resource.getResourceType(), resourceType))
                .findFirst()
                .map(LycheeRuleSet.ResourceStock::getClaimRound)
                .orElse(ruleSet(gameContext).getProcess().getClaimResourceRound());
        return applyScoutMarkerToProcess(gameContext, state, nodeId, "CLAIM_RESOURCE", baseRound, round, roundEvents);
    }

    void queueResourceClaimAfterWindow(GameContext gameContext, LycheeTeamState state, String targetNodeId,
                                       String resourceType, int round, LycheeRoundEvents roundEvents) {
        if (state == null) {
            return;
        }
        state.setProcessResourceType(resourceType);
        queueProcess(state, "CLAIM_RESOURCE", targetNodeId,
                claimResourceRound(gameContext, state, targetNodeId, resourceType, round, roundEvents), round);
    }

    boolean queueClearObstacleAfterWindow(GameContext gameContext, LycheeTeamState state, String targetNodeId,
                                          int round, LycheeRoundEvents roundEvents) {
        if (state == null) {
            return false;
        }
        LycheeNodeState target = matchState(gameContext).getNodes().get(targetNodeId);
        if (target == null) {
            addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return false;
        }
        if (!target.isHasObstacle()) {
            addActionRejectedEvent(roundEvents, round, state, "OBSTACLE_NOT_FOUND");
            return false;
        }
        int cost = Math.max(0, ruleSet(gameContext).getObstacles().getMainClearGoodFruitCost());
        if (state.getGoodFruit() < cost) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return false;
        }
        state.setFrozenGoodFruit(state.getFrozenGoodFruit() + cost);
        queueProcess(state, "CLEAR_OBSTACLE", targetNodeId,
                ruleSet(gameContext).getObstacles().getMainClearRound(), round);
        return true;
    }

    /**
     * 处理手牌资源使用：扣除库存，触发鲜度、位移、侦察等特效并同步事件。
     */
    private boolean useResource(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                                LycheeRoundEvents roundEvents) {
        String resourceType = action == null ? null : action.getResourceType();
        if (resourceType == null || state.getResources().getOrDefault(resourceType, 0) <= 0) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return false;
        }
        LycheeRuleSet.ResourceEffect effect = ruleSet(gameContext).getResourceEffects().get(resourceType);
        if (effect != null && "FRESHNESS_ADD".equals(effect.getEffectType())) {
            if (state.getFreshness() <= 0.0D) {
                addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_USABLE");
                return false;
            }
            LycheeResourceService.decrementResource(state.getResources(), resourceType, 1);
            double before = state.getFreshness();
            state.setFreshness(Math.min(100.0D, state.getFreshness() + effect.getFreshnessAdd()));
            addEvent(roundEvents, round, "RESOURCE_USE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType)
                    .put("before", before)
                    .put("after", state.getFreshness());
            return false;
        }
        if (effect != null && "MOVE_BUFF".equals(effect.getEffectType())) {
            if (state.getBuffs().stream().anyMatch(buff -> "RUSH_SPEED".equals(buff.getType()))) {
                addActionRejectedEvent(roundEvents, round, state, "HORSE_BUFF_CONFLICT");
                return false;
            }
            LycheeResourceService.decrementResource(state.getResources(), resourceType, 1);
            LycheeBuffState previous = weatherFreshnessService.currentHorseBuff(state);
            if (previous != null) {
                state.getBuffs().remove(previous);
            }
            state.getBuffs().add(LycheeBuffState.moveBuff(resourceType, effect.getDurationRound(), effect.getMoveMultiplier()));
            LycheeReplayEvent event = addEvent(roundEvents, round, previous == null ? "RESOURCE_USE" : "BUFF_OVERWRITE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType);
            if (previous != null) {
                event.put("oldBuff", previous.getType())
                        .put("oldRemainRound", previous.getRemainingRound())
                        .put("newBuff", resourceType)
                        .put("newDurationRound", effect.getDurationRound());
            }
            return true;
        }
        if (effect != null && "REVEAL_NODE".equals(effect.getEffectType())) {
            String targetNodeId = action == null ? null : action.getTargetNodeId();
            if (targetNodeId == null || !matchState(gameContext).getNodes().containsKey(targetNodeId)) {
                addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
                return false;
            }
            int maxTargetDistance = effect.getMaxTargetDistance();
            if (maxTargetDistance >= 0
                    && shortestRouteDistance(getStartMap(gameContext), state.getCurrentNodeId(), targetNodeId)
                    > maxTargetDistance) {
                addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_REACHABLE");
                return false;
            }
            LycheeResourceService.decrementResource(state.getResources(), resourceType, 1);
            addScoutMarker(gameContext, state, targetNodeId, round, roundEvents);
            addEvent(roundEvents, round, "RESOURCE_USE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType)
                    .put("effect", "REVEAL_NODE")
                    .put("targetNodeId", targetNodeId);
            return false;
        }
        if (effect != null && "DOCK_MARKER".equals(effect.getEffectType())) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_USABLE");
            return false;
        }
        if (effect != null && "NO_OP".equals(effect.getEffectType())) {
            // 情报等占位资源先保留库存，只把“已接受但无主动效果”暴露给 replay/demo。
            addEvent(roundEvents, round, "RESOURCE_USE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType)
                    .put("effect", "NO_OP");
            return false;
        }
        LycheeResourceService.decrementResource(state.getResources(), resourceType, 1);
        addEvent(roundEvents, round, "RESOURCE_USE")
                .put("playerId", state.getPlayerId())
                .put("resourceType", resourceType)
                .put("effect", "NO_OP");
        return false;
    }

    /** 更新宫宴冲刺阶段状态。 */
    private void updateRushPhase(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeMatchState matchState = matchState(gameContext);
        if (matchState.isRushActive() || !rushTriggerConditionMet(gameContext, round)) {
            return;
        }
        matchState.setRushActive(true);
        matchState.setRushTriggerRound(round);
        addEvent(roundEvents, round, "RUSH_START")
                .put("triggerRound", round);
    }

    /**
     * 发起清障读条：检查动作用途、是否在允许动作范围、目标障碍是否存在。
     */
    private void clearObstacle(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                               LycheeRoundEvents roundEvents) {
        // 主车队 CLEAR 是否可用由 obstacles.clearActions 控制，目标限定为当前或相邻节点。
        if (!ruleSet(gameContext).getObstacles().getClearActions().contains(ActionType.CLEAR.name())) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return;
        }
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        LycheeNodeState target = matchState(gameContext).getNodes().get(targetNodeId);
        if (target == null) {
            addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        if (!Objects.equals(state.getCurrentNodeId(), targetNodeId)
                && !findEdge(getStartMap(gameContext), state.getCurrentNodeId(), targetNodeId).isPresent()) {
            addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_REACHABLE");
            return;
        }
        if (!target.isHasObstacle()) {
            addActionRejectedEvent(roundEvents, round, state, "OBSTACLE_NOT_FOUND");
            return;
        }
        int cost = Math.max(0, ruleSet(gameContext).getObstacles().getMainClearGoodFruitCost());
        if (state.getGoodFruit() < cost) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        // 成本先冻结，读条完成再真正扣除；若鲜度清算吃掉冻结成本，会触发 COST_BANKRUPT。
        state.setFrozenGoodFruit(state.getFrozenGoodFruit() + cost);
        startProcess(gameContext, state, "CLEAR_OBSTACLE", targetNodeId,
                ruleSet(gameContext).getObstacles().getMainClearRound(), round, roundEvents);
    }

    /**
     * 发起节点加工：PROCESS/DOCK 两种动作共用入口，校验合法性后统一建立读条。
     */
    private void processNode(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                             LycheeRoundEvents roundEvents) {
        String targetNodeId = processTargetNodeId(gameContext, state, action);
        if (targetNodeId == null) {
            addActionRejectedEvent(roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        String processType = nodeState.getProcessType();
        if (processType == null || processType.trim().isEmpty()) {
            addActionRejectedEvent(roundEvents, round, state, "PROCESS_NOT_AVAILABLE");
            return;
        }
        if (action != null && action.getAction() != null && action.getAction().isDockAction()
                && !"BOARD".equals(processType)) {
            addActionRejectedEvent(roundEvents, round, state, "PROCESS_NOT_AVAILABLE");
            return;
        }
        // 宫门验核有已验核状态和急令减时，必须走 VERIFY_GATE 专用动作。
        if ("VERIFY".equals(processType)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return;
        }
        int totalRound = processRound(gameContext, state, targetNodeId, processType,
                nodeState.getProcessRound(), round, roundEvents);
        startProcess(gameContext, state, processType, targetNodeId, totalRound, round, roundEvents);
    }

    /**
     * 仅 PROCESS、dock 被视为“加工类”动作。
     */
    private boolean isProcessAction(ActionType actionType) {
        return actionType != null && actionType.isProcessAction();
    }

    /**
     * 解析并标准化加工动作的目标节点，默认当前点；跨点目标视为非法。
     */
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

    /**
     * 使用急策（冲刺/护路）：
     * 校验触发窗口、次数限制、可兼容冲突和成本后，给玩家增加Buff。
     */
    private boolean useRushTactic(GameContext gameContext, LycheeTeamState state, ActionType actionType, int round,
                                  LycheeRoundEvents roundEvents) {
        if (!isRushPhase(gameContext, round)
                || state.getRushTacticUsedCount() >= maxRushTactics(gameContext)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return false;
        }
        LycheeRuleSet.RushTacticRule tactic = ruleSet(gameContext).getRush().getTactics().get(actionType.name());
        if (tactic == null) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return false;
        }
        if (tactic.getMoveMultiplier() < 1.0D && weatherFreshnessService.hasHorseBuff(state)) {
            addActionRejectedEvent(roundEvents, round, state, "HORSE_BUFF_CONFLICT");
            return false;
        }
        if (state.getGoodFruit() < tactic.getGoodFruitCost()) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return false;
        }
        state.setGoodFruit(state.getGoodFruit() - tactic.getGoodFruitCost());
        state.setRushTacticUsed(true);
        state.setRushTacticUsedCount(state.getRushTacticUsedCount() + 1);
        LycheeBuffState buff = new LycheeBuffState();
        buff.setType(actionType.name());
        buff.setRemainingRound(tactic.getDurationRound());
        buff.setMoveMultiplier(tactic.getMoveMultiplier());
        buff.setFreshnessMultiplier(tactic.getFreshnessMultiplier());
        state.getBuffs().add(buff);
        state.setState("WAITING");
        addEvent(roundEvents, round, "RUSH_TACTIC_USE")
                .put("playerId", state.getPlayerId())
                .put("rushTactic", actionType.name())
                .put("durationRound", tactic.getDurationRound());
        return true;
    }

    /**
     * 断令动作当前未开放，直接记为非法动作并处罚。
     */
    private void useBreakOrder(GameContext gameContext, LycheeTeamState state, int round,
                               LycheeRoundEvents roundEvents) {
        addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
    }

    /** 处理宫宴冲刺最大战术次数逻辑。 */
    private int maxRushTactics(GameContext gameContext) {
        return Math.max(1, ruleSet(gameContext).getRush().getMaxTacticsPerTeam());
    }

    private LycheeRuleSet.RushTacticRule breakOrderRule(GameContext gameContext) {
        return ruleSet(gameContext).getRush().getTactics().get(ActionType.BREAK_ORDER.name());
    }

    /** 判断动作是否可以绑定破令。 */
    private boolean canBindBreakOrder(GameContext gameContext, ActionType actionType) {
        if (actionType == ActionType.WINDOW_CARD) {
            return false;
        }
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        return tactic != null
                && tactic.getBindActions().contains(actionType.name());
    }

    LycheeRuleSet.RushTacticRule consumeBreakOrder(GameContext gameContext, LycheeTeamState state,
                                                    RoleAction action, ActionType actionType, int round,
                                                    LycheeRoundEvents roundEvents) {
        if (action == null || !"BREAK_ORDER".equals(action.getRushTactic())) {
            return null;
        }
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        if (!isRushPhase(gameContext, round)
                || state.getRushTacticUsedCount() >= maxRushTactics(gameContext)
                || !canBindBreakOrder(gameContext, actionType)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RUSH_TACTIC_INVALID_BINDING");
            return null;
        }
        String costType = payBreakOrderCost(gameContext, state, tactic, round, roundEvents);
        if (costType == null) {
            return null;
        }
        state.setRushTacticUsed(true);
        state.setRushTacticUsedCount(state.getRushTacticUsedCount() + 1);
        state.setBreakOrderReady(false);
        addEvent(roundEvents, round, "BREAK_ORDER_BIND")
                .put("playerId", state.getPlayerId())
                .put("bindAction", actionType.name())
                .put("costType", costType);
        return tactic;
    }

    boolean rejectIfBreakOrderUnavailableAfterDeclaredCost(GameContext gameContext, LycheeTeamState state,
                                                           RoleAction action, ActionType actionType,
                                                           int declaredGoodFruit, int declaredBadFruit,
                                                           int round, LycheeRoundEvents roundEvents) {
        if (action == null || !"BREAK_ORDER".equals(action.getRushTactic())) {
            return false;
        }
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        if (!isRushPhase(gameContext, round)
                || state.getRushTacticUsedCount() >= maxRushTactics(gameContext)
                || !canBindBreakOrder(gameContext, actionType)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RUSH_TACTIC_INVALID_BINDING");
            return true;
        }
        int remainingGood = state.getGoodFruit() - Math.max(0, declaredGoodFruit);
        int remainingBad = state.getBadFruit() - Math.max(0, declaredBadFruit);
        if (breakOrderCostType(remainingGood, remainingBad, tactic) == null) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return true;
        }
        return false;
    }

    String reserveBreakOrderForWindow(GameContext gameContext, LycheeTeamState state,
                                      RoleAction action, ActionType actionType, int round,
                                      LycheeRoundEvents roundEvents) {
        if (state == null || action == null || !"BREAK_ORDER".equals(action.getRushTactic())) {
            return null;
        }
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        if (!isRushPhase(gameContext, round)
                || state.getRushTacticUsedCount() >= maxRushTactics(gameContext)
                || !canBindBreakOrder(gameContext, actionType)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RUSH_TACTIC_INVALID_BINDING");
            return null;
        }
        String costType = breakOrderCostType(state.getGoodFruit(), state.getBadFruit(), tactic);
        if (costType == null) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return null;
        }
        if ("GOOD_FRUIT".equals(costType)) {
            state.setFrozenGoodFruit(state.getFrozenGoodFruit() + Math.max(0, tactic.getGoodFruitCost()));
        }
        return costType;
    }

    LycheeRuleSet.RushTacticRule consumeReservedBreakOrder(GameContext gameContext, LycheeTeamState state,
                                                           ActionType actionType, String costType, int round,
                                                           LycheeRoundEvents roundEvents) {
        if (state == null || costType == null) {
            return null;
        }
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        if (tactic == null || state.getRushTacticUsedCount() >= maxRushTactics(gameContext)
                || !canBindBreakOrder(gameContext, actionType)) {
            releaseReservedBreakOrder(gameContext, state, costType);
            return null;
        }
        if (!payBreakOrderCostType(state, tactic, costType)) {
            releaseReservedBreakOrder(gameContext, state, costType);
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return null;
        }
        state.setRushTacticUsed(true);
        state.setRushTacticUsedCount(state.getRushTacticUsedCount() + 1);
        state.setBreakOrderReady(false);
        addEvent(roundEvents, round, "BREAK_ORDER_BIND")
                .put("playerId", state.getPlayerId())
                .put("bindAction", actionType.name())
                .put("costType", costType);
        return tactic;
    }

    void releaseReservedBreakOrder(GameContext gameContext, LycheeTeamState state, String costType) {
        if (state == null || costType == null || !"GOOD_FRUIT".equals(costType)) {
            return;
        }
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        int goodFruitCost = tactic == null ? 0 : Math.max(0, tactic.getGoodFruitCost());
        state.setFrozenGoodFruit(Math.max(0, state.getFrozenGoodFruit() - goodFruitCost));
    }

    /** 扣除破令消耗。 */
    private String payBreakOrderCost(GameContext gameContext, LycheeTeamState state,
                                     LycheeRuleSet.RushTacticRule tactic, int round,
                                     LycheeRoundEvents roundEvents) {
        String costType = breakOrderCostType(state.getGoodFruit(), state.getBadFruit(), tactic);
        if (costType != null && payBreakOrderCostType(state, tactic, costType)) {
            return costType;
        }
        addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
        return null;
    }

    private String breakOrderCostType(int goodFruit, int badFruit, LycheeRuleSet.RushTacticRule tactic) {
        if (tactic == null) {
            return null;
        }
        int badFruitCost = Math.max(0, tactic.getBadFruitCost());
        if (badFruitCost > 0 && badFruit >= badFruitCost) {
            return "BAD_FRUIT";
        }
        int goodFruitCost = Math.max(0, tactic.getGoodFruitCost());
        if (goodFruit >= goodFruitCost) {
            return "GOOD_FRUIT";
        }
        return null;
    }

    private boolean payBreakOrderCostType(LycheeTeamState state, LycheeRuleSet.RushTacticRule tactic,
                                          String costType) {
        if ("BAD_FRUIT".equals(costType)) {
            int badFruitCost = Math.max(0, tactic.getBadFruitCost());
            if (state.getBadFruit() < badFruitCost) {
                return false;
            }
            state.setBadFruit(state.getBadFruit() - badFruitCost);
            return true;
        }
        if ("GOOD_FRUIT".equals(costType)) {
            int goodFruitCost = Math.max(0, tactic.getGoodFruitCost());
            if (state.getGoodFruit() < goodFruitCost) {
                return false;
            }
            state.setGoodFruit(state.getGoodFruit() - goodFruitCost);
            state.setFrozenGoodFruit(Math.max(0, state.getFrozenGoodFruit() - goodFruitCost));
            return true;
        }
        return false;
    }

    /**
     * 处理所有小队动作：
     * 过滤小队动作列表，检查数量、代价、距离并生成 LycheeSquadOrder。
     */
    private void dispatchSquadActions(GameContext gameContext, Map<Integer, GameActions> actionMap, int round,
                                      LycheeRoundEvents roundEvents) {
        for (GameActions actions : resolveOrderPolicy(gameContext)
                .actionsInResolveOrder(gameContext, actionMap, ResolvePhase.SQUAD_ACTION, round)) {
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (state == null || state.isDelivered() || state.isRetired() || actions.getActions() == null) {
                continue;
            }
            List<RoleAction> squadActions = actions.getActions().stream()
                    .filter(action -> action.getAction() != null && SQUAD_ACTIONS.contains(action.getAction()))
                    .collect(Collectors.toList());
            if (squadActions.isEmpty()) {
                continue;
            }
            if ("RESTING".equals(state.getCurrentProcessType()) && state.getProcessRemainingRound() > 0) {
                addActionRejectedEvent(roundEvents, round, state, "RESTING_ACTION_FORBIDDEN");
                continue;
            }
            if (squadActions.size() > ruleSet(gameContext).getSquad().getMaxActionsPerRound()) {
                addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_CONFLICT");
                continue;
            }
            RoleAction action = squadActions.get(0);
            if (isSafeZoneForbidden(gameContext, state, action.getAction())) {
                addActionRejectedEvent(roundEvents, round, state, "SAFE_ZONE_FORBIDDEN");
                continue;
            }
            // 小分队只在 RUSH 真正触发后禁用；minRound 只是进入触发检测的门槛。
            if (isRushPhase(gameContext, round)) {
                addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
                continue;
            }
            LycheeRuleSet.SquadTacticRule tactic = ruleSet(gameContext).getSquad().getTactics()
                    .get(action.getAction().name());
            if (tactic == null) {
                addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
                continue;
            }
            LycheeNodeState target = matchState(gameContext).getNodes().get(action.getTargetNodeId());
            if (target == null) {
                addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
                continue;
            }
            String targetError = squadDispatchTargetError(gameContext, state, action.getAction().name(), tactic, target);
            if (targetError != null) {
                addActionRejectedEvent(roundEvents, round, state, targetError);
                continue;
            }
            if (state.getSquadAvailable() < tactic.getManpowerCost()) {
                addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
                continue;
            }
            LycheeSquadOrder order = new LycheeSquadOrder();
            LycheeMatchState matchState = matchState(gameContext);
            int sequence = matchState.getSquadOrderSequence() + 1;
            matchState.setSquadOrderSequence(sequence);
            order.setOrderId(String.format("SQ_%03d_%03d", round, sequence));
            order.setActionType(action.getAction().name());
            order.setPlayerId(state.getPlayerId());
            order.setTeamId(state.getCamp().name());
            order.setTargetNodeId(action.getTargetNodeId());
            order.setManpowerCost(tactic.getManpowerCost());
            order.setDispatchRound(round);
            order.setCompleteRound(round + squadDelay(gameContext, state, target, action.getAction(), tactic, round));
            matchState.getSquadOrders().add(order);
            state.setSquadAvailable(state.getSquadAvailable() - tactic.getManpowerCost());
            state.setSquadInFlight(state.getSquadInFlight() + tactic.getManpowerCost());
            addEvent(roundEvents, round, "SQUAD_DISPATCH")
                    .put("orderId", order.getOrderId())
                    .put("playerId", state.getPlayerId())
                    .put("action", order.getActionType())
                    .put("targetNodeId", order.getTargetNodeId())
                    .put("completeRound", order.getCompleteRound());
        }
    }

    /** 校验小分队提交时目标是否满足该战术的当前条件。 */
    private String squadDispatchTargetError(GameContext gameContext, LycheeTeamState state, String actionType,
                                            LycheeRuleSet.SquadTacticRule tactic, LycheeNodeState target) {
        String effectType = squadEffectType(actionType, tactic);
        if ("CLEAR_OBSTACLE".equals(effectType) && !target.isHasObstacle()) {
            return "OBSTACLE_NOT_FOUND";
        }
        if ("GUARD_DEFENSE_DELTA".equals(effectType)) {
            LycheeGuardState guard = target.getGuard();
            boolean ownGuardRequired = tactic.getDefenseDelta() >= 0;
            String teamId = state.getCamp() == null ? null : state.getCamp().name();
            boolean validGuard = guard != null && guard.isActive()
                    && (ownGuardRequired == Objects.equals(guard.getOwnerTeamId(), teamId));
            if (!validGuard) {
                return "TARGET_NOT_FOUND";
            }
        }
        return null;
    }

    /** 处理小分队延迟逻辑。 */
    private int squadDelay(GameContext gameContext, LycheeTeamState state, LycheeNodeState target,
                           ActionType actionType, LycheeRuleSet.SquadTacticRule tactic, int round) {
        LycheeNodeState current = matchState(gameContext).getNodes().get(state.getCurrentNodeId());
        int distance = current == null ? 0 : Math.max(Math.abs(current.getX() - target.getX()),
                Math.abs(current.getY() - target.getY()));
        LycheeRuleSet.SquadRules squadRules = ruleSet(gameContext).getSquad();
        int delay = Math.max(squadRules.getDelayMinRound(),
                (int) Math.ceil(distance / (double) Math.max(1, squadRules.getDelayDivisor())));
        if ("SCOUT".equals(squadEffectType(actionType.name(), tactic))
                && weatherFreshnessService.activeWeatherTypeAtNode(gameContext, "MOUNTAIN_FOG",
                target.getNodeId(), round)) {
            delay += squadRules.getMountainFogScoutExtraRound();
        }
        return Math.min(squadRules.getDelayMaxRound(), delay);
    }

    /**
     * 结算到期的小队订单：
     * 按全局解析顺序统一处理侦察、清障、守卫变更。
     */
    private void resolveSquadOrders(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        List<LycheeSquadOrder> dueOrders = dueSquadOrdersInResolveOrder(gameContext, round);
        Map<String, List<Integer>> conflictPlayersByKey = squadConflictPlayersByKey(gameContext, dueOrders);
        for (LycheeSquadOrder order : dueOrders) {
            boolean applied = resolveSquadOrder(gameContext, order, round, roundEvents);
            recordSquadFairConflictIfNeeded(gameContext, order, round, applied, conflictPlayersByKey);
        }
        matchState(gameContext).getSquadOrders().removeAll(dueOrders);
    }

    /** 按效果类型、目标对象和公平账本顺序排列本回合到期小分队指令。 */
    private List<LycheeSquadOrder> dueSquadOrdersInResolveOrder(GameContext gameContext, int round) {
        List<LycheeSquadOrder> dueOrders = matchState(gameContext).getSquadOrders()
                .stream()
                .filter(order -> order.getCompleteRound() <= round)
                .collect(Collectors.toList());
        Map<String, Map<Integer, Integer>> ranksByObjectKey = squadFairRanksByObjectKey(gameContext, dueOrders, round);
        dueOrders.sort(Comparator
                .comparingInt((LycheeSquadOrder order) -> squadResolveOrder(gameContext, order.getActionType()))
                .thenComparing(order -> Objects.toString(squadFairObjectKey(gameContext, order), ""))
                .thenComparingInt(order -> squadFairRank(gameContext, order, ranksByObjectKey))
                .thenComparingInt(LycheeSquadOrder::getCompleteRound)
                .thenComparing(order -> Objects.toString(order.getOrderId(), "")));
        return dueOrders;
    }

    /** 为同目标、同效果的小分队独占效果生成本轮公平排序名次。 */
    private Map<String, Map<Integer, Integer>> squadFairRanksByObjectKey(GameContext gameContext,
                                                                         List<LycheeSquadOrder> dueOrders,
                                                                         int round) {
        Map<String, List<Integer>> conflictPlayersByKey = squadConflictPlayersByKey(gameContext, dueOrders);
        Map<String, Map<Integer, Integer>> ranksByObjectKey = new LinkedHashMap<>();
        ResolveOrderPolicy policy = resolveOrderPolicy(gameContext);
        for (Map.Entry<String, List<Integer>> entry : conflictPlayersByKey.entrySet()) {
            List<Integer> orderedPlayerIds = policy.playerIdsInFairConflictOrder(
                    gameContext, entry.getValue(), ResolvePhase.SQUAD_ACTION, round, entry.getKey());
            Map<Integer, Integer> ranks = new LinkedHashMap<>();
            for (int index = 0; index < orderedPlayerIds.size(); index++) {
                ranks.put(orderedPlayerIds.get(index), index);
            }
            ranksByObjectKey.put(entry.getKey(), ranks);
        }
        return ranksByObjectKey;
    }

    /** 统计本轮同一小分队对象上发生争用的玩家集合。 */
    private Map<String, List<Integer>> squadConflictPlayersByKey(GameContext gameContext,
                                                                 List<LycheeSquadOrder> dueOrders) {
        Map<String, List<Integer>> playersByObjectKey = new LinkedHashMap<>();
        for (LycheeSquadOrder order : dueOrders) {
            String objectKey = squadFairObjectKey(gameContext, order);
            if (objectKey == null) {
                continue;
            }
            List<Integer> playerIds = playersByObjectKey.computeIfAbsent(objectKey, ignored -> new ArrayList<>());
            if (!playerIds.contains(order.getPlayerId())) {
                playerIds.add(order.getPlayerId());
            }
        }
        playersByObjectKey.entrySet().removeIf(entry -> entry.getValue().size() <= 1);
        return playersByObjectKey;
    }

    /** 查询小分队指令在同对象争用中的公平名次；非争用对象保持靠后稳定顺序。 */
    private int squadFairRank(GameContext gameContext, LycheeSquadOrder order,
                              Map<String, Map<Integer, Integer>> ranksByObjectKey) {
        String objectKey = squadFairObjectKey(gameContext, order);
        if (objectKey == null) {
            return Integer.MAX_VALUE;
        }
        Map<Integer, Integer> ranks = ranksByObjectKey.get(objectKey);
        if (ranks == null) {
            return Integer.MAX_VALUE;
        }
        return ranks.getOrDefault(order.getPlayerId(), Integer.MAX_VALUE);
    }

    /** 处理小分队结算顺序逻辑。 */
    private int squadResolveOrder(GameContext gameContext, String actionType) {
        List<String> order = ruleSet(gameContext).getSquad().getResolveOrder();
        int index = order.indexOf(actionType);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    /** 结算小分队顺序。 */
    private boolean resolveSquadOrder(GameContext gameContext, LycheeSquadOrder order, int round,
                                      LycheeRoundEvents roundEvents) {
        LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, order.getPlayerId()).orElse(null);
        if (state != null) {
            state.setSquadInFlight(Math.max(0, state.getSquadInFlight() - order.getManpowerCost()));
        }
        LycheeNodeState target = matchState(gameContext).getNodes().get(order.getTargetNodeId());
        LycheeRuleSet.SquadTacticRule tactic = ruleSet(gameContext).getSquad().getTactics()
                .get(order.getActionType());
        if (target == null || tactic == null) {
            addEvent(roundEvents, round, "SQUAD_FAILED")
                    .put("orderId", order.getOrderId())
                    .put("action", order.getActionType())
                    .put("targetNodeId", order.getTargetNodeId());
            return false;
        }
        String effectType = squadEffectType(order.getActionType(), tactic);
        if ("GUARD_DEFENSE_DELTA".equals(effectType)) {
            return resolveSquadGuardDelta(gameContext, order, target, tactic, round, roundEvents,
                    tactic.getDefenseDelta() >= 0);
        }
        if ("CLEAR_OBSTACLE".equals(effectType)) {
            if (target.isHasObstacle()) {
                target.setHasObstacle(false);
                target.setObstacleType(null);
                markObstacleResidue(gameContext, target, state, round);
                taskService.failClearObstacleTasksForLostTarget(gameContext, target.getNodeId(), round, roundEvents);
                addEvent(roundEvents, round, "SQUAD_CLEAR")
                        .put("orderId", order.getOrderId())
                        .put("playerId", order.getPlayerId())
                        .put("targetNodeId", order.getTargetNodeId());
                return true;
            } else {
                addEvent(roundEvents, round, "SQUAD_FAILED")
                        .put("orderId", order.getOrderId())
                        .put("action", order.getActionType())
                        .put("targetNodeId", order.getTargetNodeId());
            }
            return false;
        }
        if ("SCOUT".equals(effectType)) {
            if (state != null) {
                addScoutMarker(gameContext, state, order.getTargetNodeId(), round, roundEvents);
            }
            addEvent(roundEvents, round, "SQUAD_SCOUT")
                    .put("orderId", order.getOrderId())
                    .put("playerId", order.getPlayerId())
                    .put("targetNodeId", order.getTargetNodeId())
                    .put("hasObstacle", target.isHasObstacle())
                    .put("resourceStock", target.getResourceStock())
                    .put("guard", target.getGuard());
        }
        return false;
    }

    /** 处理小分队效果类型逻辑。 */
    private String squadEffectType(String actionType, LycheeRuleSet.SquadTacticRule tactic) {
        if (tactic != null && tactic.getEffectType() != null && !tactic.getEffectType().trim().isEmpty()) {
            return tactic.getEffectType();
        }
        if ("SQUAD_CLEAR".equals(actionType)) {
            return "CLEAR_OBSTACLE";
        }
        if ("SQUAD_SCOUT".equals(actionType)) {
            return "SCOUT";
        }
        if ("SQUAD_REINFORCE".equals(actionType) || "SQUAD_WEAKEN".equals(actionType)) {
            return "GUARD_DEFENSE_DELTA";
        }
        return "";
    }

    /** 结算小分队设卡变化值。 */
    private boolean resolveSquadGuardDelta(GameContext gameContext, LycheeSquadOrder order, LycheeNodeState target,
                                           LycheeRuleSet.SquadTacticRule tactic, int round,
                                           LycheeRoundEvents roundEvents, boolean ownGuardRequired) {
        LycheeGuardState guard = target.getGuard();
        boolean validGuard = guard != null && guard.isActive()
                && (ownGuardRequired == Objects.equals(guard.getOwnerTeamId(), order.getTeamId()));
        if (!validGuard) {
            addEvent(roundEvents, round, "SQUAD_FAILED")
                    .put("orderId", order.getOrderId())
                    .put("action", order.getActionType())
                    .put("targetNodeId", order.getTargetNodeId());
            return false;
        }
        int before = guard.getDefense();
        int after = before + tactic.getDefenseDelta();
        if (tactic.getDefenseDelta() > 0) {
            after = Math.min(guardService.maxGuardDefense(gameContext, target.getNodeId()), after);
        }
        guard.setDefense(Math.max(0, after));
        addEvent(roundEvents, round, order.getActionType())
                .put("orderId", order.getOrderId())
                .put("playerId", order.getPlayerId())
                .put("targetNodeId", order.getTargetNodeId())
                .put("before", before)
                .put("after", guard.getDefense());
        return true;
    }

    /** 对同目标小分队独占效果记录真实胜者，用于后续同对象争用拉平节奏。 */
    private void recordSquadFairConflictIfNeeded(GameContext gameContext, LycheeSquadOrder order, int round,
                                                 boolean applied, Map<String, List<Integer>> conflictPlayersByKey) {
        if (!applied || conflictPlayersByKey == null || conflictPlayersByKey.isEmpty()) {
            return;
        }
        String objectKey = squadFairObjectKey(gameContext, order);
        List<Integer> playerIds = conflictPlayersByKey.get(objectKey);
        if (playerIds == null || playerIds.size() <= 1) {
            return;
        }
        resolveOrderPolicy(gameContext).recordFairConflictWinner(
                gameContext, playerIds, ResolvePhase.SQUAD_ACTION, round, objectKey, order.getPlayerId());
    }

    /** 生成小分队独占效果的公平对象 key；侦察等非独占动作不进入账本。 */
    private String squadFairObjectKey(GameContext gameContext, LycheeSquadOrder order) {
        if (order == null || order.getTargetNodeId() == null || order.getTargetNodeId().trim().isEmpty()) {
            return null;
        }
        LycheeRuleSet.SquadTacticRule tactic = ruleSet(gameContext).getSquad().getTactics()
                .get(order.getActionType());
        String effectType = squadEffectType(order.getActionType(), tactic);
        if ("CLEAR_OBSTACLE".equals(effectType)) {
            return "SQUAD:CLEAR_OBSTACLE:" + order.getTargetNodeId();
        }
        if ("GUARD_DEFENSE_DELTA".equals(effectType)) {
            return "SQUAD:GUARD_DEFENSE_DELTA:" + order.getTargetNodeId();
        }
        return null;
    }

    /** 处理处理回合数逻辑。 */
    int processRound(GameContext gameContext, String nodeId, String processType, int fallbackRound) {
        return processRound(gameContext, null, nodeId, processType, fallbackRound, 0, null);
    }

    /** 处理处理回合数逻辑。 */
    int processRound(GameContext gameContext, String nodeId, String processType, int fallbackRound, int round) {
        return processRound(gameContext, null, nodeId, processType, fallbackRound, round, null);
    }

    /** 计算处理回合数，并在有己方探路标记时锁定本次读条减时。 */
    int processRound(GameContext gameContext, LycheeTeamState state, String nodeId, String processType,
                     int fallbackRound, int round, LycheeRoundEvents roundEvents) {
        int baseRound = ruleSet(gameContext).getProcessNodes()
                .stream()
                .filter(rule -> Objects.equals(rule.getNodeId(), nodeId))
                .filter(rule -> processType == null || Objects.equals(rule.getProcessType(), processType))
                .findFirst()
                .map(LycheeRuleSet.ProcessNodeRule::getProcessRound)
                .filter(value -> value > 0)
                .orElse(fallbackRound);
        if (round <= 0 || processType == null) {
            return baseRound;
        }
        int weatherAdd = weatherFreshnessService.processRoundAdd(gameContext, processType, nodeId, round);
        // 处理站点的天气加时来自配置，主要覆盖暴雨下码头/水驿处理 +3 秒。
        int totalRound = Math.max(1, baseRound + weatherAdd);
        return applyScoutMarkerToProcess(gameContext, state, nodeId, processType, totalRound, round, roundEvents);
    }

    /** 为队伍添加目标节点的己方探路标记。 */
    private void addScoutMarker(GameContext gameContext, LycheeTeamState state, String targetNodeId, int round,
                                LycheeRoundEvents roundEvents) {
        if (state == null || targetNodeId == null || targetNodeId.trim().isEmpty()) {
            return;
        }
        LycheeRuleSet.SquadRules squadRules = ruleSet(gameContext).getSquad();
        LycheeScoutMarker marker = new LycheeScoutMarker();
        marker.setNodeId(targetNodeId);
        marker.setExpireRound(round + Math.max(0, squadRules.getScoutMarkerTtlRound()));
        marker.setRemainingTriggers(Math.max(1, squadRules.getScoutMarkerTriggerCount()));
        marker.setProcessReduceRound(Math.max(0, squadRules.getScoutMarkerProcessReduceRound()));
        state.getScoutMarkers().computeIfAbsent(targetNodeId, ignored -> new ArrayList<>()).add(marker);
        state.getScoutedNodeIds().add(targetNodeId);
        addEvent(roundEvents, round, "SCOUT_MARKER_ADD")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", targetNodeId)
                .put("expireRound", marker.getExpireRound())
                .put("remainingTriggers", marker.getRemainingTriggers());
    }

    /** 清理已经自然过期的探路标记。 */
    private void pruneExpiredScoutMarkers(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            for (Map.Entry<String, List<LycheeScoutMarker>> entry : new ArrayList<>(state.getScoutMarkers().entrySet())) {
                String nodeId = entry.getKey();
                if (Objects.equals(nodeId, state.getCurrentScoutMarkerNodeId())) {
                    continue;
                }
                int expiredCount = pruneExpiredMarkers(entry.getValue(), round);
                if (expiredCount <= 0) {
                    continue;
                }
                for (int i = 0; i < expiredCount; i++) {
                    addEvent(roundEvents, round, "SCOUT_MARKER_EXPIRE")
                            .put("playerId", state.getPlayerId())
                            .put("targetNodeId", nodeId);
                }
                removeScoutMarkerNodeIfEmpty(state, nodeId);
            }
        }
    }

    /** 判断探路标记是否已经过期。 */
    private boolean isScoutMarkerExpired(LycheeScoutMarker marker, int round) {
        return marker == null || marker.getRemainingTriggers() <= 0
                || (marker.getExpireRound() > 0 && round > marker.getExpireRound());
    }

    /** 删除队列中当前已过期或无触发次数的标记，返回删除数量。 */
    private int pruneExpiredMarkers(List<LycheeScoutMarker> markers, int round) {
        if (markers == null || markers.isEmpty()) {
            return 0;
        }
        int before = markers.size();
        markers.removeIf(marker -> isScoutMarkerExpired(marker, round));
        return before - markers.size();
    }

    /** 队列为空时同步移除节点索引和兼容视图集合。 */
    private void removeScoutMarkerNodeIfEmpty(LycheeTeamState state, String nodeId) {
        List<LycheeScoutMarker> markers = state.getScoutMarkers().get(nodeId);
        if (markers != null && !markers.isEmpty()) {
            return;
        }
        state.getScoutMarkers().remove(nodeId);
        state.getScoutedNodeIds().remove(nodeId);
    }

    /** 在适用读条开始时锁定探路减时，但不立即消耗触发次数。 */
    private int applyScoutMarkerToProcess(GameContext gameContext, LycheeTeamState state, String nodeId,
                                          String processType, int totalRound, int round,
                                          LycheeRoundEvents roundEvents) {
        if (state == null) {
            return totalRound;
        }
        state.setCurrentScoutMarkerNodeId(null);
        if (nodeId == null || processType == null || round <= 0 || !isScoutMarkerProcessType(gameContext, processType)) {
            return totalRound;
        }
        List<LycheeScoutMarker> markers = state.getScoutMarkers().get(nodeId);
        pruneExpiredMarkers(markers, round);
        removeScoutMarkerNodeIfEmpty(state, nodeId);
        markers = state.getScoutMarkers().get(nodeId);
        if (markers == null || markers.isEmpty()) {
            return totalRound;
        }
        LycheeScoutMarker marker = markers.get(0);
        int reducedRound = Math.max(ruleSet(gameContext).getSquad().getScoutMarkerMinProcessRound(),
                totalRound - marker.getProcessReduceRound());
        if (reducedRound >= totalRound) {
            return totalRound;
        }
        state.setCurrentScoutMarkerNodeId(nodeId);
        if (roundEvents != null) {
            addEvent(roundEvents, round, "SCOUT_MARKER_APPLY")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", nodeId)
                    .put("processType", processType)
                    .put("beforeRound", totalRound)
                    .put("afterRound", reducedRound);
        }
        return reducedRound;
    }

    /** 判断当前处理类型是否允许享受探路减时。 */
    private boolean isScoutMarkerProcessType(GameContext gameContext, String processType) {
        List<String> processTypes = ruleSet(gameContext).getSquad().getScoutMarkerProcessTypes();
        return processTypes != null && processTypes.contains(processType);
    }

    /** 成功完成读条后扣除已经锁定的探路标记触发次数。 */
    void consumeAppliedScoutMarker(GameContext gameContext, LycheeTeamState state, int round,
                                   LycheeRoundEvents roundEvents) {
        String nodeId = state == null ? null : state.getCurrentScoutMarkerNodeId();
        if (nodeId == null) {
            return;
        }
        List<LycheeScoutMarker> markers = state.getScoutMarkers().get(nodeId);
        LycheeScoutMarker marker = markers == null || markers.isEmpty() ? null : markers.get(0);
        if (marker != null) {
            marker.setRemainingTriggers(Math.max(0, marker.getRemainingTriggers() - 1));
            addEvent(roundEvents, round, "SCOUT_MARKER_CONSUME")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", nodeId)
                    .put("remainingTriggers", marker.getRemainingTriggers());
            if (isScoutMarkerExpired(marker, round)) {
                markers.remove(0);
            }
            pruneExpiredMarkers(markers, round);
            removeScoutMarkerNodeIfEmpty(state, nodeId);
        }
        state.setCurrentScoutMarkerNodeId(null);
    }

    /** 读条失败或中断时仅解除本次锁定，不扣除探路标记触发次数。 */
    void clearAppliedScoutMarker(LycheeTeamState state) {
        if (state != null) {
            state.setCurrentScoutMarkerNodeId(null);
        }
    }

    /**
     * 处理主读条进度：
     * 每回合递减剩余轮次，归零时触发不同类型完成回调。
     */
    private void advanceProcess(GameContext gameContext, LycheeTeamState state, int round, LycheeRoundEvents roundEvents) {
        recalculateForcedPassProcess(gameContext, state, round, roundEvents);
        state.setState(processStateName(state.getCurrentProcessType()));
        state.setProcessRemainingRound(Math.max(0, state.getProcessRemainingRound() - 1));
        addEvent(roundEvents, round, "PROCESS_PROGRESS")
                .put("playerId", state.getPlayerId())
                .put("processType", state.getCurrentProcessType())
                .put("targetNodeId", state.getProcessTargetNodeId())
                .put("remainingRound", state.getProcessRemainingRound());
        if (state.getProcessRemainingRound() > 0) {
            return;
        }
        if ("VERIFY_GATE".equals(state.getCurrentProcessType())) {
            state.setVerified(true);
            state.setState("IDLE");
            consumeAppliedScoutMarker(gameContext, state, round, roundEvents);
            addEvent(roundEvents, round, "VERIFY_GATE_COMPLETE")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", state.getCurrentNodeId());
        } else if ("CLAIM_RESOURCE".equals(state.getCurrentProcessType())) {
            completeClaimResource(gameContext, state, round, roundEvents);
        } else if ("SET_GUARD".equals(state.getCurrentProcessType())) {
            guardService.completeSetGuard(gameContext, state, round, roundEvents);
        } else if ("CLAIM_TASK".equals(state.getCurrentProcessType())) {
            taskService.completeClaimTask(gameContext, state, round, roundEvents);
        } else if ("CLEAR_OBSTACLE".equals(state.getCurrentProcessType())) {
            completeClearObstacle(gameContext, state, round, roundEvents);
        } else if ("FORCED_PASS".equals(state.getCurrentProcessType())) {
            String targetNodeId = state.getProcessTargetNodeId();
            state.setCurrentNodeId(targetNodeId);
            state.getProcessedNodeIds().remove(targetNodeId);
            state.setNextNodeId(null);
            state.setRouteEdgeId(null);
            state.setRouteType(null);
            state.setCurrentEdgeCost(0);
            state.setMoveProgressRound(0);
            state.setMoveProgress(0.0D);
            state.setEdgeProgressPermille(0);
            state.setEdgeProgressMs(0);
            state.setEdgeTotalMs(0);
            state.setForcedPassReadyNodeId(null);
            state.setLastForcedPassNodeId(state.getProcessTargetNodeId());
            state.setState("IDLE");
            addEvent(roundEvents, round, "FORCED_PASS_END")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId);
            addEvent(roundEvents, round, "NODE_ENTER")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", targetNodeId);
        } else if ("RESTING".equals(state.getCurrentProcessType())) {
            state.setState("IDLE");
        } else {
            // 配置化站点处理只负责消耗时间；业务奖励由任务/窗口等上层规则触发。
            state.setState("IDLE");
            state.getProcessedNodeIds().add(state.getProcessTargetNodeId());
            consumeAppliedScoutMarker(gameContext, state, round, roundEvents);
            addEvent(roundEvents, round, "PROCESS_COMPLETE")
                    .put("playerId", state.getPlayerId())
                    .put("processType", state.getCurrentProcessType())
                    .put("targetNodeId", state.getProcessTargetNodeId());
        }
        state.setFrozenGoodFruit(0);
        state.setCurrentProcessType(null);
        state.setProcessTargetNodeId(null);
        state.setProcessTotalRound(0);
        state.setProcessStartedRound(0);
        state.setProcessResourceType(null);
        state.setProcessTaskId(null);
        state.setProcessDefense(0);
        state.setCurrentScoutMarkerNodeId(null);
        clearForcedPassSegments(state);
    }

    /** 转换处理类型对应的状态名。 */
    private String processStateName(String processType) {
        if ("VERIFY_GATE".equals(processType)) {
            return "VERIFYING";
        }
        if ("FORCED_PASS".equals(processType)) {
            return "FORCED_PASSING";
        }
        if ("RESTING".equals(processType)) {
            return "RESTING";
        }
        return "PROCESSING";
    }

    /** 完成领取资源。 */
    private void completeClaimResource(GameContext gameContext, LycheeTeamState state, int round,
                                       LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(state.getProcessTargetNodeId());
        String resourceType = state.getProcessResourceType();
        if (nodeState == null || resourceType == null
                || nodeState.getResourceStock().getOrDefault(resourceType, 0) <= 0) {
            addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            state.setState("IDLE");
            clearAppliedScoutMarker(state);
            return;
        }
        LycheeResourceService.decrementResource(nodeState.getResourceStock(), resourceType, 1);
        LycheeResourceService.incrementResource(state.getResources(), resourceType, 1);
        addCounter(state.getRouteResourceCount(), routeBucketForNode(gameContext, state.getProcessTargetNodeId()), 1);
        state.setState("IDLE");
        consumeAppliedScoutMarker(gameContext, state, round, roundEvents);
        addEvent(roundEvents, round, "RESOURCE_CLAIM")
                .put("playerId", state.getPlayerId())
                .put("nodeId", state.getProcessTargetNodeId())
                .put("resourceType", resourceType);
    }

    /** 完成清障障碍。 */
    private void completeClearObstacle(GameContext gameContext, LycheeTeamState state, int round,
                                       LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(state.getProcessTargetNodeId());
        if (nodeState == null) {
            addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            state.setState("IDLE");
            clearAppliedScoutMarker(state);
            return;
        }
        if (!nodeState.isHasObstacle()) {
            addActionRejectedEvent(roundEvents, round, state, "OBSTACLE_NOT_FOUND");
            state.setState("IDLE");
            clearAppliedScoutMarker(state);
            return;
        }
        // 当前每队只有一个主读条，frozenGoodFruit 即为本次 CLEAR 的待支付成本。
        int cost = state.getFrozenGoodFruit();
        state.setGoodFruit(Math.max(0, state.getGoodFruit() - cost));
        nodeState.setHasObstacle(false);
        nodeState.setObstacleType(null);
        markObstacleResidue(gameContext, nodeState, state, round);
        taskService.failClearObstacleTasksForLostTarget(gameContext, nodeState.getNodeId(), round, roundEvents);
        state.setState("IDLE");
        consumeAppliedScoutMarker(gameContext, state, round, roundEvents);
        addEvent(roundEvents, round, "OBSTACLE_CLEAR")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", nodeState.getNodeId())
                .put("action", ActionType.CLEAR.name());
    }

    /**
     * 执行交付动作：
     * 必须在终点且已验宫，成功则标记交付并计算最终得分。
     */
    private void deliver(GameContext gameContext, LycheeTeamState state, int round, LycheeRoundEvents roundEvents) {
        GameMapNode node = findNode(getStartMap(gameContext), state.getCurrentNodeId()).orElse(null);
        if (state.isDelivered()) {
            addActionRejectedEvent(roundEvents, round, state, "ALREADY_DELIVERED");
            return;
        }
        if (node == null || !node.isTerminal()) {
            addActionRejectedEvent(roundEvents, round, state, "DELIVER_NOT_AT_TERMINAL");
            log.warn("交付失败：playerId={} currentNode={}", state.getPlayerId(), state.getCurrentNodeId());
            return;
        }
        if (!state.isVerified()) {
            addActionRejectedEvent(roundEvents, round, state, "DELIVER_NOT_VERIFIED");
            log.warn("交付失败，未完成宫门验核：playerId={} currentNode={}",
                    state.getPlayerId(), state.getCurrentNodeId());
            return;
        }
        if (state.getGoodFruit() <= 0) {
            addActionRejectedEvent(roundEvents, round, state, "DELIVER_REQUIREMENT_NOT_MET");
            return;
        }
        if (state.getFreshness() <= 0.0D) {
            addActionRejectedEvent(roundEvents, round, state, "DELIVER_REQUIREMENT_NOT_MET");
            return;
        }
        state.setDelivered(true);
        state.setState("DELIVERED");
        state.setDeliverRound(round);
        taskService.completeAutoTasks(gameContext, state, state.getCurrentNodeId(), "DELIVER_FRESHNESS_CHECK", round, roundEvents);
        scoringService.calculateScore(gameContext, state, round);
        addEvent(roundEvents, round, "DELIVER_SUCCESS")
                .put("playerId", state.getPlayerId())
                .put("goodFruit", state.getGoodFruit())
                .put("freshness", state.getFreshness())
                .put("score", state.getTotalScore());
        log.info("交付成功：playerId={}, goodFruit={}, freshness={}, score={}",
                state.getPlayerId(), state.getGoodFruit(), state.getFreshness(), state.getTotalScore());
    }

    /** 判断车队是否处于争夺中。 */
    private boolean isContesting(GameContext gameContext, LycheeTeamState state) {
        return matchState(gameContext).getActiveContests().stream()
                .filter(contest -> !contest.isResolved())
                .anyMatch(contest -> isActiveMainContestForPlayer(contest, state.getPlayerId()));
    }

    /** PASS 守方是旁路参与者，不打断主车队状态；其他窗口仍会占用主流程。 */
    private boolean isActiveMainContestForPlayer(LycheeContestState contest, int playerId) {
        boolean participant = contest.getRedPlayerId() == playerId || contest.getBluePlayerId() == playerId;
        if (!participant) {
            return false;
        }
        return !"PASS".equals(contest.getContestType()) || contest.getInitiatorPlayerId() == playerId;
    }

    /**
     * 挑选主动作：
     * 排除窗口卡后若出现多条主动作，判冲突并返回 WAIT。
     */
    private RoleAction mainAction(GameContext gameContext, GameActions gameActions, LycheeTeamState state,
                                  int round, LycheeRoundEvents roundEvents) {
        if (gameActions == null || gameActions.getActions() == null || gameActions.getActions().isEmpty()) {
            return null;
        }
        List<RoleAction> mainActions = gameActions.getActions().stream()
                .filter(action -> action.getAction() == null || MAIN_ACTIONS.contains(action.getAction()))
                .filter(action -> action.getAction() != ActionType.WINDOW_CARD)
                .collect(Collectors.toList());
        if (mainActions.size() > 1) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_CONFLICT");
            return RoleAction.builder().action(ActionType.WAIT).build();
        }
        return mainActions.isEmpty() ? null : mainActions.get(0);
    }

    /**
     * 启动并立即推进一个主流程读条。
     */
    private void recalculateForcedPassProcess(GameContext gameContext, LycheeTeamState state, int round,
                                              LycheeRoundEvents roundEvents) {
        if (!"FORCED_PASS".equals(state.getCurrentProcessType()) || state.getProcessRemainingRound() <= 0) {
            return;
        }
        String targetNodeId = state.getProcessTargetNodeId();
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            return;
        }
        int oldTotalRound = Math.max(1, state.getProcessTotalRound());
        int oldRemainingRound = Math.max(1, state.getProcessRemainingRound());
        int elapsedRound = Math.max(0, oldTotalRound - oldRemainingRound);
        int timeTax = lockedForcedPassTax(state, nodeState);
        int routeRound = Math.max(0, state.getForcedPassRouteRound());
        if (routeRound <= 0) {
            routeRound = Math.max(0, oldTotalRound - Math.max(0, state.getForcedPassTimeTaxRound()));
        }
        int newTotalRound = Math.max(1, routeRound + Math.max(0, timeTax));
        int newRemainingRound = Math.max(1, newTotalRound - elapsedRound);
        configureForcedPassSegments(state, timeTax, newTotalRound);
        if (newTotalRound == oldTotalRound && newRemainingRound == oldRemainingRound) {
            return;
        }
        state.setProcessTotalRound(newTotalRound);
        state.setProcessRemainingRound(newRemainingRound);
        addEvent(roundEvents, round, "FORCED_PASS_RECALCULATE")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", targetNodeId)
                .put("timeTax", timeTax)
                .put("blockType", lockedForcedPassBlockType(state, nodeState))
                .put("oldTotalRound", oldTotalRound)
                .put("newTotalRound", newTotalRound)
                .put("oldRemainingRound", oldRemainingRound)
                .put("newRemainingRound", newRemainingRound);
    }

    private int lockedForcedPassTax(LycheeTeamState state, LycheeNodeState nodeState) {
        int guardTax = lockedGuardStillActive(state, nodeState) ? state.getForcedPassLockedGuardTaxRound() : 0;
        int obstacleTax = lockedObstacleStillActive(state, nodeState) ? state.getForcedPassLockedObstacleTaxRound() : 0;
        return Math.max(Math.max(0, guardTax), Math.max(0, obstacleTax));
    }

    private String lockedForcedPassBlockType(LycheeTeamState state, LycheeNodeState nodeState) {
        int guardTax = lockedGuardStillActive(state, nodeState) ? state.getForcedPassLockedGuardTaxRound() : 0;
        int obstacleTax = lockedObstacleStillActive(state, nodeState) ? state.getForcedPassLockedObstacleTaxRound() : 0;
        if (guardTax <= 0 && obstacleTax <= 0) {
            return "NONE";
        }
        return obstacleTax > 0 && obstacleTax >= guardTax ? "OBSTACLE" : "GUARD";
    }

    private boolean lockedGuardStillActive(LycheeTeamState state, LycheeNodeState nodeState) {
        LycheeGuardState guard = nodeState == null ? null : nodeState.getGuard();
        return state != null
                && state.getForcedPassLockedGuardTaxRound() > 0
                && guard != null
                && guard.isActive()
                && Objects.equals(guard.getOwnerTeamId(), state.getForcedPassLockedGuardOwnerTeamId())
                && guard.getCompleteRound() == state.getForcedPassLockedGuardCompleteRound();
    }

    private boolean lockedObstacleStillActive(LycheeTeamState state, LycheeNodeState nodeState) {
        return state != null
                && state.isForcedPassLockedObstacle()
                && state.getForcedPassLockedObstacleTaxRound() > 0
                && nodeState != null
                && nodeState.isHasObstacle()
                && Objects.equals(nodeState.getObstacleType(), state.getForcedPassLockedObstacleType());
    }

    void startProcess(GameContext gameContext, LycheeTeamState state, String processType,
                      String targetNodeId, int totalRound, int round, LycheeRoundEvents roundEvents) {
        if (!"FORCED_PASS".equals(processType)) {
            clearForcedPassSegments(state);
        }
        int safeTotalRound = Math.max(1, totalRound);
        state.setCurrentProcessType(processType);
        state.setProcessTargetNodeId(targetNodeId);
        state.setProcessTotalRound(safeTotalRound);
        state.setProcessRemainingRound(safeTotalRound);
        state.setProcessStartedRound(round);
        advanceProcess(gameContext, state, round, roundEvents);
    }

    /**
     * 仅将读条参数写入状态，不立即执行进度扣减。
     */
    void queueProcess(LycheeTeamState state, String processType, String targetNodeId, int totalRound) {
        queueProcess(state, processType, targetNodeId, totalRound, 0);
    }

    /** 将读条写入状态，并记录读条来源回合。 */
    void queueProcess(LycheeTeamState state, String processType, String targetNodeId, int totalRound,
                      int startedRound) {
        if (!"FORCED_PASS".equals(processType)) {
            clearForcedPassSegments(state);
        }
        int safeTotalRound = Math.max(1, totalRound);
        state.setCurrentProcessType(processType);
        state.setProcessTargetNodeId(targetNodeId);
        state.setProcessTotalRound(safeTotalRound);
        state.setProcessRemainingRound(safeTotalRound);
        state.setProcessStartedRound(startedRound);
        state.setState(processStateName(processType));
    }

    void cancelProcessForWindow(LycheeTeamState state) {
        if (state == null) {
            return;
        }
        state.setFrozenGoodFruit(0);
        state.setCurrentProcessType(null);
        state.setProcessTargetNodeId(null);
        state.setProcessRemainingRound(0);
        state.setProcessTotalRound(0);
        state.setProcessStartedRound(0);
        state.setProcessResourceType(null);
        state.setProcessTaskId(null);
        state.setProcessDefense(0);
        state.setCurrentScoutMarkerNodeId(null);
        clearForcedPassSegments(state);
        state.setState("CONTESTING");
    }

    /** 同步玩家元数据。 */
    private void syncPlayerMetadata(GameContext gameContext, LycheeTeamState state) {
        gameContext.getBean(GamePlayerMetadata.class, state.getPlayerId()).ifPresent(player -> {
            player.setOnline(state.isOnline());
            player.setSupplies(state.getTotalScore());
            player.setMorale(state.getGoodFruit());
        });
    }

    /** 获取首个动作类型。 */
    private RoleAction firstAction(GameActions gameActions) {
        if (gameActions == null || gameActions.getActions() == null || gameActions.getActions().isEmpty()) {
            return null;
        }
        return gameActions.getActions().get(0);
    }

    /** 添加事件。 */
    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.add(event);
        return event;
    }

    /**
     * 统一收敛非法动作事件记录逻辑并附带罚分统计。
     */
    void addInvalidEvent(GameContext gameContext, LycheeRoundEvents roundEvents, int round,
                         LycheeTeamState state, String errorCode) {
        scoringService.applyIllegalPenalty(gameContext, state);
        addEvent(roundEvents, round, "INVALID_ACTION")
                .put("playerId", state.getPlayerId())
                .put("errorCode", errorCode)
                .put("illegalActionCount", state.getIllegalActionCount())
                .put("penaltyScore", state.getPenaltyScore());
    }

    /**
     * 写入业务拒绝事件，不计入非法动作罚分。
     */
    void addActionRejectedEvent(LycheeRoundEvents roundEvents, int round, LycheeTeamState state,
                                String errorCode, LycheeObjectProcessLock lock) {
        addEvent(roundEvents, round, "ACTION_REJECTED")
                .put("playerId", state.getPlayerId())
                .put("errorCode", errorCode)
                .put("objectKey", lock.getObjectKey())
                .put("ownerPlayerId", lock.getOwnerPlayerId())
                .put("ownerProcessType", lock.getOwnerProcessType())
                .put("targetNodeId", lock.getTargetNodeId())
                .put("resourceType", lock.getResourceType())
                .put("taskId", lock.getTaskId());
    }

    void addActionRejectedEvent(LycheeRoundEvents roundEvents, int round, LycheeTeamState state,
                                String errorCode) {
        addEvent(roundEvents, round, "ACTION_REJECTED")
                .put("playerId", state.getPlayerId())
                .put("errorCode", errorCode);
    }

    /**
     * 皇榜任务启动读条前检查同对象是否已被对手占用。
     */
    boolean rejectIfTaskObjectBusy(GameContext gameContext, LycheeTeamState state, String taskId,
                                   int round, LycheeRoundEvents roundEvents) {
        return objectProcessLockService.rejectIfTaskObjectBusy(gameContext, state, taskId, round, roundEvents, this);
    }

    /** 处理对战状态逻辑。 */
    public static LycheeMatchState matchState(GameContext gameContext) {
        return gameContext.getRequiredBean(LycheeMatchState.class);
    }

    /** 获取当前对战的起始地图。 */
    public static GameStartMap getStartMap(GameContext gameContext) {
        GameMap gameMap = gameContext.getRequiredBean(GameBattlefield.class).getGameMap();
        GameStartMap startMap = gameMap.getGameStartMap();
        if (startMap != null) {
            return startMap;
        }
        throw new GameException("GameStartMap has not be loaded.");
    }

    /** 获取所有玩家车队状态。 */
    public static List<LycheeTeamState> getTeamStates(GameContext gameContext) {
        return resolveOrderPolicy(gameContext).teamsInIdentityOrderForSnapshot(gameContext);
    }

    /** 获取当前对局的公平结算顺序策略；测试上下文未注册时使用默认策略。 */
    static ResolveOrderPolicy resolveOrderPolicy(GameContext gameContext) {
        return gameContext.getBean(ResolveOrderPolicy.class).orElseGet(FairResolveOrderPolicy::new);
    }

    /** 查找开始站点。 */
    public static GameMapNode findStartNode(GameStartMap map) {
        return map.getNodes()
                .stream()
                .filter(GameMapNode::isStart)
                .findFirst()
                .orElseGet(() -> map.getNodes().stream().findFirst()
                        .orElseThrow(() -> new GameException("Map nodes can't be empty.")));
    }

    /** 查找站点。 */
    public static Optional<GameMapNode> findNode(GameStartMap map, String nodeId) {
        return map.getNodes().stream().filter(node -> Objects.equals(node.getNodeId(), nodeId)).findFirst();
    }

    /** 按起止站点查找路线边。 */
    public static Optional<GameMapEdge> findEdge(GameStartMap map, String fromNodeId, String toNodeId) {
        return map.getEdges().stream().filter(edge -> edge.matches(fromNodeId, toNodeId)).findFirst();
    }

    /** 判断当前是否处于宫宴冲刺阶段。 */
    public static boolean isRushPhase(GameContext gameContext, int round) {
        if (gameContext.getBean(LycheeMatchState.class).map(LycheeMatchState::isRushActive).orElse(false)) {
            return true;
        }
        return rushTriggerConditionMet(gameContext, round);
    }

    /** 判断宫宴冲刺触发条件是否满足。 */
    private static boolean rushTriggerConditionMet(GameContext gameContext, int round) {
        LycheeRuleSet.RushTriggerRules trigger = ruleSet(gameContext).getRush().getTrigger();
        if (round >= trigger.getForceRound()) {
            return true;
        }
        if (round < trigger.getMinRound()) {
            return false;
        }
        if (hasVerifiedOrDeliveredTeam(gameContext)) {
            return true;
        }
        if (isDeliveryDeadlineRush(gameContext, round, trigger)) {
            return true;
        }
        return hasTeamReachedRushGateRange(gameContext, trigger);
    }

    /** 判断是否已有车队验果或送达。 */
    private static boolean hasVerifiedOrDeliveredTeam(GameContext gameContext) {
        return getTeamStates(gameContext)
                .stream()
                .anyMatch(state -> state.isVerified() || state.isDelivered());
    }

    /** 判断是否因送达截止压力进入冲刺。 */
    private static boolean isDeliveryDeadlineRush(GameContext gameContext, int round,
                                                  LycheeRuleSet.RushTriggerRules trigger) {
        if (trigger.getRemainingDeliveryRound() <= 0) {
            return false;
        }
        Set<String> excluded = new HashSet<>(trigger.getExcludedTriggerNodeIds());
        List<String> terminalNodeIds = getStartMap(gameContext).getNodes()
                .stream()
                .filter(GameMapNode::isTerminal)
                .map(GameMapNode::getNodeId)
                .collect(Collectors.toList());
        if (terminalNodeIds.isEmpty()) {
            return false;
        }
        int threshold = trigger.getRemainingDeliveryRound();
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            if (state.isDelivered() || state.isRetired() || excluded.contains(state.getCurrentNodeId())) {
                continue;
            }
            // RUSH 的“剩余交付时间”是地图静态最短路估算，不取比赛总倒计时。
            int shortest = terminalNodeIds.stream()
                    .mapToInt(terminalNodeId -> LycheeTaskService.theoreticalArrivalRound(gameContext,
                            state.getCurrentNodeId(), terminalNodeId))
                    .min()
                    .orElse(Integer.MAX_VALUE);
            if (shortest <= threshold) {
                return true;
            }
        }
        return false;
    }

    /** 判断是否有车队进入冲刺宫门范围。 */
    private static boolean hasTeamReachedRushGateRange(GameContext gameContext,
                                                       LycheeRuleSet.RushTriggerRules trigger) {
        GameStartMap map = getStartMap(gameContext);
        if (!findNode(map, trigger.getGateNodeId()).isPresent()) {
            return false;
        }
        Set<String> excluded = new HashSet<>(trigger.getExcludedTriggerNodeIds());
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            if (state.isDelivered() || state.isRetired() || excluded.contains(state.getCurrentNodeId())) {
                continue;
            }
            int routeDistance = shortestRouteDistance(map, state.getCurrentNodeId(), trigger.getGateNodeId());
            if (routeDistance <= trigger.getGateChebyshevDistance()) {
                return true;
            }
        }
        return false;
    }

    /** 计算两个站点之间的最短路线逻辑距离，仅使用 edge.distance，不使用坐标距离。 */
    private static int shortestRouteDistance(GameStartMap map, String fromNodeId, String targetNodeId) {
        if (Objects.equals(fromNodeId, targetNodeId)) {
            return 0;
        }
        if (fromNodeId == null || targetNodeId == null || map == null || map.getEdges() == null) {
            return Integer.MAX_VALUE;
        }
        Map<String, Integer> distance = new LinkedHashMap<>();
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
                String next = nextNodeOnRushEdge(edge, current);
                if (next == null) {
                    continue;
                }
                int candidate = currentDistance + Math.max(0, edge.getDistance());
                if (candidate < distance.getOrDefault(next, Integer.MAX_VALUE)) {
                    distance.put(next, candidate);
                    queue.remove(next);
                    queue.add(next);
                }
            }
        }
        return Integer.MAX_VALUE;
    }

    /** 根据路线边方向找到下一个站点。 */
    private static String nextNodeOnRushEdge(GameMapEdge edge, String currentNodeId) {
        if (edge == null || currentNodeId == null) {
            return null;
        }
        if (Objects.equals(edge.getFromNode(), currentNodeId)) {
            return edge.getToNode();
        }
        if (edge.isBidirectional() && Objects.equals(edge.getToNode(), currentNodeId)) {
            return edge.getFromNode();
        }
        return null;
    }

    /** 转换玩家状态为回放玩家视图。 */
    public static List<ReplayPlayer> toReplayPlayers(GameContext gameContext) {
        Map<Integer, GamePlayerMetadata> metadataMap = new LinkedHashMap<>();
        gameContext.getBeansOfType(GamePlayerMetadata.class).values()
                .forEach(metadata -> metadataMap.put(metadata.getPlayerId(), metadata));
        List<ReplayPlayer> replayPlayers = new ArrayList<>();
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            GamePlayerMetadata metadata = metadataMap.get(state.getPlayerId());
            ReplayPlayer replayPlayer = new ReplayPlayer();
            replayPlayer.setId(state.getPlayerId());
            replayPlayer.setPlayerId(state.getPlayerId());
            replayPlayer.setCamp(state.getCamp().getId());
            replayPlayer.setTeamId(state.getCamp().name());
            replayPlayer.setName(state.getPlayerName());
            replayPlayer.setVersion(metadata == null ? null : metadata.getVersion());
            replayPlayer.setOnline(state.isOnline());
            replayPlayer.setState(state.getState());
            replayPlayer.setCurrentNodeId(state.getCurrentNodeId());
            replayPlayer.setNextNodeId(state.getNextNodeId());
            replayPlayer.setRouteEdgeId(state.getRouteEdgeId());
            replayPlayer.setMoveDirection(moveDirection(state));
            replayPlayer.setEdgeProgressPermille(state.getEdgeProgressPermille());
            replayPlayer.setEdgeProgressMs(state.getEdgeProgressMs());
            replayPlayer.setEdgeTotalMs(state.getEdgeTotalMs());
            replayPlayer.setProgress(state.getMoveProgress());
            replayPlayer.setFreshness(state.getFreshness());
            replayPlayer.setGoodFruit(state.getGoodFruit());
            replayPlayer.setBadFruit(state.getBadFruit());
            replayPlayer.setVerified(state.isVerified());
            replayPlayer.setDelivered(state.isDelivered());
            replayPlayer.setRetired(state.isRetired());
            replayPlayer.setDeliverRound(state.getDeliverRound());
            replayPlayer.setTotalGold(state.getTotalScore());
            replayPlayer.setTotalScore(state.getTotalScore());
            replayPlayer.setTaskScore(state.getTaskScore());
            replayPlayer.setBountyScore(state.getBountyScore());
            replayPlayer.setMainRoute(mainRoute(state));
            replayPlayer.setRoadRounds(routeRound(state, "ROAD"));
            replayPlayer.setWaterRounds(routeRound(state, "WATER"));
            replayPlayer.setMountainRounds(routeRound(state, "MOUNTAIN"));
            replayPlayer.setBranchRounds(routeRound(state, "BRANCH"));
            replayPlayer.setRouteSwitchCount(state.getRouteSwitchCount());
            replayPlayer.setRouteTaskScore(routeStatsText(state.getRouteTaskScore()));
            replayPlayer.setRouteResourceCount(routeStatsText(state.getRouteResourceCount()));
            replayPlayer.setScoreDetail(state.getScoreDetail());
            replayPlayer.setPenaltyScore(state.getPenaltyScore());
            replayPlayer.setBreakOrderReady(state.isBreakOrderReady());
            replayPlayers.add(replayPlayer);
        }
        return replayPlayers;
    }

    /** 获取当前规则配置。 */
    /** 生成主车队在当前路线边上的推进方向。 */
    private static String moveDirection(LycheeTeamState state) {
        if (state.getRouteEdgeId() == null || state.getNextNodeId() == null || state.getEdgeTotalMs() <= 0) {
            return "NONE";
        }
        if ("MOVING".equals(state.getState())) {
            return "FORWARD";
        }
        return "PAUSED";
    }

    public static LycheeRuleConfig ruleConfig(GameContext gameContext) {
        return gameContext.getBean(GameConfig.class)
                .map(GameConfig::getLychee)
                .filter(Objects::nonNull)
                .orElseGet(LycheeRuleConfig::new);
    }

    /** 获取当前规则集。 */
    public static LycheeRuleSet ruleSet(GameContext gameContext) {
        Optional<LycheeRuleSet> existing = gameContext.getBean(LycheeRuleSet.class);
        if (existing.isPresent()) {
            return existing.get();
        }
        String path = ruleConfig(gameContext).getRuleSetPath();
        LycheeRuleSet loaded = JsonUtils.readObject(path, LycheeRuleSet.class);
        if (loaded == null) {
            throw new GameException("Failed to load lychee rule set: " + path);
        }
        gameContext.putBean(loaded);
        return loaded;
    }
}
