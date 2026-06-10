package com.huawei.game.Game;

import lombok.extern.slf4j.Slf4j;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Owns weather, freshness decay and temporary movement/freshness buffs.
 */
@Slf4j
class LycheeWeatherFreshnessService {

    int firstFreshnessThreshold(GameContext gameContext) {
        List<Integer> thresholds = LycheeGameRoleKeeper.ruleSet(gameContext).getFreshness().getThresholds();
        if (thresholds == null || thresholds.isEmpty()) {
            return 90;
        }
        return thresholds.get(0);
    }

    void tickBuffs(GameContext gameContext) {
        for (LycheeTeamState state : LycheeGameRoleKeeper.getTeamStates(gameContext)) {
            state.getBuffs().forEach(buff -> buff.setRemainingRound(buff.getRemainingRound() - 1));
            state.getBuffs().removeIf(buff -> buff.getRemainingRound() <= 0);
        }
    }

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

    static double routeCostMultiplier(GameContext gameContext, String routeType) {
        String safeRouteType = Objects.toString(routeType, "");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getRouteCost().getOrDefault(safeRouteType, 1.0D);
    }

    double weatherMoveMultiplier(GameContext gameContext, String routeType, int round) {
        String safeRouteType = Objects.toString(routeType, "");
        return activeWeather(gameContext, round)
                .stream()
                .mapToDouble(weather -> weather.getRouteCostMultiplier().getOrDefault(safeRouteType, 1.0D))
                .reduce(1.0D, (left, right) -> left * right);
    }

    int processRoundAdd(GameContext gameContext, String processType, int round) {
        if (round <= 0 || processType == null) {
            return 0;
        }
        // Process weather delays are configuration-driven, e.g. heavy rain slows dock/water handling.
        return activeWeather(gameContext, round)
                .stream()
                .mapToInt(weather -> weather.getProcessRoundAdd().getOrDefault(processType, 0))
                .sum();
    }

    boolean hasHorseBuff(LycheeTeamState state) {
        return currentHorseBuff(state) != null;
    }

    LycheeBuffState currentHorseBuff(LycheeTeamState state) {
        return state.getBuffs().stream().filter(buff -> "FAST_HORSE".equals(buff.getType())
                || "SHORT_HORSE".equals(buff.getType()))
                .findFirst()
                .orElse(null);
    }

    List<LycheeWeatherEvent> activeWeather(GameContext gameContext, int round) {
        return LycheeGameRoleKeeper.matchState(gameContext).getWeatherEvents()
                .stream()
                .filter(weather -> weather.isActive(round))
                .collect(Collectors.toList());
    }

    void applyFreshnessLoss(GameContext gameContext, LycheeTeamState state, boolean movingThisRound, int round,
                            LycheeRoundEvents roundEvents) {
        if (state.isDelivered()) {
            return;
        }
        double before = state.getFreshness();
        double loss = movingThisRound ? routeFreshnessLoss(gameContext, state.getRouteType())
                : stateFreshnessLoss(gameContext, state);
        // Freshness loss is multiplicative: base state/route loss * weather * active protection buffs.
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

    private double routeFreshnessLoss(GameContext gameContext, String routeType) {
        String safeRouteType = Objects.toString(routeType, "");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault(safeRouteType,
                LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault("DEFAULT_MOVE", 0.0D));
    }

    private double stateFreshnessLoss(GameContext gameContext, LycheeTeamState state) {
        String stateName = Objects.toString(state.getState(), "WAITING");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault(stateName,
                LycheeGameRoleKeeper.ruleSet(gameContext).getRouteFreshnessLoss().getOrDefault("WAITING", 0.0D));
    }

    private double buffFreshnessMultiplier(LycheeTeamState state) {
        return state.getBuffs().stream()
                .mapToDouble(LycheeBuffState::getFreshnessMultiplier)
                .reduce(1.0D, (left, right) -> left * right);
    }

    private double weatherFreshnessMultiplier(GameContext gameContext, int round) {
        return activeWeather(gameContext, round)
                .stream()
                .mapToDouble(LycheeWeatherEvent::getFreshnessMultiplier)
                .reduce(1.0D, (left, right) -> left * right);
    }

    private void bankruptFrozenProcess(LycheeTeamState state, int threshold, int round,
                                       LycheeRoundEvents roundEvents) {
        if (state.getCurrentProcessType() == null) {
            state.setFrozenGoodFruit(0);
            return;
        }
        String processType = state.getCurrentProcessType();
        String targetNodeId = state.getProcessTargetNodeId();
        // A team has only one main process bar; if frozen good fruit cost is liquidated, that bar is cancelled.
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

    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.getEvents().add(event);
        return event;
    }
}
