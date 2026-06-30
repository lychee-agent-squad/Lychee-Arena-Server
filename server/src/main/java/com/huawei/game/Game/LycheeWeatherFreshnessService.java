package com.huawei.game.Game;

import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 鲜度衰减、临时路线系数与Buff时效的统一计算服务。
 */
@Slf4j
class LycheeWeatherFreshnessService {
    private final LycheeWeatherRegionService weatherRegionService = new LycheeWeatherRegionService();


    /**
     * 获取初始鲜度阈值。
     *
     * 规则阈值为空时默认返回 90，作为第一次由果实变坏的触发界限。
     */
    int firstFreshnessThreshold(GameContext gameContext) {
        List<Integer> thresholds = LycheeGameRoleKeeper.ruleSet(gameContext).getFreshness().getThresholds();
        if (thresholds == null || thresholds.isEmpty()) {
            return 90;
        }
        return thresholds.get(0);
    }

    /**
     * 每回合处理Buff剩余时长递减，并移除到期Buff。
     */
    void tickBuffs(GameContext gameContext) {
        for (LycheeTeamState state : LycheeGameRoleKeeper.getTeamStates(gameContext)) {
            state.getBuffs().forEach(buff -> buff.setRemainingRound(buff.getRemainingRound() - 1));
            state.getBuffs().removeIf(buff -> buff.getRemainingRound() <= 0);
        }
    }

    /**
     * 按天气规则周期性衰减据点守卫防御值。
     *
     * 当天气老化规则生效时，按照每个守卫完成回合与触发间隔执行扣减，并产生日志事件。
     */
    void weatherGuards(GameContext gameContext, int round, LycheeRoundEvents roundEvents) {
        com.huawei.game.config.LycheeRuleSet.GuardRules guardRules =
                LycheeGameRoleKeeper.ruleSet(gameContext).getGuard();
        int interval = Math.max(1, guardRules.getWeatheringIntervalRound());
        int loss = Math.max(0, guardRules.getWeatheringDefenseLoss());
        if (loss <= 0) {
            return;
        }
        for (LycheeNodeState nodeState : LycheeGameRoleKeeper.matchState(gameContext).getNodes().values()) {
            LycheeGuardState guard = nodeState.getGuard();
            if (guard == null || !guard.isActive()) {
                continue;
            }
            int elapsed = round - guard.getCompleteRound();
            int firstInterval = firstWeatheringInterval(nodeState, guard, interval);
            if (elapsed < firstInterval || (elapsed - firstInterval) % interval != 0) {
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

    private int firstWeatheringInterval(LycheeNodeState nodeState, LycheeGuardState guard, int defaultInterval) {
        if (nodeState != null && "KEY_PASS".equals(nodeState.getNodeType()) && initialDefense(guard) >= 4) {
            return Math.max(defaultInterval, 45);
        }
        return defaultInterval;
    }

    private int initialDefense(LycheeGuardState guard) {
        if (guard == null) {
            return 0;
        }
        return guard.getInitialDefense() > 0 ? guard.getInitialDefense() : guard.getDefense();
    }

    /**
     * 读取路线类型对应的基础鲜度/移动代价乘数。
     */
    static double routeCostMultiplier(GameContext gameContext, String routeType) {
        String safeRouteType = Objects.toString(routeType, "");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getRouteCost().getOrDefault(safeRouteType, 1.0D);
    }

    /**
     * 根据当前天气叠加路线移动代价乘数。
     */
    double weatherMoveMultiplier(GameContext gameContext, LycheeTeamState state, GameMapEdge edge, int round) {
        String safeRouteType = edge == null ? "" : Objects.toString(edge.getRouteType(), "");
        return activeWeather(gameContext, round)
                .stream()
                .filter(weather -> weatherRegionService.appliesToMovement(gameContext, state, edge, weather))
                .mapToDouble(weather -> weather.getRouteCostMultiplier().getOrDefault(safeRouteType, 1.0D))
                .reduce(1.0D, (left, right) -> left * right);
    }

    /**
     * 按天气叠加处理类动作耗时修正值，返回本次回合所有生效天气的增量和。
     */
    int processRoundAdd(GameContext gameContext, String processType, String nodeId, int round) {
        if (round <= 0 || processType == null) {
            return 0;
        }
        return activeWeather(gameContext, round)
                .stream()
                .filter(weather -> weatherRegionService.appliesToProcess(gameContext, weather, processType, nodeId))
                .mapToInt(weather -> weather.getProcessRoundAdd().getOrDefault(processType, 0))
                .sum();
    }

    /** 判断目标节点是否命中当前生效的指定天气。 */
    boolean activeWeatherTypeAtNode(GameContext gameContext, String weatherType, String nodeId, int round) {
        return weatherRegionService.activeWeatherTypeAtNode(gameContext, weatherType, nodeId, round,
                activeWeather(gameContext, round));
    }

    /**
     * 是否存在可用的骑兵速移类Buff（快马/短驿）。
     */
    boolean hasHorseBuff(LycheeTeamState state) {
        return currentHorseBuff(state) != null;
    }

    /**
     * 获取当前有效的骑兵类Buff，返回第一条匹配结果。
     */
    LycheeBuffState currentHorseBuff(LycheeTeamState state) {
        return state.getBuffs().stream().filter(buff -> "FAST_HORSE".equals(buff.getType())
                || "SHORT_HORSE".equals(buff.getType()))
                .findFirst()
                .orElse(null);
    }

    /**
     * 获取当前回合生效中的天气列表。
     */
    List<LycheeWeatherEvent> activeWeather(GameContext gameContext, int round) {
        return LycheeGameRoleKeeper.matchState(gameContext).getWeatherEvents()
                .stream()
                .filter(weather -> weather.isActive(round))
                .collect(Collectors.toList());
    }

    /**
     * 计算并应用鲜度衰减。
     *
     * 如果回合未移动则按状态衰减，否则按路径衰减；
     * 再结合天气和Buff倍率。衰减后可能触发一次或多次“鲜度阈值穿越”，逐级坏果和冻结果处理。
     */
    void applyFreshnessLoss(GameContext gameContext, LycheeTeamState state, boolean movingThisRound, int round,
                            LycheeRoundEvents roundEvents) {
        if (state.isDelivered()) {
            return;
        }
        double before = state.getFreshness();
        GameMapEdge forcedPassEdge = forcedPassRoutePhaseEdge(gameContext, state);
        String forcedPassRouteType = forcedPassEdge == null ? null : forcedPassEdge.getRouteType();
        String freshnessRouteType = forcedPassRouteType != null ? forcedPassRouteType : state.getFreshnessRouteTypeThisRound() == null
                ? state.getRouteType() : state.getFreshnessRouteTypeThisRound();
        boolean routeFreshnessThisRound = movingThisRound || forcedPassEdge != null;
        List<LycheeWeatherEvent> activeWeather = activeWeather(gameContext, round);
        double baseLoss = routeFreshnessThisRound ? routeFreshnessLoss(gameContext, freshnessRouteType)
                : stateFreshnessLoss(gameContext, state);
        state.setFreshnessRouteTypeThisRound(null);
        double weatherMultiplier = weatherFreshnessMultiplier(gameContext, state, routeFreshnessThisRound,
                forcedPassEdge, activeWeather);
        double buffMultiplier = buffFreshnessMultiplier(state);
        double loss = baseLoss * weatherMultiplier * buffMultiplier;
        recordWeatherEffectLogs(gameContext, state, activeWeather, routeFreshnessThisRound, movingThisRound,
                round, forcedPassEdge, freshnessRouteType, baseLoss, weatherMultiplier, buffMultiplier, loss);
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
            log.info("鲜度衰减导致果实变坏，playerId={}, threshold={}, good={}, bad={}",
                    state.getPlayerId(), threshold, state.getGoodFruit(), state.getBadFruit());
        }
        scrapRemainingGoodFruitIfFreshnessZero(state, round, roundEvents);
    }

    /**
     * 鲜度归零表示荔枝已经完全腐坏，剩余好果直接报废，不再转为坏果。
     */
    private void scrapRemainingGoodFruitIfFreshnessZero(LycheeTeamState state, int round,
                                                        LycheeRoundEvents roundEvents) {
        if (state.getFreshness() > 0.0D || state.getGoodFruit() <= 0) {
            return;
        }
        int scrappedGoodFruit = state.getGoodFruit();
        int scrappedFrozenGoodFruit = Math.min(state.getFrozenGoodFruit(), scrappedGoodFruit);
        state.setGoodFruit(0);
        state.setFrozenGoodFruit(0);
        addEvent(roundEvents, round, "GOOD_FRUIT_SCRAP")
                .put("playerId", state.getPlayerId())
                .put("scrappedGoodFruit", scrappedGoodFruit)
                .put("scrappedFrozenGoodFruit", scrappedFrozenGoodFruit);
        if (scrappedFrozenGoodFruit > 0) {
            bankruptFrozenProcess(state, 0, round, roundEvents);
        }
        log.info("鲜度归零导致剩余好果报废，playerId={}, scrappedGood={}, scrappedFrozen={}",
                state.getPlayerId(), scrappedGoodFruit, scrappedFrozenGoodFruit);
    }

    /**
     * 根据当前阈值取下一个鲜度阈值；到最后返回0表示不再降级。
     */
    private int nextFreshnessThreshold(GameContext gameContext, int currentThreshold) {
        List<Integer> thresholds = LycheeGameRoleKeeper.ruleSet(gameContext).getFreshness().getThresholds();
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

    /**
     * 获取移动鲜度衰减基础值，未配置则回退到 DEFAULT_MOVE。
     */
    private double routeFreshnessLoss(GameContext gameContext, String routeType) {
        String safeRouteType = Objects.toString(routeType, "");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault(safeRouteType,
                LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault("DEFAULT_MOVE", 0.0D));
    }

    /**
     * 获取非移动鲜度衰减基础值（按状态名匹配），未命中则回退 WAITING。
     */
    private double stateFreshnessLoss(GameContext gameContext, LycheeTeamState state) {
        String stateName = Objects.toString(state.getState(), "WAITING");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault(stateName,
                LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault("WAITING", 0.0D));
    }

    private GameMapEdge forcedPassRoutePhaseEdge(GameContext gameContext, LycheeTeamState state) {
        if (state == null || !"FORCED_PASS".equals(state.getCurrentProcessType())
                || state.getProcessRemainingRound() <= 0 || state.getProcessTargetNodeId() == null) {
            return null;
        }
        int elapsedRound = Math.max(0, state.getProcessTotalRound() - state.getProcessRemainingRound());
        if (elapsedRound <= Math.max(0, state.getForcedPassTimeTaxRound())) {
            return null;
        }
        return LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), state.getProcessTargetNodeId()).orElse(null);
    }

    /**
     * 当前全体Buff的鲜度倍率乘积；无Buff时返回1。
     */
    private double buffFreshnessMultiplier(LycheeTeamState state) {
        return state.getBuffs().stream()
                .mapToDouble(LycheeBuffState::getFreshnessMultiplier)
                .reduce(1.0D, (left, right) -> left * right);
    }

    /**
     * 当前天气鲜度倍率乘积；无天气或倍率时返回1。
     */
    private double weatherFreshnessMultiplier(GameContext gameContext, LycheeTeamState state,
                                              boolean movingThisRound, int round) {
        return weatherFreshnessMultiplier(gameContext, state, movingThisRound, round, null);
    }

    private double weatherFreshnessMultiplier(GameContext gameContext, LycheeTeamState state,
                                              boolean movingThisRound, int round, GameMapEdge forcedEdge) {
        return weatherFreshnessMultiplier(gameContext, state, movingThisRound, forcedEdge,
                activeWeather(gameContext, round));
    }

    private double weatherFreshnessMultiplier(GameContext gameContext, LycheeTeamState state,
                                              boolean movingThisRound, GameMapEdge forcedEdge,
                                              List<LycheeWeatherEvent> activeWeather) {
        return activeWeather.stream()
                .filter(weather -> weatherAppliesToState(gameContext, state, movingThisRound, weather, forcedEdge))
                .mapToDouble(LycheeWeatherEvent::getFreshnessMultiplier)
                .reduce(1.0D, (left, right) -> left * right);
    }

    /** 记录当前生效天气是否真正命中队伍；只写入 log.txt，不进入 replay 事件。 */
    private void recordWeatherEffectLogs(GameContext gameContext, LycheeTeamState state,
                                         List<LycheeWeatherEvent> activeWeather,
                                         boolean routeFreshnessThisRound, boolean movingThisRound, int round,
                                         GameMapEdge forcedEdge, String routeType, double baseFreshnessLoss,
                                         double weatherMultiplier, double buffMultiplier,
                                         double finalFreshnessLoss) {
        if (activeWeather == null || activeWeather.isEmpty()) {
            return;
        }
        for (LycheeWeatherEvent weather : activeWeather) {
            boolean freshnessHit = weatherAppliesToState(gameContext, state, routeFreshnessThisRound,
                    weather, forcedEdge);
            double freshnessMultiplier = freshnessHit ? weather.getFreshnessMultiplier() : 1.0D;
            double routeCostMultiplier = weatherRouteCostMultiplier(gameContext, state, weather, forcedEdge,
                    routeFreshnessThisRound, routeType);
            int processRoundAdd = weatherProcessRoundAdd(gameContext, state, weather);
            boolean hit = freshnessHit || routeCostMultiplier != 1.0D || processRoundAdd > 0;
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("event", "WEATHER_EFFECT_EVAL");
            record.put("eventName", "天气实际命中评估");
            record.put("round", round);
            record.put("playerId", state.getPlayerId());
            record.put("weatherId", weather.getWeatherId());
            record.put("weatherType", weather.getType());
            record.put("weatherRegion", weather.getRegion());
            record.put("hit", hit);
            record.put("hitReason", weatherHitReason(freshnessHit, routeCostMultiplier, processRoundAdd,
                    routeFreshnessThisRound));
            record.put("currentNodeId", state.getCurrentNodeId());
            record.put("nextNodeId", state.getNextNodeId());
            record.put("routeEdgeId", state.getRouteEdgeId());
            record.put("routeType", Objects.toString(routeType, ""));
            record.put("movingThisRound", movingThisRound);
            record.put("currentProcessType", state.getCurrentProcessType());
            record.put("processTargetNodeId", state.getProcessTargetNodeId());
            record.put("baseFreshnessLoss", baseFreshnessLoss);
            record.put("freshnessMultiplier", freshnessMultiplier);
            record.put("routeCostMultiplier", routeCostMultiplier);
            record.put("processRoundAdd", processRoundAdd);
            record.put("weatherFreshnessMultiplier", weatherMultiplier);
            record.put("buffFreshnessMultiplier", buffMultiplier);
            record.put("finalFreshnessLoss", finalFreshnessLoss);
            log.debug("天气命中审计 {}", JSON.toJSONString(record));
        }
    }

    private double weatherRouteCostMultiplier(GameContext gameContext, LycheeTeamState state,
                                              LycheeWeatherEvent weather, GameMapEdge forcedEdge,
                                              boolean routeFreshnessThisRound, String routeType) {
        if (!routeFreshnessThisRound || weather == null) {
            return 1.0D;
        }
        GameMapEdge edge = movementEdge(gameContext, state, forcedEdge);
        if (!weatherRegionService.appliesToMovement(gameContext, state, edge, weather)) {
            return 1.0D;
        }
        return weather.getRouteCostMultiplier().getOrDefault(Objects.toString(routeType, ""), 1.0D);
    }

    private int weatherProcessRoundAdd(GameContext gameContext, LycheeTeamState state, LycheeWeatherEvent weather) {
        if (state == null || weather == null || state.getCurrentProcessType() == null) {
            return 0;
        }
        String processNodeId = state.getProcessTargetNodeId() == null
                ? state.getCurrentNodeId() : state.getProcessTargetNodeId();
        if (!weatherRegionService.appliesToProcess(gameContext, weather, state.getCurrentProcessType(),
                processNodeId)) {
            return 0;
        }
        return weather.getProcessRoundAdd().getOrDefault(state.getCurrentProcessType(), 0);
    }

    private GameMapEdge movementEdge(GameContext gameContext, LycheeTeamState state, GameMapEdge forcedEdge) {
        if (forcedEdge != null || state == null) {
            return forcedEdge;
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        if (state.getRouteEdgeId() != null) {
            for (GameMapEdge edge : map.getEdges()) {
                if (Objects.equals(edge.getEdgeId(), state.getRouteEdgeId())) {
                    return edge;
                }
            }
        }
        if (state.getCurrentNodeId() != null && state.getNextNodeId() != null) {
            return LycheeGameRoleKeeper.findEdge(map, state.getCurrentNodeId(), state.getNextNodeId())
                    .orElse(null);
        }
        return null;
    }

    private String weatherHitReason(boolean freshnessHit, double routeCostMultiplier,
                                    int processRoundAdd, boolean routeFreshnessThisRound) {
        if (routeCostMultiplier != 1.0D) {
            return "MOVE_ROUTE_COST";
        }
        if (freshnessHit && routeFreshnessThisRound) {
            return "MOVE_FRESHNESS";
        }
        if (freshnessHit) {
            return "STATE_FRESHNESS";
        }
        if (processRoundAdd > 0) {
            return "PROCESS_TIME";
        }
        return "OUT_OF_REGION";
    }

    private boolean weatherAppliesToState(GameContext gameContext, LycheeTeamState state,
                                          boolean movingThisRound, LycheeWeatherEvent weather) {
        return weatherAppliesToState(gameContext, state, movingThisRound, weather, null);
    }

    private boolean weatherAppliesToState(GameContext gameContext, LycheeTeamState state,
                                          boolean movingThisRound, LycheeWeatherEvent weather,
                                          GameMapEdge forcedEdge) {
        if (forcedEdge != null) {
            return weatherRegionService.appliesToMovement(gameContext, state, forcedEdge, weather);
        }
        return weatherRegionService.appliesToFreshness(gameContext, state, movingThisRound, weather);
    }

    /**
     * 清理冻结果支付过程的破产路径，直接将进行中的加工流程中止。
     *
     * 若当前有未完成流程，设置为 COST_BANKRUPT；否则仅清空冻结果计数。
     */
    private void bankruptFrozenProcess(LycheeTeamState state, int threshold, int round,
                                       LycheeRoundEvents roundEvents) {
        if (state.getCurrentProcessType() == null) {
            state.setFrozenGoodFruit(0);
            return;
        }
        String processType = state.getCurrentProcessType();
        String targetNodeId = state.getProcessTargetNodeId();
        state.setState("COST_BANKRUPT");
        state.setCurrentProcessType(null);
        state.setProcessTargetNodeId(null);
        state.setProcessRemainingRound(0);
        state.setProcessTotalRound(0);
        state.setProcessResourceType(null);
        state.setProcessTaskId(null);
        state.setProcessDefense(0);
        state.setCurrentScoutMarkerNodeId(null);
        state.setFrozenGoodFruit(0);
        addEvent(roundEvents, round, "COST_BANKRUPT")
                .put("playerId", state.getPlayerId())
                .put("processType", processType)
                .put("targetNodeId", targetNodeId)
                .put("threshold", threshold);
    }

    /** 添加事件。 */
    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.getEvents().add(event);
        return event;
    }
}
