package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;
import com.huawei.game.replay.ReplayPlayer;
import com.huawei.game.utils.JsonUtils;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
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
 * 荔枝争运战第一版规则：
 * 红蓝双方、路线移动、鲜度损耗、好果转坏果、终点交付和基础得分。
 */
@Slf4j
public class LycheeGameRoleKeeper implements GameRoleKeeper {
    private static final Set<ActionType> MAIN_ACTIONS = new HashSet<>();

    private static final Set<ActionType> SQUAD_ACTIONS = new HashSet<>();

    static {
        Collections.addAll(MAIN_ACTIONS, ActionType.WAIT, ActionType.MOVE, ActionType.DELIVER,
                ActionType.VERIFY_GATE, ActionType.SET_GUARD, ActionType.BREAK_GUARD,
                ActionType.FORCED_PASS, ActionType.CLAIM_RESOURCE, ActionType.USE_RESOURCE,
                ActionType.CLAIM_TASK, ActionType.CLEAR, ActionType.PROCESS, ActionType.dock,
                ActionType.RUSH_SPEED, ActionType.RUSH_PROTECT, ActionType.BREAK_ORDER);
        Collections.addAll(SQUAD_ACTIONS, ActionType.SQUAD_SCOUT, ActionType.SQUAD_CLEAR,
                ActionType.SQUAD_REINFORCE, ActionType.SQUAD_WEAKEN);
    }

    @Override
    public void init(GameContext gameContext) {
        LycheeRuleSet ruleSet = ruleSet(gameContext);
        GameStartMap map = getStartMap(gameContext);
        GameMapNode startNode = findStartNode(map);
        gameContext.putBean(initMatchState(gameContext, map));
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
            state.setNextFreshnessThreshold(firstFreshnessThreshold(gameContext));
            gameContext.putBean(player.getPlayerId(), state);
            log.info("初始化荔枝贡运队，playerId={}, camp={}, startNode={}",
                    player.getPlayerId(), player.getCamp(), startNode.getNodeId());
        }
        gameContext.putBean(new LycheeRoundEvents());
    }

    private LycheeMatchState initMatchState(GameContext gameContext, GameStartMap map) {
        LycheeRuleSet ruleSet = ruleSet(gameContext);
        LycheeMatchState matchState = new LycheeMatchState();
        // 地图静态结构来自 map，资源/天气/障碍等动态初始状态统一从规则配置灌入。
        for (GameMapNode node : map.getNodes()) {
            LycheeNodeState nodeState = LycheeNodeState.fromNode(node);
            matchState.getNodes().put(node.getNodeId(), nodeState);
        }
        seedProcessNodes(ruleSet, matchState);
        for (LycheeRuleSet.ResourceStock resource : ruleSet.getResources()) {
            seedResource(matchState, resource.getNodeId(), resource.getResourceType(), resource.getCount());
        }
        seedObstacles(gameContext, matchState);
        for (LycheeRuleSet.WeatherRule weatherRule : buildWeatherEvents(gameContext)) {
            LycheeWeatherEvent event = new LycheeWeatherEvent();
            event.setWeatherId(weatherRule.getWeatherId());
            event.setType(weatherRule.getType());
            event.setStartRound(weatherRule.getStartRound());
            event.setDurationRound(weatherRule.getDurationRound());
            event.setFreshnessMultiplier(weatherRule.getFreshnessMultiplier());
            event.setRouteCostMultiplier(weatherRule.getRouteCostMultiplier());
            event.setProcessRoundAdd(weatherRule.getProcessRoundAdd());
            matchState.getWeatherEvents().add(event);
        }
        return matchState;
    }

    private void seedProcessNodes(LycheeRuleSet ruleSet, LycheeMatchState matchState) {
        for (LycheeRuleSet.ProcessNodeRule processNodeRule : ruleSet.getProcessNodes()) {
            LycheeNodeState nodeState = matchState.getNodes().get(processNodeRule.getNodeId());
            if (nodeState == null) {
                continue;
            }
            nodeState.setProcessType(processNodeRule.getProcessType());
            nodeState.setProcessRound(processNodeRule.getProcessRound());
            nodeState.setCanWindow(processNodeRule.isCanWindow());
        }
    }

    private List<LycheeRuleSet.WeatherRule> buildWeatherEvents(GameContext gameContext) {
        LycheeRuleSet ruleSet = ruleSet(gameContext);
        LycheeRuleSet.WeatherPolicy policy = ruleSet.getWeatherPolicy();
        if (policy.getPool().isEmpty() || policy.getWindows().isEmpty()) {
            return ruleSet.getWeatherEvents();
        }
        Map<String, LycheeRuleSet.WeatherRule> templatesByType = ruleSet.getWeatherEvents()
                .stream()
                .filter(template -> template.getType() != null)
                .collect(Collectors.toMap(
                        LycheeRuleSet.WeatherRule::getType,
                        template -> template,
                        (left, right) -> left,
                        LinkedHashMap::new));
        List<LycheeRuleSet.WeatherRule> generated = new ArrayList<>();
        String previousType = null;
        long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
        for (int i = 0; i < policy.getWindows().size(); i++) {
            LycheeRuleSet.WeatherWindow window = policy.getWindows().get(i);
            String weatherType = selectWeatherType(policy, seed, i, previousType);
            previousType = weatherType;
            LycheeRuleSet.WeatherRule template = templatesByType.get(weatherType);
            LycheeRuleSet.WeatherRule generatedRule = new LycheeRuleSet.WeatherRule();
            int eventIndex = window.getEventIndex() > 0 ? window.getEventIndex() : i + 1;
            generatedRule.setWeatherId(String.format("W_POLICY_%02d", eventIndex));
            generatedRule.setType(weatherType);
            generatedRule.setStartRound(weatherStartRound(seed, eventIndex, window));
            generatedRule.setDurationRound(Math.max(1, window.getDurationRound()));
            if (template != null) {
                generatedRule.setFreshnessMultiplier(template.getFreshnessMultiplier());
                generatedRule.setRouteCostMultiplier(new LinkedHashMap<>(template.getRouteCostMultiplier()));
                generatedRule.setProcessRoundAdd(new LinkedHashMap<>(template.getProcessRoundAdd()));
            }
            generated.add(generatedRule);
        }
        return generated.stream()
                .sorted(Comparator.comparingInt(LycheeRuleSet.WeatherRule::getStartRound))
                .collect(Collectors.toList());
    }

    private String selectWeatherType(LycheeRuleSet.WeatherPolicy policy, long seed, int index, String previousType) {
        List<String> pool = policy.getPool();
        int selected = Math.floorMod(Objects.hash(seed, index, "weatherType"), pool.size());
        String weatherType = pool.get(selected);
        if (!policy.isAvoidConsecutiveSame() || previousType == null || !Objects.equals(previousType, weatherType)) {
            return weatherType;
        }
        for (int offset = 1; offset < pool.size(); offset++) {
            String candidate = pool.get((selected + offset) % pool.size());
            if (!Objects.equals(previousType, candidate)) {
                return candidate;
            }
        }
        return weatherType;
    }

    private int weatherStartRound(long seed, int eventIndex, LycheeRuleSet.WeatherWindow window) {
        int min = Math.min(window.getStartMin(), window.getStartMax());
        int max = Math.max(window.getStartMin(), window.getStartMax());
        if (max <= min) {
            return min;
        }
        return min + Math.floorMod(Objects.hash(seed, eventIndex, "weatherStart"), max - min + 1);
    }

    private void seedResource(LycheeMatchState matchState, String nodeId, String resourceType, int count) {
        LycheeNodeState nodeState = matchState.getNodes().get(nodeId);
        if (nodeState != null) {
            nodeState.getResourceStock().put(resourceType, count);
            nodeState.setResourceVisible(false);
        }
    }

    private void seedObstacles(GameContext gameContext, LycheeMatchState matchState) {
        // 障碍候选点和类型都由配置决定；同一 seed 下选择保持确定，便于回放复现。
        LycheeRuleSet.ObstacleRules obstacleRules = ruleSet(gameContext).getObstacles();
        List<String> types = obstacleRules.getTypes();
        for (String nodeId : obstacleRules.getCandidateNodeIds()) {
            LycheeNodeState nodeState = matchState.getNodes().get(nodeId);
            if (nodeState == null) {
                continue;
            }
            nodeState.setHasObstacle(true);
            if (!types.isEmpty()) {
                long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
                int index = Math.floorMod(Objects.hash(seed, nodeId), types.size());
                nodeState.setObstacleType(types.get(index));
            }
        }
    }

    @Override
    public void start(GameContext gameContext, GameActions gameActions) {
        // 第一版无选将/生产阶段，保留钩子兼容现有主流程。
    }

    @Override
    public List<GameActions> inquire(GameContext gameContext) {
        return null;
    }

    @Override
    public void beforeAction(GameContext gameContext) {
        gameContext.putBean(new LycheeRoundEvents());
    }

    @Override
    public void action(GameContext gameContext) {
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = roundManager.getRound();
        Map<Integer, GameActions> actionMap = roundManager.getCurrentRoundActions();
        LycheeRoundEvents roundEvents = gameContext.getRequiredBean(LycheeRoundEvents.class);
        // Tick 顺序很重要：先结算跨 Tick 状态，再创建新争夺，最后执行本 Tick 主动作。
        tickBuffs(gameContext);
        weatherGuards(gameContext, round, roundEvents);
        updateRushPhase(gameContext, round, roundEvents);
        refreshTasks(gameContext, round, roundEvents);
        completeRushRetroTasks(gameContext, round, roundEvents);
        expireTasks(gameContext, round, roundEvents);
        triggerGuardHoldBounties(gameContext, round, roundEvents);
        resolveSquadOrders(gameContext, round, roundEvents);
        resolveWindowCards(gameContext, actionMap, round, roundEvents);
        dispatchSquadActions(gameContext, actionMap, round, roundEvents);
        Set<Integer> contestedPlayers = new HashSet<>();
        contestedPlayers.addAll(createResourceContests(gameContext, actionMap, round, roundEvents));
        contestedPlayers.addAll(createTaskContests(gameContext, actionMap, round, roundEvents));
        contestedPlayers.addAll(createObstacleContests(gameContext, actionMap, round, roundEvents));
        contestedPlayers.addAll(createGateContests(gameContext, actionMap, round, roundEvents));
        contestedPlayers.addAll(createDockContests(gameContext, actionMap, round, roundEvents));
        contestedPlayers.addAll(createPassContests(gameContext, actionMap, round, roundEvents));
        for (LycheeTeamState state : getTeamStates(gameContext)) {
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
                applyPostDeliverPenalty(gameContext, state, playerActions, round, roundEvents);
                syncPlayerMetadata(gameContext, state);
                continue;
            }
            if (contestedPlayers.contains(state.getPlayerId()) || isContesting(gameContext, state)) {
                state.setState("CONTESTING");
                applyFreshnessLoss(gameContext, state, false, round, roundEvents);
                syncPlayerMetadata(gameContext, state);
                continue;
            }
            RoleAction action = mainAction(gameContext, playerActions, state, round, roundEvents);
            boolean movingThisRound = executeAction(gameContext, state, action, playerActions, round, roundEvents);
            applyFreshnessLoss(gameContext, state, movingThisRound, round, roundEvents);
            syncPlayerMetadata(gameContext, state);
        }
    }

    @Override
    public void afterAction(GameContext gameContext) {
        List<LycheeTeamState> states = getTeamStates(gameContext);
        if (!states.isEmpty() && states.stream().allMatch(LycheeTeamState::isDelivered)) {
            log.info("红蓝双方均已交付，比赛结束。");
            gameContext.getRequiredBean(GameBattlefield.class).setStatus(GameStatus.OVER);
        }
    }

    @Override
    public int getOrder() {
        return 100;
    }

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
                    finishContest(gameContext, contest,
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

    private void applyPostDeliverPenalty(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                         int round, LycheeRoundEvents roundEvents) {
        if (actions == null || actions.getActions() == null || actions.getActions().isEmpty()) {
            return;
        }
        List<String> penaltyActions = ruleSet(gameContext).getPenalty().getPostDeliverPenaltyActions();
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
        LycheeRuleSet.PenaltyRules penalty = ruleSet(gameContext).getPenalty();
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

    private boolean executeAction(GameContext gameContext, LycheeTeamState state, RoleAction action,
                                  GameActions gameActions, int round, LycheeRoundEvents roundEvents) {
        if (state.getProcessRemainingRound() > 0) {
            advanceProcess(gameContext, state, round, roundEvents);
            return false;
        }
        ActionType actionType = action == null || action.getAction() == null ? ActionType.WAIT : action.getAction();
        if (isSafeZoneForbidden(gameContext, state, actionType)) {
            state.setState("WAITING");
            addInvalidEvent(gameContext, roundEvents, round, state, "SAFE_ZONE_FORBIDDEN");
            return false;
        }
        if (actionType == ActionType.DELIVER) {
            deliver(gameContext, state, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.VERIFY_GATE) {
            verifyGate(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.CLAIM_RESOURCE) {
            claimResource(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.USE_RESOURCE) {
            useResource(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.CLAIM_TASK) {
            claimTask(gameContext, state, action, round, roundEvents);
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
            setGuard(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.BREAK_GUARD) {
            breakGuard(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.FORCED_PASS) {
            forcedPass(gameContext, state, action, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.RUSH_SPEED || actionType == ActionType.RUSH_PROTECT) {
            useRushTactic(gameContext, state, actionType, round, roundEvents);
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

    private boolean isSystemWait(GameActions gameActions, RoleAction action) {
        if (gameActions == null || !gameActions.isServerGeneratedMissingAction()) {
            return false;
        }
        return action == null || action.getAction() == null || action.getAction() == ActionType.WAIT;
    }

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

    private boolean isSafeZoneForbidden(GameContext gameContext, LycheeTeamState state, ActionType actionType) {
        if (actionType == null) {
            return false;
        }
        LycheeRuleSet.SafetyRules safety = ruleSet(gameContext).getSafety();
        if (!safety.getSafeZoneNodeIds().contains(state.getCurrentNodeId())) {
            return false;
        }
        String actionName = actionType.name();
        if (safety.getSafeZoneForbiddenActions().contains(actionName)) {
            return true;
        }
        // 白名单为空时沿用黑名单模式；一旦配置白名单，安全区内只允许这些动作。
        return !safety.getSafeZoneAllowedActions().isEmpty()
                && !safety.getSafeZoneAllowedActions().contains(actionName);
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

    private boolean move(GameContext gameContext, LycheeTeamState state, String targetNodeId, int round,
                         LycheeRoundEvents roundEvents) {
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "MOVE_MISSING_TARGET");
            return false;
        }
        if (isSafeZoneMoveTargetForbidden(gameContext, state, targetNodeId)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "SAFE_ZONE_FORBIDDEN");
            return false;
        }
        GameStartMap map = getStartMap(gameContext);
        Optional<GameMapEdge> edgeOpt = findEdge(map, state.getCurrentNodeId(), targetNodeId);
        if (!edgeOpt.isPresent()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "MOVE_EDGE_NOT_FOUND");
            log.warn("非法移动：playerId={} from={} to={}", state.getPlayerId(), state.getCurrentNodeId(), targetNodeId);
            return false;
        }
        GameMapEdge edge = edgeOpt.get();
        LycheeNodeState targetNodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (targetNodeState != null && targetNodeState.isHasObstacle()
                && !Objects.equals(state.getForcedPassReadyNodeId(), targetNodeId)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_REACHABLE");
            return false;
        }
        if (isBlockedByEnemyGuard(state, targetNodeState, roundEvents)
                && !Objects.equals(state.getForcedPassReadyNodeId(), targetNodeId)) {
            recordGuardBlock(gameContext, targetNodeState, round, roundEvents);
            addInvalidEvent(gameContext, roundEvents, round, state, "MOVE_BLOCKED_BY_GUARD");
            return false;
        }
        if (!Objects.equals(state.getNextNodeId(), targetNodeId)) {
            // 改道或新出发时，未完成移动进度清零。
            state.setNextNodeId(targetNodeId);
            state.setRouteEdgeId(edge.getEdgeId());
            state.setRouteType(edge.getRouteType());
            state.setEdgeTotalMs(travelCostMs(gameContext, edge, round));
            state.setCurrentEdgeCost(Math.max(1, (int) Math.ceil(state.getEdgeTotalMs() / 1000.0D)));
            state.setMoveProgressRound(0);
            state.setEdgeProgressMs(0);
            state.setEdgeProgressPermille(0);
            log.info("队伍开始移动，playerId={}, from={}, to={}, cost={}",
                    state.getPlayerId(), state.getCurrentNodeId(), targetNodeId, state.getCurrentEdgeCost());
        }
        state.setState("MOVING");
        state.setEdgeProgressMs(Math.min(state.getEdgeTotalMs(),
                state.getEdgeProgressMs() + tickProgressMs(state)));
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

    private boolean isBlockedByEnemyGuard(LycheeTeamState state, LycheeNodeState targetNodeState,
                                          LycheeRoundEvents roundEvents) {
        if (targetNodeState == null || targetNodeState.getGuard() == null || !targetNodeState.getGuard().isActive()) {
            return false;
        }
        if (isGuardCompletedThisTick(targetNodeState, roundEvents)) {
            return false;
        }
        return !Objects.equals(targetNodeState.getGuard().getOwnerTeamId(), state.getCamp().name());
    }

    private boolean isGuardCompletedThisTick(LycheeNodeState targetNodeState, LycheeRoundEvents roundEvents) {
        if (roundEvents == null) {
            return false;
        }
        // 任务书规定设卡完成 Tick 只写入状态，从下一 Tick 开始阻挡，避免同 Tick 追溯拦截。
        return roundEvents.getEvents()
                .stream()
                .filter(event -> "GUARD_SET".equals(event.getType()))
                .anyMatch(event -> Objects.equals(event.getPayload().get("nodeId"), targetNodeState.getNodeId()));
    }

    private void recordGuardBlock(GameContext gameContext, LycheeNodeState nodeState, int round,
                                  LycheeRoundEvents roundEvents) {
        if (nodeState == null || nodeState.getGuard() == null || !nodeState.getGuard().isActive()) {
            return;
        }
        nodeState.setGuardBlockCount(nodeState.getGuardBlockCount() + 1);
        int threshold = Math.max(1, ruleSet(gameContext).getBounty().getBlockTriggerCount());
        if (nodeState.getGuardBlockCount() >= threshold) {
            createBounty(gameContext, nodeState, "BLOCK_TRIGGER", round, roundEvents);
        }
    }

    private int travelCostMs(GameContext gameContext, GameMapEdge edge, int round) {
        double routeCostSeconds = routeCostMultiplier(gameContext, edge.getRouteType());
        double weatherMultiplier = weatherMoveMultiplier(gameContext, edge.getRouteType(), round);
        return Math.max(1, (int) Math.ceil(edge.getDistance() * routeCostSeconds * 1000.0D * weatherMultiplier));
    }

    private int tickProgressMs(LycheeTeamState state) {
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
        return progress;
    }

    private int edgeProgressPermille(LycheeTeamState state) {
        if (state.getEdgeTotalMs() <= 0) {
            return 0;
        }
        return Math.min(1000, (int) Math.floor(state.getEdgeProgressMs() * 1000.0D / state.getEdgeTotalMs()));
    }

    private static double routeCostMultiplier(GameContext gameContext, String routeType) {
        String safeRouteType = Objects.toString(routeType, "");
        return ruleSet(gameContext).getRouteCost().getOrDefault(safeRouteType, 1.0D);
    }

    private void claimResource(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                               LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        String resourceType = action == null ? null : action.getResourceType();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || resourceType == null
                || nodeState.getResourceStock().getOrDefault(resourceType, 0) <= 0) {
            String errorCode = resourceStockVisibleTo(nodeState, state) ? "RESOURCE_NOT_ENOUGH" : "ACTION_REJECTED";
            addInvalidEvent(gameContext, roundEvents, round, state, errorCode);
            return;
        }
        state.setProcessResourceType(resourceType);
        startProcess(gameContext, state, "CLAIM_RESOURCE", targetNodeId,
                claimResourceRound(gameContext, targetNodeId, resourceType), round, roundEvents);
    }

    private boolean resourceStockVisibleTo(LycheeNodeState nodeState, LycheeTeamState state) {
        return true;
    }

    private int claimResourceRound(GameContext gameContext, String nodeId, String resourceType) {
        return ruleSet(gameContext).getResources()
                .stream()
                .filter(resource -> Objects.equals(resource.getNodeId(), nodeId))
                .filter(resource -> Objects.equals(resource.getResourceType(), resourceType))
                .findFirst()
                .map(LycheeRuleSet.ResourceStock::getClaimRound)
                .orElse(ruleSet(gameContext).getProcess().getClaimResourceRound());
    }

    private void useResource(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                             LycheeRoundEvents roundEvents) {
        String resourceType = action == null ? null : action.getResourceType();
        if (resourceType == null || state.getResources().getOrDefault(resourceType, 0) <= 0) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        LycheeRuleSet.ResourceEffect effect = ruleSet(gameContext).getResourceEffects().get(resourceType);
        if (effect != null && "FRESHNESS_ADD".equals(effect.getEffectType())) {
            decrementResource(state.getResources(), resourceType, 1);
            double before = state.getFreshness();
            state.setFreshness(Math.min(100.0D, state.getFreshness() + effect.getFreshnessAdd()));
            addEvent(roundEvents, round, "RESOURCE_USE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType)
                    .put("before", before)
                    .put("after", state.getFreshness());
            return;
        }
        if (effect != null && "MOVE_BUFF".equals(effect.getEffectType())) {
            decrementResource(state.getResources(), resourceType, 1);
            LycheeBuffState previous = currentHorseBuff(state);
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
            return;
        }
        if (effect != null && "REVEAL_NODE".equals(effect.getEffectType())) {
            String targetNodeId = action == null ? null : action.getTargetNodeId();
            if (targetNodeId == null || !matchState(gameContext).getNodes().containsKey(targetNodeId)) {
                addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
                return;
            }
            decrementResource(state.getResources(), resourceType, 1);
            state.getScoutedNodeIds().add(targetNodeId);
            addEvent(roundEvents, round, "RESOURCE_USE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType)
                    .put("effect", "REVEAL_NODE")
                    .put("targetNodeId", targetNodeId);
            return;
        }
        if (effect != null && "NO_OP".equals(effect.getEffectType())) {
            // 情报等占位资源先保留库存，只把“已接受但无主动效果”暴露给 replay/demo。
            addEvent(roundEvents, round, "RESOURCE_USE")
                    .put("playerId", state.getPlayerId())
                    .put("resourceType", resourceType)
                    .put("effect", "NO_OP");
            return;
        }
        decrementResource(state.getResources(), resourceType, 1);
        addEvent(roundEvents, round, "RESOURCE_USE")
                .put("playerId", state.getPlayerId())
                .put("resourceType", resourceType)
                .put("effect", "NO_OP");
    }

    private LycheeBuffState currentHorseBuff(LycheeTeamState state) {
        return state.getBuffs().stream().filter(buff -> "FAST_HORSE".equals(buff.getType())
                || "SHORT_HORSE".equals(buff.getType()))
                .findFirst()
                .orElse(null);
    }

    private boolean hasHorseBuff(LycheeTeamState state) {
        return currentHorseBuff(state) != null;
    }

    private void refreshTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeRuleSet.TaskRules taskRules = ruleSet(gameContext).getTasks();
        if (taskRules.getTemplates().isEmpty()) {
            return;
        }
        for (LycheeRuleSet.TaskRefreshRule refresh : taskRules.getRefreshes()) {
            if (!shouldRefreshTasks(gameContext, refresh, round)) {
                continue;
            }
            Set<String> batchTargetNodeIds = new HashSet<>();
            for (int i = 0; i < refresh.getCount(); i++) {
                if (matchState(gameContext).getTasks().size() >= taskRules.getMaxInstances()
                        || (!refresh.isRush() && activeNormalTaskCount(gameContext) >= taskRules.getMaxActive())) {
                    return;
                }
                Optional<LycheeTaskState> taskOpt = createTask(gameContext, refresh, round, batchTargetNodeIds);
                if (!taskOpt.isPresent()) {
                    continue;
                }
                LycheeTaskState task = taskOpt.get();
                batchTargetNodeIds.add(task.getNodeId());
                matchState(gameContext).getTasks().add(task);
                addEvent(roundEvents, round, "TASK_REFRESH")
                        .put("taskId", task.getTaskId())
                        .put("taskTemplateId", task.getTaskTemplateId())
                        .put("nodeId", task.getNodeId())
                        .put("expireRound", task.getExpireRound());
            }
        }
    }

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

    private void completeRushRetroTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeMatchState matchState = matchState(gameContext);
        if (!matchState.isRushActive() || matchState.getRushTriggerRound() != round) {
            return;
        }
        LycheeTaskState retroTask = matchState.getTasks()
                .stream()
                .filter(task -> "RUSH_VERIFY_GATE".equals(task.getProcessType()))
                .findFirst()
                .orElse(null);
        int configuredScore = retroTask == null ? 20 : Math.max(0, retroTask.getScore());
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            if (state.isRushRetroTaskCompleted() || (!state.isVerified() && !state.isDelivered())) {
                continue;
            }
            int before = state.getTaskScore();
            int cap = Math.max(0, ruleSet(gameContext).getScoring().getTaskScoreCap());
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

    private boolean shouldRefreshTasks(GameContext gameContext, LycheeRuleSet.TaskRefreshRule refresh, int round) {
        // 普通任务按配置 round 刷新；RUSH 任务只在实际触发急策的 Tick 刷新一次。
        if (refresh.isRush()) {
            LycheeMatchState matchState = matchState(gameContext);
            return matchState.isRushActive() && matchState.getRushTriggerRound() == round;
        }
        return refresh.getRound() == round;
    }

    private Optional<LycheeTaskState> createTask(GameContext gameContext, LycheeRuleSet.TaskRefreshRule refresh,
                                                 int round, Set<String> batchTargetNodeIds) {
        LycheeMatchState matchState = matchState(gameContext);
        int sequence = matchState.getTaskSequence() + 1;
        matchState.setTaskSequence(sequence);
        List<LycheeRuleSet.TaskTemplateRule> templates = ruleSet(gameContext).getTasks().getTemplates();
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
        Set<String> occupiedNodeIds = getTeamStates(gameContext)
                .stream()
                .map(LycheeTeamState::getCurrentNodeId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        int startIndex = Math.floorMod(sequence - 1, candidateNodeIds.size());
        for (int offset = 0; offset < candidateNodeIds.size(); offset++) {
            String nodeId = candidateNodeIds.get((startIndex + offset) % candidateNodeIds.size());
            // 任务刷新公平底线：不刷在任一队伍脚下，同批次也不复用目标点。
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
        List<Integer> arrivalRounds = getTeamStates(gameContext)
                .stream()
                .map(state -> theoreticalArrivalRound(gameContext, state.getCurrentNodeId(), targetNodeId))
                .collect(Collectors.toList());
        if (arrivalRounds.isEmpty() || arrivalRounds.stream().anyMatch(round -> round == Integer.MAX_VALUE)) {
            return false;
        }
        LycheeRuleSet.TaskRules taskRules = ruleSet(gameContext).getTasks();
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
        // 任务刷新时必须保证双方理论上都有时间抵达并完成处理，否则这个目标点不公平。
        return arrivalRounds.stream().allMatch(arrivalRound -> arrivalRound + processRound <= expireRound);
    }

    private static int theoreticalArrivalRound(GameContext gameContext, String fromNodeId, String targetNodeId) {
        if (Objects.equals(fromNodeId, targetNodeId)) {
            return 0;
        }
        GameStartMap map = getStartMap(gameContext);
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
        // 任务刷新公平使用静态理论时间：路线配置成本参与，天气和 buff 不参与。
        return Math.max(1, (int) Math.ceil(edge.getDistance() * routeCostMultiplier(gameContext, edge.getRouteType())));
    }

    private long activeNormalTaskCount(GameContext gameContext) {
        return matchState(gameContext).getTasks()
                .stream()
                .filter(LycheeTaskState::isActive)
                .filter(task -> !task.isRush())
                .count();
    }

    private void expireTasks(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        for (LycheeTaskState task : matchState(gameContext).getTasks()) {
            if (!task.isActive() || task.isCompleted() || task.getExpireRound() <= 0 || round <= task.getExpireRound()) {
                continue;
            }
            task.setActive(false);
            addEvent(roundEvents, round, "TASK_EXPIRE")
                    .put("taskId", task.getTaskId())
                    .put("nodeId", task.getNodeId());
        }
    }

    private void claimTask(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                           LycheeRoundEvents roundEvents) {
        String taskId = action == null ? null : action.getTaskId();
        LycheeTaskState task = findTask(gameContext, taskId).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TASK_NOT_FOUND");
            return;
        }
        if (task.getExpireRound() > 0 && round > task.getExpireRound()) {
            task.setActive(false);
            addInvalidEvent(gameContext, roundEvents, round, state, "TASK_EXPIRED");
            return;
        }
        if (!Objects.equals(state.getCurrentNodeId(), task.getNodeId())) {
            addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        // 皇榜任务的附加门槛放在模板配置里，避免把具体任务设定散落到动作分支。
        LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
        if (!canStartTask(gameContext, state, task, template)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TASK_REQUIREMENT_NOT_MET");
            return;
        }
        if (!consumeTaskStartCost(state, template)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        state.setProcessTaskId(task.getTaskId());
        startProcess(gameContext, state, "CLAIM_TASK", task.getNodeId(), task.getProcessRound(), round, roundEvents);
    }

    private Optional<LycheeTaskState> findTask(GameContext gameContext, String taskId) {
        return matchState(gameContext).getTasks()
                .stream()
                .filter(task -> Objects.equals(task.getTaskId(), taskId))
                .findFirst();
    }

    private Optional<LycheeRuleSet.TaskTemplateRule> taskTemplateRule(GameContext gameContext, LycheeTaskState task) {
        return ruleSet(gameContext).getTasks().getTemplates()
                .stream()
                .filter(template -> Objects.equals(template.getTaskTemplateId(), task.getTaskTemplateId()))
                .findFirst();
    }

    private boolean canStartTask(GameContext gameContext, LycheeTeamState state, LycheeTaskState task,
                                 LycheeRuleSet.TaskTemplateRule template) {
        if (template != null && template.getRequiredFreshness() > 0
                && state.getFreshness() < template.getRequiredFreshness()) {
            return false;
        }
        if ("CLEAR_OBSTACLE".equals(task.getProcessType())) {
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(task.getNodeId());
            return nodeState != null && nodeState.isHasObstacle();
        }
        return true;
    }

    private boolean consumeTaskStartCost(LycheeTeamState state, LycheeRuleSet.TaskTemplateRule template) {
        if (template == null || template.getRequiredResourceTypes().isEmpty()) {
            return true;
        }
        for (String resourceType : template.getRequiredResourceTypes()) {
            if (state.getResources().getOrDefault(resourceType, 0) > 0) {
                decrementResource(state.getResources(), resourceType, 1);
                return true;
            }
        }
        return false;
    }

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
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        if (!Objects.equals(state.getCurrentNodeId(), targetNodeId)
                && !findEdge(getStartMap(gameContext), state.getCurrentNodeId(), targetNodeId).isPresent()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_REACHABLE");
            return;
        }
        if (!target.isHasObstacle()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "OBSTACLE_NOT_FOUND");
            return;
        }
        int cost = Math.max(0, ruleSet(gameContext).getObstacles().getMainClearGoodFruitCost());
        if (state.getGoodFruit() < cost) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        // 成本先冻结，读条完成再真正扣除；若鲜度清算吃掉冻结成本，会触发 COST_BANKRUPT。
        state.setFrozenGoodFruit(state.getFrozenGoodFruit() + cost);
        startProcess(gameContext, state, "CLEAR_OBSTACLE", targetNodeId,
                ruleSet(gameContext).getObstacles().getMainClearRound(), round, roundEvents);
    }

    private void processNode(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                             LycheeRoundEvents roundEvents) {
        String targetNodeId = processTargetNodeId(gameContext, state, action);
        if (targetNodeId == null) {
            addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        String processType = nodeState.getProcessType();
        if (processType == null || processType.trim().isEmpty()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "PROCESS_NOT_AVAILABLE");
            return;
        }
        if (action != null && action.getAction() == ActionType.dock && !"BOARD".equals(processType)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "PROCESS_NOT_AVAILABLE");
            return;
        }
        // 宫门验核有已验核状态和急令减时，必须走 VERIFY_GATE 专用动作。
        if ("VERIFY".equals(processType)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return;
        }
        int totalRound = processRound(gameContext, targetNodeId, processType, nodeState.getProcessRound(), round);
        startProcess(gameContext, state, processType, targetNodeId, totalRound, round, roundEvents);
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

    private void useRushTactic(GameContext gameContext, LycheeTeamState state, ActionType actionType, int round,
                               LycheeRoundEvents roundEvents) {
        if (!isRushPhase(gameContext, round)
                || state.getRushTacticUsedCount() >= maxRushTactics(gameContext)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return;
        }
        LycheeRuleSet.RushTacticRule tactic = ruleSet(gameContext).getRush().getTactics().get(actionType.name());
        if (tactic == null) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return;
        }
        if (tactic.getMoveMultiplier() < 1.0D && hasHorseBuff(state)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "HORSE_BUFF_CONFLICT");
            return;
        }
        if (state.getGoodFruit() < tactic.getGoodFruitCost()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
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
    }

    private void useBreakOrder(GameContext gameContext, LycheeTeamState state, int round,
                               LycheeRoundEvents roundEvents) {
        addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
    }

    private int maxRushTactics(GameContext gameContext) {
        return Math.max(1, ruleSet(gameContext).getRush().getMaxTacticsPerTeam());
    }

    private LycheeRuleSet.RushTacticRule breakOrderRule(GameContext gameContext) {
        return ruleSet(gameContext).getRush().getTactics().get(ActionType.BREAK_ORDER.name());
    }

    private boolean canBindBreakOrder(GameContext gameContext, ActionType actionType) {
        LycheeRuleSet.RushTacticRule tactic = breakOrderRule(gameContext);
        return tactic != null
                && tactic.getBindActions().contains(actionType.name());
    }

    private LycheeRuleSet.RushTacticRule consumeBreakOrder(GameContext gameContext, LycheeTeamState state,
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

    private String payBreakOrderCost(GameContext gameContext, LycheeTeamState state,
                                     LycheeRuleSet.RushTacticRule tactic, int round,
                                     LycheeRoundEvents roundEvents) {
        int goodFruitCost = Math.max(0, tactic.getGoodFruitCost());
        int badFruitFallbackCost = Math.max(0, tactic.getBadFruitCost());
        if (state.getGoodFruit() >= goodFruitCost) {
            state.setGoodFruit(state.getGoodFruit() - goodFruitCost);
            return "GOOD_FRUIT";
        }
        if (badFruitFallbackCost > 0 && state.getBadFruit() >= badFruitFallbackCost) {
            state.setBadFruit(state.getBadFruit() - badFruitFallbackCost);
            return "BAD_FRUIT";
        }
        addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
        return null;
    }

    private void dispatchSquadActions(GameContext gameContext, Map<Integer, GameActions> actionMap, int round,
                                      LycheeRoundEvents roundEvents) {
        for (GameActions actions : actionMap.values()) {
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (state == null || actions.getActions() == null) {
                continue;
            }
            List<RoleAction> squadActions = actions.getActions().stream()
                    .filter(action -> action.getAction() != null && SQUAD_ACTIONS.contains(action.getAction()))
                    .collect(Collectors.toList());
            if (squadActions.isEmpty()) {
                continue;
            }
            if (squadActions.size() > ruleSet(gameContext).getSquad().getMaxActionsPerRound()) {
                addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_CONFLICT");
                continue;
            }
            RoleAction action = squadActions.get(0);
            if (isSafeZoneForbidden(gameContext, state, action.getAction())) {
                addInvalidEvent(gameContext, roundEvents, round, state, "SAFE_ZONE_FORBIDDEN");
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
                addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
                continue;
            }
            if (state.getSquadAvailable() < tactic.getManpowerCost()) {
                addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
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

    private int squadDelay(GameContext gameContext, LycheeTeamState state, LycheeNodeState target,
                           ActionType actionType, LycheeRuleSet.SquadTacticRule tactic, int round) {
        LycheeNodeState current = matchState(gameContext).getNodes().get(state.getCurrentNodeId());
        int distance = current == null ? 0 : Math.max(Math.abs(current.getX() - target.getX()),
                Math.abs(current.getY() - target.getY()));
        LycheeRuleSet.SquadRules squadRules = ruleSet(gameContext).getSquad();
        int delay = Math.max(squadRules.getDelayMinRound(),
                (int) Math.ceil(distance / (double) Math.max(1, squadRules.getDelayDivisor())));
        if ("SCOUT".equals(squadEffectType(actionType.name(), tactic)) && activeWeather(gameContext, round)
                .stream()
                .anyMatch(weather -> "MOUNTAIN_FOG".equals(weather.getType()))) {
            delay += squadRules.getMountainFogScoutExtraRound();
        }
        return Math.min(squadRules.getDelayMaxRound(), delay);
    }

    private void resolveSquadOrders(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        List<LycheeSquadOrder> dueOrders = matchState(gameContext).getSquadOrders()
                .stream()
                .filter(order -> order.getCompleteRound() <= round)
                .sorted(Comparator.comparingInt(order -> squadResolveOrder(gameContext, order.getActionType())))
                .collect(Collectors.toList());
        for (LycheeSquadOrder order : dueOrders) {
            resolveSquadOrder(gameContext, order, round, roundEvents);
        }
        matchState(gameContext).getSquadOrders().removeAll(dueOrders);
    }

    private int squadResolveOrder(GameContext gameContext, String actionType) {
        List<String> order = ruleSet(gameContext).getSquad().getResolveOrder();
        int index = order.indexOf(actionType);
        return index < 0 ? Integer.MAX_VALUE : index;
    }

    private void resolveSquadOrder(GameContext gameContext, LycheeSquadOrder order, int round,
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
            return;
        }
        String effectType = squadEffectType(order.getActionType(), tactic);
        if ("GUARD_DEFENSE_DELTA".equals(effectType)) {
            resolveSquadGuardDelta(gameContext, order, target, tactic, round, roundEvents,
                    tactic.getDefenseDelta() >= 0);
            return;
        }
        if ("CLEAR_OBSTACLE".equals(effectType)) {
            if (target.isHasObstacle()) {
                target.setHasObstacle(false);
                target.setObstacleType(null);
                addEvent(roundEvents, round, "SQUAD_CLEAR")
                        .put("orderId", order.getOrderId())
                        .put("playerId", order.getPlayerId())
                        .put("targetNodeId", order.getTargetNodeId());
            } else {
                addEvent(roundEvents, round, "SQUAD_FAILED")
                        .put("orderId", order.getOrderId())
                        .put("action", order.getActionType())
                        .put("targetNodeId", order.getTargetNodeId());
            }
            return;
        }
        if ("SCOUT".equals(effectType)) {
            if (state != null) {
                state.getScoutedNodeIds().add(order.getTargetNodeId());
            }
            addEvent(roundEvents, round, "SQUAD_SCOUT")
                    .put("orderId", order.getOrderId())
                    .put("playerId", order.getPlayerId())
                    .put("targetNodeId", order.getTargetNodeId())
                    .put("hasObstacle", target.isHasObstacle())
                    .put("resourceStock", target.getResourceStock())
                    .put("guard", target.getGuard());
        }
    }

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

    private void resolveSquadGuardDelta(GameContext gameContext, LycheeSquadOrder order, LycheeNodeState target,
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
            return;
        }
        int before = guard.getDefense();
        int after = before + tactic.getDefenseDelta();
        if (tactic.getDefenseDelta() > 0) {
            after = Math.min(maxGuardDefense(gameContext, target.getNodeId()), after);
        }
        guard.setDefense(Math.max(0, after));
        addEvent(roundEvents, round, order.getActionType())
                .put("orderId", order.getOrderId())
                .put("playerId", order.getPlayerId())
                .put("targetNodeId", order.getTargetNodeId())
                .put("before", before)
                .put("after", guard.getDefense());
    }

    private void setGuard(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                          LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        int extra = Math.max(0, Math.min(2, action.getExtraGoodFruit()));
        LycheeRuleSet.GuardRules guardRules = ruleSet(gameContext).getGuard();
        int cost = guardRules.getBaseGoodFruitCost() + extra;
        if (state.getGoodFruit() < cost) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        int maxDefense = maxGuardDefense(gameContext, targetNodeId);
        int defense = Math.min(maxDefense, guardRules.getBaseDefense() + extra * guardRules.getExtraDefensePerGoodFruit());
        state.setFrozenGoodFruit(state.getFrozenGoodFruit() + cost);
        state.setProcessDefense(defense);
        startProcess(gameContext, state, "SET_GUARD", targetNodeId, ruleSet(gameContext).getProcess().getSetGuardRound(), round, roundEvents);
    }

    private int maxGuardDefense(GameContext gameContext, String nodeId) {
        String nodeType = Optional.ofNullable(matchState(gameContext).getNodes().get(nodeId))
                .map(LycheeNodeState::getNodeType)
                .orElse("");
        return ruleSet(gameContext).getGuard().getMaxDefenseByNodeType()
                .getOrDefault(nodeType, ruleSet(gameContext).getGuard().getMaxDefenseByNodeType()
                        .getOrDefault("NORMAL", 6));
    }

    private void breakGuard(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                            LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        LycheeGuardState guard = nodeState == null ? null : nodeState.getGuard();
        if (guard == null || !guard.isActive() || Objects.equals(guard.getOwnerTeamId(), state.getCamp().name())) {
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("defense", 0);
            return;
        }
        int goodFruit = Math.max(0, Math.min(2, action.getGoodFruit()));
        int badFruit = Math.max(0, Math.min(2, action.getBadFruit()));
        if (state.getGoodFruit() < goodFruit || state.getBadFruit() < badFruit) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        state.setGoodFruit(state.getGoodFruit() - goodFruit);
        state.setBadFruit(state.getBadFruit() - badFruit);
        LycheeRuleSet.RushTacticRule breakOrder = consumeBreakOrder(gameContext, state, action, ActionType.BREAK_GUARD,
                round, roundEvents);
        int breakOrderAttackBonus = breakOrder == null ? 0 : Math.max(0, breakOrder.getAttackBonus());
        int attackValue = goodFruit * 2 + badFruit * 4 + breakOrderAttackBonus;
        recordKeyPassCombat(gameContext, nodeState, round, roundEvents);
        if (attackValue >= guard.getDefense()) {
            guard.setDefense(0);
            claimBountyReward(gameContext, state, nodeState, round, roundEvents);
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("attackValue", attackValue)
                    .put("breakOrderAttackBonus", breakOrderAttackBonus)
                    .put("result", "SUCCESS");
        } else if (attackValue > 0) {
            guard.setDefense(guard.getDefense() - attackValue);
            startProcess(gameContext, state, "RESTING", state.getCurrentNodeId(), 5, round, roundEvents);
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("attackValue", attackValue)
                    .put("breakOrderAttackBonus", breakOrderAttackBonus)
                    .put("result", "PARTIAL");
        }
    }

    private void forcedPass(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                            LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (isForcedPassRepeat(state, targetNodeId)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "FORCED_PASS_REPEAT");
            return;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (!isBlockedByEnemyGuard(state, nodeState, roundEvents)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        int tax = forcedPassTax(gameContext, nodeState);
        startProcess(gameContext, state, "FORCED_PASS", targetNodeId, tax, round, roundEvents);
        addEvent(roundEvents, round, "FORCED_PASS_START")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", targetNodeId)
                .put("timeTax", tax);
    }

    private int forcedPassTax(GameContext gameContext, LycheeNodeState nodeState) {
        String nodeType = Objects.toString(nodeState.getNodeType(), "");
        int defense = Optional.ofNullable(nodeState.getGuard()).map(LycheeGuardState::getDefense).orElse(0);
        LycheeRuleSet.ForcedPassRules rules = ruleSet(gameContext).getForcedPass();
        LycheeRuleSet.TaxRule taxRule = rules.getTaxByNodeType()
                .getOrDefault(nodeType, rules.getTaxByNodeType().get("NORMAL"));
        return Math.min(taxRule.getCap(), taxRule.getBaseTax() + defense * rules.getDefenseTax());
    }

    private void verifyGate(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                            LycheeRoundEvents roundEvents) {
        GameMapNode node = findNode(getStartMap(gameContext), state.getCurrentNodeId()).orElse(null);
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        boolean targetMatches = targetNodeId == null || targetNodeId.trim().isEmpty()
                || Objects.equals(targetNodeId, state.getCurrentNodeId());
        if (node == null || !isGateNode(node) || !targetMatches) {
            addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        if (state.isVerified()) {
            state.setState("IDLE");
            addEvent(roundEvents, round, "VERIFY_GATE_ALREADY_DONE")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", state.getCurrentNodeId());
            return;
        }
        LycheeRuleSet.RushTacticRule breakOrder = consumeBreakOrder(gameContext, state, action, ActionType.VERIFY_GATE,
                round, roundEvents);
        int verifyRound = verifyGateRound(gameContext, state.getCurrentNodeId(), breakOrder);
        state.setCurrentProcessType("VERIFY_GATE");
        state.setProcessTargetNodeId(state.getCurrentNodeId());
        state.setProcessTotalRound(verifyRound);
        state.setProcessRemainingRound(verifyRound);
        advanceProcess(gameContext, state, round, roundEvents);
    }

    private int verifyGateRound(GameContext gameContext, String nodeId, LycheeRuleSet.RushTacticRule breakOrder) {
        int verifyRound = processRound(gameContext, nodeId, "VERIFY",
                Math.max(1, ruleSet(gameContext).getProcess().getVerifyGateRound()));
        if (breakOrder == null) {
            return verifyRound;
        }
        int reduced = verifyRound - Math.max(0, breakOrder.getVerifyRoundReduction());
        return Math.max(Math.max(1, breakOrder.getMinVerifyRound()), reduced);
    }

    private int processRound(GameContext gameContext, String nodeId, String processType, int fallbackRound) {
        return processRound(gameContext, nodeId, processType, fallbackRound, 0);
    }

    private int processRound(GameContext gameContext, String nodeId, String processType, int fallbackRound, int round) {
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
        int weatherAdd = activeWeather(gameContext, round)
                .stream()
                .mapToInt(weather -> weather.getProcessRoundAdd().getOrDefault(processType, 0))
                .sum();
        // 处理站点的天气加时来自配置，主要覆盖暴雨下码头/水驿处理 +3 秒。
        return Math.max(1, baseRound + weatherAdd);
    }

    private boolean isGateNode(GameMapNode node) {
        return "S14".equals(node.getNodeId()) || "GATE".equalsIgnoreCase(Objects.toString(node.getNodeType(), ""));
    }

    private void advanceProcess(GameContext gameContext, LycheeTeamState state, int round, LycheeRoundEvents roundEvents) {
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
            completeAutoTasks(gameContext, state, state.getCurrentNodeId(), "RUSH_VERIFY_GATE", round, roundEvents);
            addEvent(roundEvents, round, "VERIFY_GATE_COMPLETE")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", state.getCurrentNodeId());
        } else if ("CLAIM_RESOURCE".equals(state.getCurrentProcessType())) {
            completeClaimResource(gameContext, state, round, roundEvents);
        } else if ("SET_GUARD".equals(state.getCurrentProcessType())) {
            completeSetGuard(gameContext, state, round, roundEvents);
        } else if ("CLAIM_TASK".equals(state.getCurrentProcessType())) {
            completeClaimTask(gameContext, state, round, roundEvents);
        } else if ("CLEAR_OBSTACLE".equals(state.getCurrentProcessType())) {
            completeClearObstacle(gameContext, state, round, roundEvents);
        } else if ("FORCED_PASS".equals(state.getCurrentProcessType())) {
            state.setForcedPassReadyNodeId(state.getProcessTargetNodeId());
            state.setLastForcedPassNodeId(state.getProcessTargetNodeId());
            state.setState("IDLE");
            addEvent(roundEvents, round, "FORCED_PASS_END")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", state.getProcessTargetNodeId());
        } else if ("RESTING".equals(state.getCurrentProcessType())) {
            state.setState("IDLE");
        } else {
            // 配置化站点处理只负责消耗时间；业务奖励由任务/窗口等上层规则触发。
            state.setState("IDLE");
            addEvent(roundEvents, round, "PROCESS_COMPLETE")
                    .put("playerId", state.getPlayerId())
                    .put("processType", state.getCurrentProcessType())
                    .put("targetNodeId", state.getProcessTargetNodeId());
        }
        state.setFrozenGoodFruit(0);
        state.setCurrentProcessType(null);
        state.setProcessTargetNodeId(null);
        state.setProcessTotalRound(0);
        state.setProcessResourceType(null);
        state.setProcessTaskId(null);
        state.setProcessDefense(0);
    }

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

    private void weatherGuards(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeRuleSet.GuardRules guardRules = ruleSet(gameContext).getGuard();
        int interval = Math.max(1, guardRules.getWeatheringIntervalRound());
        int loss = Math.max(0, guardRules.getWeatheringDefenseLoss());
        if (loss <= 0) {
            return;
        }
        for (LycheeNodeState nodeState : matchState(gameContext).getNodes().values()) {
            LycheeGuardState guard = nodeState.getGuard();
            if (guard == null || !guard.isActive()) {
                continue;
            }
            int elapsed = round - guard.getCompleteRound();
            if (elapsed <= 0 || elapsed % interval != 0) {
                continue;
            }
            int before = guard.getDefense();
            guard.setDefense(Math.max(0, guard.getDefense() - loss));
            addEvent(roundEvents, round, "GUARD_WEATHERING")
                    .put("nodeId", nodeState.getNodeId())
                    .put("ownerTeamId", guard.getOwnerTeamId())
                    .put("before", before)
                    .put("after", guard.getDefense());
        }
    }

    private void triggerGuardHoldBounties(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        LycheeRuleSet.BountyRules bountyRules = ruleSet(gameContext).getBounty();
        for (LycheeNodeState nodeState : matchState(gameContext).getNodes().values()) {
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

    private void recordKeyPassCombat(GameContext gameContext, LycheeNodeState nodeState, int round,
                                     LycheeRoundEvents roundEvents) {
        if (nodeState == null || !"KEY_PASS".equals(nodeState.getNodeType())) {
            return;
        }
        nodeState.setEffectiveCombatCount(nodeState.getEffectiveCombatCount() + 1);
        nodeState.setKeyPassCombatCount(nodeState.getKeyPassCombatCount() + 1);
        int threshold = Math.max(1, ruleSet(gameContext).getBounty().getKeyPassCombatTriggerCount());
        if (nodeState.getKeyPassCombatCount() >= threshold) {
            createBounty(gameContext, nodeState, "KEY_PASS_COMBAT", round, roundEvents);
        }
    }

    private void createBounty(GameContext gameContext, LycheeNodeState nodeState, String reason, int round,
                              LycheeRoundEvents roundEvents) {
        // 一个节点同一时间只挂一个悬赏；完成后按 cooldown 避免反复刷奖励。
        LycheeGuardState guard = nodeState.getGuard();
        if (guard == null || !guard.isActive()
                || hasActiveBounty(gameContext, nodeState.getNodeId())
                || isBountyCoolingDown(gameContext, nodeState.getNodeId(), round)) {
            return;
        }
        String bountyType = bountyType(nodeState);
        LycheeRuleSet.BountyRewardRule rewardRule = ruleSet(gameContext).getBounty().getRewards().get(bountyType);
        if (rewardRule == null) {
            return;
        }
        LycheeMatchState matchState = matchState(gameContext);
        int sequence = matchState.getBountySequence() + 1;
        matchState.setBountySequence(sequence);
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId(String.format("B_%03d_%03d", round, sequence));
        bounty.setBountyType(bountyType);
        bounty.setNodeId(nodeState.getNodeId());
        bounty.setOwnerTeamId(guard.getOwnerTeamId());
        bounty.setTriggerReason(reason);
        bounty.setTriggerRound(round);
        bounty.setCooldownUntilRound(round + Math.max(0, ruleSet(gameContext).getBounty().getCooldownRound()));
        bounty.setRewardScore(Math.max(0, rewardRule.getScore()));
        bounty.setRewardResourceType(selectBountyRewardResource(gameContext, rewardRule, bounty, sequence));
        matchState.getBounties().add(bounty);
        addEvent(roundEvents, round, "BOUNTY_CREATE")
                .put("bountyId", bounty.getBountyId())
                .put("bountyType", bounty.getBountyType())
                .put("nodeId", bounty.getNodeId())
                .put("triggerReason", reason)
                .put("rewardScore", bounty.getRewardScore())
                .put("rewardResourceType", bounty.getRewardResourceType());
    }

    private boolean hasActiveBounty(GameContext gameContext, String nodeId) {
        return matchState(gameContext).getBounties()
                .stream()
                .anyMatch(bounty -> bounty.isActive() && Objects.equals(bounty.getNodeId(), nodeId));
    }

    private boolean isBountyCoolingDown(GameContext gameContext, String nodeId, int round) {
        return matchState(gameContext).getBounties()
                .stream()
                .filter(bounty -> Objects.equals(bounty.getNodeId(), nodeId))
                .anyMatch(bounty -> round <= bounty.getCooldownUntilRound());
    }

    private String bountyType(LycheeNodeState nodeState) {
        return "KEY_PASS".equals(nodeState.getNodeType()) ? "KEY_BOUNTY" : "NORMAL_BOUNTY";
    }

    private String selectBountyRewardResource(GameContext gameContext, LycheeRuleSet.BountyRewardRule rewardRule,
                                              LycheeBountyState bounty, int sequence) {
        List<String> pool = rewardRule.getResourcePool().isEmpty()
                ? ruleSet(gameContext).getBounty().getRandomRewardPool()
                : rewardRule.getResourcePool();
        if (pool.isEmpty()) {
            return null;
        }
        long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
        int index = Math.floorMod(Objects.hash(seed, bounty.getNodeId(), bounty.getBountyType(), sequence), pool.size());
        return pool.get(index);
    }

    private void claimBountyReward(GameContext gameContext, LycheeTeamState state, LycheeNodeState nodeState,
                                   int round, LycheeRoundEvents roundEvents) {
        LycheeBountyState bounty = matchState(gameContext).getBounties()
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
            int cap = Math.max(0, ruleSet(gameContext).getScoring().getBountyScoreCap());
            state.setBountyScore(Math.min(cap, state.getBountyScore() + Math.max(0, bounty.getRewardScore())));
        }
        if (bounty.getRewardResourceType() != null) {
            incrementResource(state.getResources(), bounty.getRewardResourceType(), 1);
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
                .put("rewardResourceType", bounty.getRewardResourceType())
                .put("bountyScore", state.getBountyScore());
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

    private void completeClaimResource(GameContext gameContext, LycheeTeamState state, int round,
                                       LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(state.getProcessTargetNodeId());
        String resourceType = state.getProcessResourceType();
        if (nodeState == null || resourceType == null
                || nodeState.getResourceStock().getOrDefault(resourceType, 0) <= 0) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            state.setState("IDLE");
            return;
        }
        decrementResource(nodeState.getResourceStock(), resourceType, 1);
        incrementResource(state.getResources(), resourceType, 1);
        state.setState("IDLE");
        addEvent(roundEvents, round, "RESOURCE_CLAIM")
                .put("playerId", state.getPlayerId())
                .put("nodeId", state.getProcessTargetNodeId())
                .put("resourceType", resourceType);
    }

    private void completeClaimTask(GameContext gameContext, LycheeTeamState state, int round,
                                   LycheeRoundEvents roundEvents) {
        LycheeTaskState task = findTask(gameContext, state.getProcessTaskId()).orElse(null);
        if (task == null || !task.isActive() || task.isCompleted()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TASK_NOT_FOUND");
            state.setState("IDLE");
            return;
        }
        if ("CLEAR_OBSTACLE".equals(task.getProcessType())) {
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(task.getNodeId());
            if (nodeState != null) {
                nodeState.setHasObstacle(false);
                nodeState.setObstacleType(null);
            }
        }
        completeTask(gameContext, state, task, round, roundEvents);
    }

    private void completeAutoTasks(GameContext gameContext, LycheeTeamState state, String nodeId,
                                   String processType, int round, LycheeRoundEvents roundEvents) {
        if ("RUSH_VERIFY_GATE".equals(processType) && !isRushPhase(gameContext, round)) {
            return;
        }
        List<LycheeTaskState> tasks = matchState(gameContext).getTasks()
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

    private void completeTask(GameContext gameContext, LycheeTeamState state, LycheeTaskState task, int round,
                              LycheeRoundEvents roundEvents) {
        task.setActive(false);
        task.setCompleted(true);
        task.setOwnerPlayerId(state.getPlayerId());
        int before = state.getTaskScore();
        int cap = Math.max(0, ruleSet(gameContext).getScoring().getTaskScoreCap());
        state.setTaskScore(Math.min(cap, state.getTaskScore() + Math.max(0, task.getScore())));
        state.setState("IDLE");
        addEvent(roundEvents, round, "TASK_COMPLETE")
                .put("playerId", state.getPlayerId())
                .put("taskId", task.getTaskId())
                .put("score", state.getTaskScore() - before)
                .put("taskScore", state.getTaskScore());
    }

    private void completeSetGuard(GameContext gameContext, LycheeTeamState state, int round,
                                  LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(state.getProcessTargetNodeId());
        if (nodeState == null) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
            state.setState("IDLE");
            return;
        }
        int cost = state.getFrozenGoodFruit();
        state.setGoodFruit(Math.max(0, state.getGoodFruit() - cost));
        nodeState.setGuard(LycheeGuardState.of(state.getCamp().name(), state.getProcessDefense(),
                maxGuardDefense(gameContext, nodeState.getNodeId()), round));
        trimOldGuards(gameContext, state.getCamp().name());
        state.setState("IDLE");
        addEvent(roundEvents, round, "GUARD_SET")
                .put("playerId", state.getPlayerId())
                .put("nodeId", nodeState.getNodeId())
                .put("defense", state.getProcessDefense());
    }

    private void completeClearObstacle(GameContext gameContext, LycheeTeamState state, int round,
                                       LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(state.getProcessTargetNodeId());
        if (nodeState == null) {
            addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
            state.setState("IDLE");
            return;
        }
        if (!nodeState.isHasObstacle()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "OBSTACLE_NOT_FOUND");
            state.setState("IDLE");
            return;
        }
        // 当前每队只有一个主读条，frozenGoodFruit 即为本次 CLEAR 的待支付成本。
        int cost = state.getFrozenGoodFruit();
        state.setGoodFruit(Math.max(0, state.getGoodFruit() - cost));
        nodeState.setHasObstacle(false);
        nodeState.setObstacleType(null);
        state.setState("IDLE");
        addEvent(roundEvents, round, "OBSTACLE_CLEAR")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", nodeState.getNodeId())
                .put("action", ActionType.CLEAR.name());
    }

    private void trimOldGuards(GameContext gameContext, String teamId) {
        List<LycheeNodeState> activeGuards = matchState(gameContext).getNodes().values().stream()
                .filter(node -> node.getGuard() != null && node.getGuard().isActive())
                .filter(node -> Objects.equals(node.getGuard().getOwnerTeamId(), teamId))
                .sorted(Comparator.comparingInt((LycheeNodeState node) -> node.getGuard().getCompleteRound())
                        .thenComparing(LycheeNodeState::getNodeId))
                .collect(Collectors.toList());
        int maxGuard = ruleSet(gameContext).getGuard().getMaxGuardPerTeam();
        while (activeGuards.size() > maxGuard) {
            LycheeNodeState removed = activeGuards.remove(0);
            removed.setGuard(null);
        }
    }

    private void deliver(GameContext gameContext, LycheeTeamState state, int round, LycheeRoundEvents roundEvents) {
        GameMapNode node = findNode(getStartMap(gameContext), state.getCurrentNodeId()).orElse(null);
        if (node == null || !node.isTerminal()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "DELIVER_NOT_AT_TERMINAL");
            log.warn("交付失败：playerId={} currentNode={}", state.getPlayerId(), state.getCurrentNodeId());
            return;
        }
        if (!state.isVerified()) {
            addInvalidEvent(gameContext, roundEvents, round, state, "DELIVER_NOT_VERIFIED");
            log.warn("交付失败，未完成宫门验核：playerId={} currentNode={}",
                    state.getPlayerId(), state.getCurrentNodeId());
            return;
        }
        state.setDelivered(true);
        state.setState("DELIVERED");
        state.setDeliverRound(round);
        completeAutoTasks(gameContext, state, state.getCurrentNodeId(), "DELIVER_FRESHNESS_CHECK", round, roundEvents);
        calculateScore(gameContext, state, round);
        addEvent(roundEvents, round, "DELIVER_SUCCESS")
                .put("playerId", state.getPlayerId())
                .put("goodFruit", state.getGoodFruit())
                .put("freshness", state.getFreshness())
                .put("score", state.getTotalScore());
        log.info("交付成功：playerId={}, goodFruit={}, freshness={}, score={}",
                state.getPlayerId(), state.getGoodFruit(), state.getFreshness(), state.getTotalScore());
    }

    private void applyFreshnessLoss(GameContext gameContext, LycheeTeamState state, boolean movingThisRound, int round,
                                    LycheeRoundEvents roundEvents) {
        if (state.isDelivered()) {
            return;
        }
        double before = state.getFreshness();
        LycheeRuleConfig ruleConfig = ruleConfig(gameContext);
        double loss = movingThisRound ? routeFreshnessLoss(gameContext, state.getRouteType())
                : stateFreshnessLoss(gameContext, state);
        loss = loss * weatherFreshnessMultiplier(gameContext, round) * buffFreshnessMultiplier(state);
        state.setFreshness(Math.max(0.0D, before - loss));
        addEvent(roundEvents, round, "FRESHNESS_DROP")
                .put("playerId", state.getPlayerId())
                .put("before", before)
                .put("after", state.getFreshness())
                .put("loss", loss);
        while (state.getNextFreshnessThreshold() > 0
                && state.getFreshness() < state.getNextFreshnessThreshold()
                && state.getGoodFruit() > 0) {
            int threshold = state.getNextFreshnessThreshold();
            int availableGoodFruit = Math.max(0, state.getGoodFruit() - state.getFrozenGoodFruit());
            boolean consumedFrozenCost = availableGoodFruit <= 0 && state.getFrozenGoodFruit() > 0;
            state.setGoodFruit(Math.max(0, state.getGoodFruit() - 1));
            if (consumedFrozenCost) {
                state.setFrozenGoodFruit(Math.max(0, state.getFrozenGoodFruit() - 1));
            }
            state.setBadFruit(state.getBadFruit() + 1);
            state.setNextFreshnessThreshold(nextFreshnessThreshold(gameContext, threshold));
            addEvent(roundEvents, round, "GOOD_TO_BAD")
                    .put("playerId", state.getPlayerId())
                    .put("threshold", threshold)
                    .put("goodFruit", state.getGoodFruit())
                    .put("badFruit", state.getBadFruit())
                    .put("consumedFrozenCost", consumedFrozenCost);
            if (consumedFrozenCost) {
                bankruptFrozenProcess(state, threshold, round, roundEvents);
            }
            log.info("鲜度跌破阈值，好果转坏果：playerId={}, threshold={}, good={}, bad={}",
                    state.getPlayerId(), threshold, state.getGoodFruit(), state.getBadFruit());
        }
    }

    private void bankruptFrozenProcess(LycheeTeamState state, int threshold, int round,
                                       LycheeRoundEvents roundEvents) {
        if (state.getCurrentProcessType() == null) {
            state.setFrozenGoodFruit(0);
            return;
        }
        String processType = state.getCurrentProcessType();
        String targetNodeId = state.getProcessTargetNodeId();
        // 当前版本每队同一时刻只有一个主读条；冻结成本被清算时直接中断该读条。
        state.setState("COST_BANKRUPT");
        state.setCurrentProcessType(null);
        state.setProcessTargetNodeId(null);
        state.setProcessRemainingRound(0);
        state.setProcessTotalRound(0);
        state.setProcessResourceType(null);
        state.setProcessTaskId(null);
        state.setProcessDefense(0);
        state.setFrozenGoodFruit(0);
        addEvent(roundEvents, round, "COST_BANKRUPT")
                .put("playerId", state.getPlayerId())
                .put("processType", processType)
                .put("targetNodeId", targetNodeId)
                .put("threshold", threshold);
    }

    private int firstFreshnessThreshold(GameContext gameContext) {
        List<Integer> thresholds = ruleSet(gameContext).getFreshness().getThresholds();
        if (thresholds == null || thresholds.isEmpty()) {
            return 90;
        }
        return thresholds.get(0);
    }

    private int nextFreshnessThreshold(GameContext gameContext, int currentThreshold) {
        List<Integer> thresholds = ruleSet(gameContext).getFreshness().getThresholds();
        if (thresholds == null || thresholds.isEmpty()) {
            return 0;
        }
        for (int i = 0; i < thresholds.size(); i++) {
            if (thresholds.get(i) == currentThreshold) {
                return i + 1 < thresholds.size() ? thresholds.get(i + 1) : 0;
            }
        }
        return 0;
    }

    private double routeFreshnessLoss(GameContext gameContext, String routeType) {
        String safeRouteType = Objects.toString(routeType, "");
        return ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault(safeRouteType,
                ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault("DEFAULT_MOVE", 0.0D));
    }

    private double stateFreshnessLoss(GameContext gameContext, LycheeTeamState state) {
        String stateName = Objects.toString(state.getState(), "WAITING");
        return ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault(stateName,
                ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault("WAITING", 0.0D));
    }

    private double buffFreshnessMultiplier(LycheeTeamState state) {
        return state.getBuffs().stream()
                .mapToDouble(LycheeBuffState::getFreshnessMultiplier)
                .reduce(1.0D, (left, right) -> left * right);
    }

    private void tickBuffs(GameContext gameContext) {
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            state.getBuffs().forEach(buff -> buff.setRemainingRound(buff.getRemainingRound() - 1));
            state.getBuffs().removeIf(buff -> buff.getRemainingRound() <= 0);
        }
    }

    private double weatherMoveMultiplier(GameContext gameContext, String routeType, int round) {
        String safeRouteType = Objects.toString(routeType, "");
        return activeWeather(gameContext, round)
                .stream()
                .mapToDouble(weather -> weather.getRouteCostMultiplier().getOrDefault(safeRouteType, 1.0D))
                .reduce(1.0D, (left, right) -> left * right);
    }

    private double weatherFreshnessMultiplier(GameContext gameContext, int round) {
        return activeWeather(gameContext, round)
                .stream()
                .mapToDouble(LycheeWeatherEvent::getFreshnessMultiplier)
                .reduce(1.0D, (left, right) -> left * right);
    }

    private List<LycheeWeatherEvent> activeWeather(GameContext gameContext, int round) {
        return matchState(gameContext).getWeatherEvents()
                .stream()
                .filter(weather -> weather.isActive(round))
                .collect(Collectors.toList());
    }

    private Set<Integer> createResourceContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                                int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> claims = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.CLAIM_RESOURCE) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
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
            LycheeMatchState matchState = matchState(gameContext);
            int sequence = matchState.getContestSequence() + 1;
            matchState.setContestSequence(sequence);
            contest.setContestId(String.format("C_%03d_%03d", round, sequence));
            contest.setContestType("RESOURCE");
            contest.setTargetNodeId(first.getTargetNodeId());
            contest.setResourceType(first.getResourceType());
            contest.setTotalRounds(ruleSet(gameContext).getWindow().getTotalRounds());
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

    private String validResourceClaimTarget(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        if (state == null || action == null || action.getResourceType() == null) {
            return null;
        }
        String targetNodeId = action.getTargetNodeId();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId()) || !canWindowAt(gameContext, targetNodeId)) {
            return null;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || nodeState.getResourceStock().getOrDefault(action.getResourceType(), 0) <= 0) {
            return null;
        }
        return targetNodeId;
    }

    private Set<Integer> createTaskContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                            int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> taskClaims = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.CLAIM_TASK) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            LycheeTaskState task = validTaskClaimForContest(gameContext, state, action, round).orElse(null);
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
            LycheeTaskState task = findTask(gameContext, entry.getKey()).orElse(null);
            if (task == null) {
                continue;
            }
            LycheeContestState contest = createContest(gameContext, round, "TASK", task.getNodeId(), null);
            contest.setTaskId(task.getTaskId());
            for (GameActions actions : entry.getValue()) {
                addContestPlayer(gameContext, contest, actions.getPlayerId());
                contestedPlayers.add(actions.getPlayerId());
            }
            matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId())
                    .put("taskId", contest.getTaskId());
        }
        return contestedPlayers;
    }

    private Optional<LycheeTaskState> validTaskClaimForContest(GameContext gameContext, LycheeTeamState state,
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

    private Set<Integer> createObstacleContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                                int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> clears = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.CLEAR) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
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
            matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId());
        }
        return contestedPlayers;
    }

    private String validObstacleClearTarget(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        if (state == null || action == null
                || !ruleSet(gameContext).getObstacles().getClearActions().contains(ActionType.CLEAR.name())) {
            return null;
        }
        String targetNodeId = action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        LycheeNodeState target = matchState(gameContext).getNodes().get(targetNodeId);
        if (target == null || !target.isHasObstacle()) {
            return null;
        }
        if (!Objects.equals(state.getCurrentNodeId(), targetNodeId)
                && !findEdge(getStartMap(gameContext), state.getCurrentNodeId(), targetNodeId).isPresent()) {
            return null;
        }
        return targetNodeId;
    }

    private boolean hasTaskStartCost(LycheeTeamState state, LycheeRuleSet.TaskTemplateRule template) {
        if (template == null || template.getRequiredResourceTypes().isEmpty()) {
            return true;
        }
        return template.getRequiredResourceTypes()
                .stream()
                .anyMatch(resourceType -> state.getResources().getOrDefault(resourceType, 0) > 0);
    }

    private Set<Integer> createGateContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                            int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> verifies = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.VERIFY_GATE) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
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
            matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId());
        }
        return contestedPlayers;
    }

    private Set<Integer> createDockContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                            int round, LycheeRoundEvents roundEvents) {
        Map<String, List<GameActions>> boards = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || !isProcessAction(action.getAction())) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            String targetNodeId = processTargetNodeId(gameContext, state, action);
            LycheeNodeState nodeState = targetNodeId == null ? null : matchState(gameContext).getNodes().get(targetNodeId);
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
            matchState(gameContext).getActiveContests().add(contest);
            addEvent(roundEvents, round, "WINDOW_CONTEST_START")
                    .put("contestId", contest.getContestId())
                    .put("contestType", contest.getContestType())
                    .put("targetNodeId", contest.getTargetNodeId());
        }
        return contestedPlayers;
    }

    private boolean isDockWindowProcessType(GameContext gameContext, String processType) {
        List<String> configuredTypes = ruleSet(gameContext).getWindow().getDockProcessTypes();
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
        return findNode(getStartMap(gameContext), targetNodeId)
                .filter(this::isGateNode)
                .map(GameMapNode::getNodeId)
                .orElse(null);
    }

    private Set<Integer> createPassContests(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                            int round, LycheeRoundEvents roundEvents) {
        Set<Integer> contestedPlayers = new HashSet<>();
        for (GameActions actions : actionMap.values()) {
            RoleAction action = firstAction(actions);
            if (action == null || action.getAction() != ActionType.FORCED_PASS) {
                continue;
            }
            LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            String targetNodeId = action.getTargetNodeId();
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(targetNodeId);
            if (attacker == null || targetNodeId == null || !isBlockedByEnemyGuard(attacker, nodeState, roundEvents)
                    || isForcedPassRepeat(attacker, targetNodeId) || !canWindowAt(gameContext, targetNodeId)) {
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
            matchState(gameContext).getActiveContests().add(contest);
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

    private LycheeContestState createContest(GameContext gameContext, int round, String contestType,
                                             String targetNodeId, String resourceType) {
        LycheeMatchState matchState = matchState(gameContext);
        int sequence = matchState.getContestSequence() + 1;
        matchState.setContestSequence(sequence);
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId(String.format("C_%03d_%03d", round, sequence));
        contest.setContestType(contestType);
        contest.setTargetNodeId(targetNodeId);
        contest.setResourceType(resourceType);
        contest.setTotalRounds(ruleSet(gameContext).getWindow().getTotalRounds());
        contest.setDeadlineRound(round + 1);
        return contest;
    }

    private boolean canWindowAt(GameContext gameContext, String nodeId) {
        return Optional.ofNullable(matchState(gameContext).getNodes().get(nodeId))
                .map(LycheeNodeState::isCanWindow)
                .orElse(true);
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
        return getTeamStates(gameContext).stream()
                .filter(state -> Objects.equals(state.getCamp().name(), teamId))
                .findFirst();
    }

    private boolean isForcedPassRepeat(LycheeTeamState state, String targetNodeId) {
        return Objects.equals(state.getLastForcedPassNodeId(), targetNodeId)
                && Objects.equals(state.getCurrentNodeId(), targetNodeId);
    }

    private void resolveWindowCards(GameContext gameContext, Map<Integer, GameActions> actionMap, int round,
                                    LycheeRoundEvents roundEvents) {
        // 严格三拍窗口：到 deadline 才揭示本拍，未出牌或成本不足都按 ABSTAIN。
        for (LycheeContestState contest : matchState(gameContext).getActiveContests()) {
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

    private int consumeBreakOrderWindowPointBonus(GameContext gameContext, LycheeTeamState state, GameActions actions,
                                                  LycheeContestState contest, String card,
                                                  LycheeRoundEvents roundEvents, int round) {
        if ("ABSTAIN".equals(card) || !hasWindowCardAction(actions, contest)) {
            return 0;
        }
        RoleAction cardAction = windowCardAction(actions, contest).orElse(null);
        LycheeRuleSet.RushTacticRule breakOrder = consumeBreakOrder(gameContext, state, cardAction, ActionType.WINDOW_CARD,
                round, roundEvents);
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
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_CONFLICT");
            return "ABSTAIN";
        }
        String card = cards.isEmpty() ? "ABSTAIN" : Objects.toString(cards.get(0).getCard(), "ABSTAIN");
        if (!isKnownWindowCard(gameContext, card)) {
            addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return "ABSTAIN";
        }
        int costCount = payCardCost(gameContext, state, card);
        if (costCount < 0) {
            addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return "ABSTAIN";
        }
        recordWindowCost(contest, state, costCount);
        return card;
    }

    private boolean isKnownWindowCard(GameContext gameContext, String card) {
        if ("ABSTAIN".equals(card)) {
            return true;
        }
        return ruleSet(gameContext).getWindow().getBeats().containsKey(card);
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
            if (hasHorseBuff(state)) {
                return 0;
            }
            if (state.getResources().getOrDefault("FAST_HORSE", 0) > 0) {
                decrementResource(state.getResources(), "FAST_HORSE", 1);
                return 1;
            }
            if (state.getResources().getOrDefault("SHORT_HORSE", 0) > 0) {
                decrementResource(state.getResources(), "SHORT_HORSE", 1);
                return 1;
            }
            return -1;
        }
        if ("YAN_DIE".equals(card)) {
            if (consumeResourceByEffect(gameContext, state, "WINDOW_COST")) {
                return 1;
            }
            if (state.getResources().getOrDefault("PASS_TOKEN", 0) > 0) {
                decrementResource(state.getResources(), "PASS_TOKEN", 1);
                return 1;
            }
            if (state.getResources().getOrDefault("OFFICIAL_PERMIT", 0) > 0) {
                decrementResource(state.getResources(), "OFFICIAL_PERMIT", 1);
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

    private boolean consumeResourceByEffect(GameContext gameContext, LycheeTeamState state, String effectType) {
        for (Map.Entry<String, Integer> entry : state.getResources().entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            LycheeRuleSet.ResourceEffect effect = ruleSet(gameContext).getResourceEffects().get(entry.getKey());
            if (effect != null && Objects.equals(effectType, effect.getEffectType())) {
                decrementResource(state.getResources(), entry.getKey(), 1);
                return true;
            }
        }
        return false;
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
        Map<String, List<String>> beats = ruleSet(gameContext).getWindow().getBeats();
        if (beats.getOrDefault(redCard, Collections.emptyList()).contains(blueCard)) {
            return "RED";
        }
        if (beats.getOrDefault(blueCard, Collections.emptyList()).contains(redCard)) {
            return "BLUE";
        }
        return "DRAW";
    }

    private void finishContest(GameContext gameContext, LycheeContestState contest, LycheeTeamState red,
                               LycheeTeamState blue, int round, LycheeRoundEvents roundEvents) {
        finishContest(gameContext, contest, red, blue, round, roundEvents, null);
    }

    private void finishContest(GameContext gameContext, LycheeContestState contest, LycheeTeamState red,
                               LycheeTeamState blue, int round, LycheeRoundEvents roundEvents,
                               String forcedWinnerTeamId) {
        // 窗口只决定胜负；具体后果按争夺类型分发，避免卡牌逻辑和业务结果耦合。
        contest.setResolved(true);
        if (forcedWinnerTeamId != null) {
            contest.setWinnerTeamId(forcedWinnerTeamId);
        } else {
            applyDockRightBonus(gameContext, contest, red, round, roundEvents);
            applyDockRightBonus(gameContext, contest, blue, round, roundEvents);
            if (contest.getRedPoint() > contest.getBluePoint()) {
                contest.setWinnerTeamId("RED");
            } else if (contest.getBluePoint() > contest.getRedPoint()) {
                contest.setWinnerTeamId("BLUE");
            } else {
                contest.setWinnerTeamId(tieBreak(contest, red, blue));
            }
            recordEffectiveWindowSignals(gameContext, contest, round, roundEvents);
            if ("DRAW".equals(contest.getWinnerTeamId())) {
                applyExtremeTie(gameContext, contest, red, blue, round, roundEvents);
            }
        }
        if (!"DRAW".equals(contest.getWinnerTeamId()) && "RESOURCE".equals(contest.getContestType())) {
            LycheeTeamState winner = "RED".equals(contest.getWinnerTeamId()) ? red : blue;
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null
                    && nodeState.getResourceStock().getOrDefault(contest.getResourceType(), 0) > 0) {
                decrementResource(nodeState.getResourceStock(), contest.getResourceType(), 1);
                incrementResource(winner.getResources(), contest.getResourceType(), 1);
                completeResourceWindowTasks(gameContext, winner, contest, round, roundEvents);
            }
        } else if ("GATE".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            if (winner != null && !winner.isVerified()) {
                int verifyRound = verifyGateRound(gameContext, contest.getTargetNodeId(), null);
                queueProcess(winner, "VERIFY_GATE", contest.getTargetNodeId(), verifyRound);
                addEvent(roundEvents, round, "GATE_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId());
            }
        } else if ("TASK".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeTaskState task = findTask(gameContext, contest.getTaskId()).orElse(null);
            if (winner != null && task != null && task.isActive() && !task.isCompleted()) {
                LycheeRuleSet.TaskTemplateRule template = taskTemplateRule(gameContext, task).orElse(null);
                if (canStartTask(gameContext, winner, task, template) && consumeTaskStartCost(winner, template)) {
                    winner.setProcessTaskId(task.getTaskId());
                    queueProcess(winner, "CLAIM_TASK", task.getNodeId(), task.getProcessRound());
                    addEvent(roundEvents, round, "TASK_CONTEST_WIN")
                            .put("contestId", contest.getContestId())
                            .put("playerId", winner.getPlayerId())
                            .put("taskId", task.getTaskId())
                            .put("targetNodeId", task.getNodeId());
                }
            }
        } else if ("OBSTACLE".equals(contest.getContestType())) {
            LycheeTeamState winner = contestWinnerState(contest, red, blue);
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(contest.getTargetNodeId());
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
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (winner != null && nodeState != null && nodeState.getProcessType() != null) {
                String processType = nodeState.getProcessType();
                int processTotalRound = processRound(gameContext, contest.getTargetNodeId(), processType,
                        nodeState.getProcessRound(), round);
                queueProcess(winner, processType, contest.getTargetNodeId(), processTotalRound);
                completeDockWindowTasks(gameContext, winner, contest, round, roundEvents);
                addEvent(roundEvents, round, "DOCK_CONTEST_WIN")
                        .put("contestId", contest.getContestId())
                        .put("playerId", winner.getPlayerId())
                        .put("targetNodeId", contest.getTargetNodeId())
                        .put("processType", processType);
            }
        } else if ("PASS".equals(contest.getContestType())) {
            LycheeTeamState attacker = gameContext.getBean(LycheeTeamState.class, contest.getInitiatorPlayerId()).orElse(null);
            if (attacker != null && Objects.equals(attacker.getCamp().name(), contest.getWinnerTeamId())) {
                LycheeNodeState nodeState = matchState(gameContext).getNodes().get(contest.getTargetNodeId());
                if (nodeState != null) {
                    int tax = forcedPassTax(gameContext, nodeState);
                    queueProcess(attacker, "FORCED_PASS", contest.getTargetNodeId(), tax);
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

    private void recordEffectiveWindowSignals(GameContext gameContext, LycheeContestState contest, int round,
                                              LycheeRoundEvents roundEvents) {
        if (contest.getRedCostCount() <= 0 || contest.getBlueCostCount() <= 0) {
            return;
        }
        LycheeNodeState nodeState = matchState(gameContext).getNodes().get(contest.getTargetNodeId());
        if (nodeState == null) {
            return;
        }
        // 有效窗口定义为双方都非弃权且都实际付出成本；KEY_PASS 要纳入破关悬赏交火计数。
        recordKeyPassCombat(gameContext, nodeState, round, roundEvents);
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
            recordGuardBlock(gameContext, nodeState, round, roundEvents);
        }
    }

    private void applyDockRightBonus(GameContext gameContext, LycheeContestState contest, LycheeTeamState state,
                                     int round, LycheeRoundEvents roundEvents) {
        if (!"DOCK".equals(contest.getContestType()) || state == null) {
            return;
        }
        Map.Entry<String, LycheeRuleSet.ResourceEffect> dockRight = findConsumableResourceEffect(gameContext, state, "DOCK_RIGHT")
                .orElse(null);
        if (dockRight == null) {
            return;
        }
        int bonus = Math.max(0, dockRight.getValue().getDockContestPointBonus());
        if (bonus <= 0) {
            return;
        }
        decrementResource(state.getResources(), dockRight.getKey(), 1);
        if (state.getCamp() == CampType.RED) {
            contest.setRedPoint(contest.getRedPoint() + bonus);
        } else if (state.getCamp() == CampType.BLUE) {
            contest.setBluePoint(contest.getBluePoint() + bonus);
        }
        addEvent(roundEvents, round, "DOCK_RIGHT_USE")
                .put("contestId", contest.getContestId())
                .put("playerId", state.getPlayerId())
                .put("resourceType", dockRight.getKey())
                .put("pointBonus", bonus)
                .put("redPoint", contest.getRedPoint())
                .put("bluePoint", contest.getBluePoint());
    }

    private Optional<Map.Entry<String, LycheeRuleSet.ResourceEffect>> findConsumableResourceEffect(
            GameContext gameContext, LycheeTeamState state, String effectType) {
        for (Map.Entry<String, Integer> entry : state.getResources().entrySet()) {
            if (entry.getValue() == null || entry.getValue() <= 0) {
                continue;
            }
            LycheeRuleSet.ResourceEffect effect = ruleSet(gameContext).getResourceEffects().get(entry.getKey());
            if (effect != null && Objects.equals(effectType, effect.getEffectType())) {
                return Optional.of(new java.util.AbstractMap.SimpleImmutableEntry<>(entry.getKey(), effect));
            }
        }
        return Optional.empty();
    }

    private void applyExtremeTie(GameContext gameContext, LycheeContestState contest, LycheeTeamState red,
                                 LycheeTeamState blue, int round, LycheeRoundEvents roundEvents) {
        String policy = extremeTiePolicy(gameContext, contest.getContestType());
        if ("RESOURCE".equals(contest.getContestType())) {
            LycheeNodeState nodeState = matchState(gameContext).getNodes().get(contest.getTargetNodeId());
            if (nodeState != null) {
                decrementResource(nodeState.getResourceStock(), contest.getResourceType(), 1);
            }
            queueRest(red, 3);
            queueRest(blue, 3);
        } else if ("TASK".equals(contest.getContestType())) {
            findTask(gameContext, contest.getTaskId()).ifPresent(task -> {
                task.setActive(false);
                task.setFailed(true);
            });
            queueRest(red, 5);
            queueRest(blue, 5);
        } else if ("PASS".equals(contest.getContestType())) {
            grantPassRight(red, contest.getTargetNodeId());
            grantPassRight(blue, contest.getTargetNodeId());
            queueRest(red, 5);
            queueRest(blue, 5);
        } else {
            queueRest(red, 5);
            queueRest(blue, 5);
        }
        addEvent(roundEvents, round, "WINDOW_EXTREME_TIE")
                .put("contestId", contest.getContestId())
                .put("contestType", contest.getContestType())
                .put("policy", policy)
                .put("targetNodeId", contest.getTargetNodeId());
    }

    private String extremeTiePolicy(GameContext gameContext, String contestType) {
        String configured = ruleSet(gameContext).getWindow().getExtremeTie().get(contestType);
        if (configured != null && !configured.trim().isEmpty()) {
            return configured;
        }
        if ("RESOURCE".equals(contestType)) {
            return "RESOURCE_DESTROY_REST_3";
        }
        if ("PASS".equals(contestType)) {
            return "REST_5_BOTH_PASS_RIGHT";
        }
        return "REST_5_CANCEL";
    }

    private void queueRest(LycheeTeamState state, int round) {
        if (state != null) {
            queueProcess(state, "RESTING", state.getCurrentNodeId(), round);
        }
    }

    private void grantPassRight(LycheeTeamState state, String targetNodeId) {
        if (state != null) {
            state.setForcedPassReadyNodeId(targetNodeId);
            state.setLastForcedPassNodeId(targetNodeId);
        }
    }

    private void completeResourceWindowTasks(GameContext gameContext, LycheeTeamState winner,
                                             LycheeContestState contest, int round,
                                             LycheeRoundEvents roundEvents) {
        List<LycheeTaskState> tasks = matchState(gameContext).getTasks()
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

    private void completeDockWindowTasks(GameContext gameContext, LycheeTeamState winner,
                                         LycheeContestState contest, int round,
                                         LycheeRoundEvents roundEvents) {
        List<LycheeTaskState> tasks = matchState(gameContext).getTasks()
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

    private boolean isContesting(GameContext gameContext, LycheeTeamState state) {
        return matchState(gameContext).getActiveContests().stream()
                .filter(contest -> !contest.isResolved())
                .anyMatch(contest -> contest.getRedPlayerId() == state.getPlayerId()
                        || contest.getBluePlayerId() == state.getPlayerId());
    }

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

    private void startProcess(GameContext gameContext, LycheeTeamState state, String processType,
                              String targetNodeId, int totalRound, int round, LycheeRoundEvents roundEvents) {
        int safeTotalRound = Math.max(1, totalRound);
        state.setCurrentProcessType(processType);
        state.setProcessTargetNodeId(targetNodeId);
        state.setProcessTotalRound(safeTotalRound);
        state.setProcessRemainingRound(safeTotalRound);
        advanceProcess(gameContext, state, round, roundEvents);
    }

    private void queueProcess(LycheeTeamState state, String processType, String targetNodeId, int totalRound) {
        int safeTotalRound = Math.max(1, totalRound);
        state.setCurrentProcessType(processType);
        state.setProcessTargetNodeId(targetNodeId);
        state.setProcessTotalRound(safeTotalRound);
        state.setProcessRemainingRound(safeTotalRound);
        state.setState(processStateName(processType));
    }

    private void incrementResource(Map<String, Integer> resources, String resourceType, int amount) {
        resources.put(resourceType, resources.getOrDefault(resourceType, 0) + amount);
    }

    private void decrementResource(Map<String, Integer> resources, String resourceType, int amount) {
        resources.put(resourceType, Math.max(0, resources.getOrDefault(resourceType, 0) - amount));
    }

    private void calculateScore(GameContext gameContext, LycheeTeamState state, int round) {
        // 结算分保持分项可解释：基础交付、果量、鲜度、时间、任务/悬赏、罚分分别记录。
        int durationRound = Optional.ofNullable(gameContext.getBean(GameConfig.class).orElse(null))
                .map(GameConfig::getRuntimeSettings)
                .map(RuntimeSettings::getMaxTime)
                .orElse(600);
        if (durationRound <= 0) {
            durationRound = 600;
        }
        LycheeScoreDetail scoreDetail = new LycheeScoreDetail();
        LycheeRuleSet ruleSet = ruleSet(gameContext);
        LycheeRuleSet.ScoringRules scoring = ruleSet.getScoring();
        scoreDetail.setDelivery(scoring.getDeliveryScore());
        scoreDetail.setGoodFruit((int) Math.floor(state.getGoodFruit()
                / (double) Math.max(1, ruleSet.getInitial().getGoodFruit()) * scoring.getGoodFruitScore()));
        scoreDetail.setFreshness((int) Math.floor(state.getFreshness()
                / Math.max(1.0D, ruleSet.getInitial().getFreshness()) * scoring.getFreshnessScore()));
        scoreDetail.setTime((int) Math.floor(Math.max(0, durationRound - round)
                / (double) durationRound * scoring.getTimeScore()));
        scoreDetail.setTasks(cappedTaskScore(gameContext, state));
        scoreDetail.setBounty(cappedBountyScore(gameContext, state));
        scoreDetail.setPenalty(state.getPenaltyScore());
        scoreDetail.setTotal(Math.max(0, scoreDetail.getDelivery() + scoreDetail.getGoodFruit()
                + scoreDetail.getFreshness() + scoreDetail.getTime() + scoreDetail.getTasks()
                + scoreDetail.getBounty() - scoreDetail.getPenalty()));
        state.setScoreDetail(scoreDetail);
        state.setTotalScore(scoreDetail.getTotal());
    }

    private void applyIllegalPenalty(GameContext gameContext, LycheeTeamState state) {
        state.setIllegalActionCount(state.getIllegalActionCount() + 1);
        LycheeRuleSet.PenaltyRules penalty = ruleSet(gameContext).getPenalty();
        int chargeableCount = Math.max(0, state.getIllegalActionCount() - Math.max(0, penalty.getIllegalFreeCount()));
        int illegalPenalty = Math.min(Math.max(0, penalty.getIllegalPenaltyCap()),
                chargeableCount * Math.max(0, penalty.getIllegalPenaltyPerAction()));
        state.setIllegalPenaltyScore(illegalPenalty);
        refreshPenaltyScore(state);
        if (state.isDelivered()) {
            applyPenaltyToScoreDetail(state);
        }
    }

    private void refreshPenaltyScore(LycheeTeamState state) {
        state.setPenaltyScore(state.getIllegalPenaltyScore() + state.getPostDeliverPenaltyScore());
    }

    private void applyPenaltyToScoreDetail(LycheeTeamState state) {
        LycheeScoreDetail scoreDetail = state.getScoreDetail();
        if (scoreDetail == null) {
            return;
        }
        scoreDetail.setPenalty(state.getPenaltyScore());
        scoreDetail.setTotal(Math.max(0, scoreDetail.getDelivery() + scoreDetail.getGoodFruit()
                + scoreDetail.getFreshness() + scoreDetail.getTime() + scoreDetail.getTasks()
                + scoreDetail.getBounty() - scoreDetail.getPenalty()));
        state.setTotalScore(scoreDetail.getTotal());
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

    private int cappedTaskScore(GameContext gameContext, LycheeTeamState state) {
        int cap = Math.max(0, ruleSet(gameContext).getScoring().getTaskScoreCap());
        return Math.min(cap, Math.max(0, state.getTaskScore()));
    }

    private int cappedBountyScore(GameContext gameContext, LycheeTeamState state) {
        int cap = Math.max(0, ruleSet(gameContext).getScoring().getBountyScoreCap());
        return Math.min(cap, Math.max(0, state.getBountyScore()));
    }

    private void syncPlayerMetadata(GameContext gameContext, LycheeTeamState state) {
        gameContext.getBean(GamePlayerMetadata.class, state.getPlayerId()).ifPresent(player -> {
            player.setOnline(state.isOnline());
            player.setSupplies(state.getTotalScore());
            player.setMorale(state.getGoodFruit());
        });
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

    private void addInvalidEvent(GameContext gameContext, LycheeRoundEvents roundEvents, int round,
                                 LycheeTeamState state, String errorCode) {
        applyIllegalPenalty(gameContext, state);
        addEvent(roundEvents, round, "INVALID_ACTION")
                .put("playerId", state.getPlayerId())
                .put("errorCode", errorCode)
                .put("illegalActionCount", state.getIllegalActionCount())
                .put("penaltyScore", state.getPenaltyScore());
    }

    public static LycheeMatchState matchState(GameContext gameContext) {
        return gameContext.getRequiredBean(LycheeMatchState.class);
    }

    public static GameStartMap getStartMap(GameContext gameContext) {
        GameMap gameMap = gameContext.getRequiredBean(GameBattlefield.class).getGameMap();
        if (gameMap instanceof GenericGameMap) {
            GameStartMap startMap = ((GenericGameMap) gameMap).getGameStartMap();
            if (startMap != null) {
                return startMap;
            }
        }
        throw new GameException("GameStartMap has not be loaded.");
    }

    public static List<LycheeTeamState> getTeamStates(GameContext gameContext) {
        return gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .sorted(Comparator.comparingInt(LycheeTeamState::getPlayerId))
                .collect(Collectors.toList());
    }

    public static GameMapNode findStartNode(GameStartMap map) {
        return map.getNodes()
                .stream()
                .filter(GameMapNode::isStart)
                .findFirst()
                .orElseGet(() -> map.getNodes().stream().findFirst()
                        .orElseThrow(() -> new GameException("Map nodes can't be empty.")));
    }

    public static Optional<GameMapNode> findNode(GameStartMap map, String nodeId) {
        return map.getNodes().stream().filter(node -> Objects.equals(node.getNodeId(), nodeId)).findFirst();
    }

    public static Optional<GameMapEdge> findEdge(GameStartMap map, String fromNodeId, String toNodeId) {
        return map.getEdges().stream().filter(edge -> edge.matches(fromNodeId, toNodeId)).findFirst();
    }

    public static boolean isRushPhase(GameContext gameContext, int round) {
        if (gameContext.getBean(LycheeMatchState.class).map(LycheeMatchState::isRushActive).orElse(false)) {
            return true;
        }
        return rushTriggerConditionMet(gameContext, round);
    }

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

    private static boolean hasVerifiedOrDeliveredTeam(GameContext gameContext) {
        return getTeamStates(gameContext)
                .stream()
                .anyMatch(state -> state.isVerified() || state.isDelivered());
    }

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
                    .mapToInt(terminalNodeId -> theoreticalArrivalRound(gameContext, state.getCurrentNodeId(), terminalNodeId))
                    .min()
                    .orElse(Integer.MAX_VALUE);
            if (shortest <= threshold) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasTeamReachedRushGateRange(GameContext gameContext,
                                                       LycheeRuleSet.RushTriggerRules trigger) {
        GameStartMap map = getStartMap(gameContext);
        GameMapNode gate = findNode(map, trigger.getGateNodeId()).orElse(null);
        if (gate == null) {
            return false;
        }
        Set<String> excluded = new HashSet<>(trigger.getExcludedTriggerNodeIds());
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            if (state.isDelivered() || state.isRetired() || excluded.contains(state.getCurrentNodeId())) {
                continue;
            }
            GameMapNode current = findNode(map, state.getCurrentNodeId()).orElse(null);
            if (current != null && chebyshevDistance(current, gate) <= trigger.getGateChebyshevDistance()) {
                return true;
            }
        }
        return false;
    }

    private static int chebyshevDistance(GameMapNode from, GameMapNode to) {
        return Math.max(Math.abs(from.getX() - to.getX()), Math.abs(from.getY() - to.getY()));
    }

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
            replayPlayer.setScoreDetail(state.getScoreDetail());
            replayPlayer.setPenaltyScore(state.getPenaltyScore());
            replayPlayer.setBreakOrderReady(state.isBreakOrderReady());
            replayPlayers.add(replayPlayer);
        }
        return replayPlayers;
    }

    public static LycheeRuleConfig ruleConfig(GameContext gameContext) {
        return gameContext.getBean(GameConfig.class)
                .map(GameConfig::getLychee)
                .filter(Objects::nonNull)
                .orElseGet(LycheeRuleConfig::new);
    }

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
