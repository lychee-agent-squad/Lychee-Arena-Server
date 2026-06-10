package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.LycheeRuleSet;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 负责设卡、攻坚、宫门验核和强行通过规则。
 */
class LycheeGuardService {
    private final LycheeGameRoleKeeper keeper;
    private final LycheeBountyService bountyService;

    LycheeGuardService(LycheeGameRoleKeeper keeper, LycheeBountyService bountyService) {
        this.keeper = keeper;
        this.bountyService = bountyService;
    }

    boolean isBlockedByEnemyGuard(LycheeTeamState state, LycheeNodeState targetNodeState,
                                  LycheeRoundEvents roundEvents) {
        if (targetNodeState == null || targetNodeState.getGuard() == null || !targetNodeState.getGuard().isActive()) {
            return false;
        }
        if (isGuardCompletedThisTick(targetNodeState, roundEvents)) {
            return false;
        }
        return !Objects.equals(targetNodeState.getGuard().getOwnerTeamId(), state.getCamp().name());
    }

    boolean isGuardCompletedThisTick(LycheeNodeState targetNodeState, LycheeRoundEvents roundEvents) {
        if (roundEvents == null) {
            return false;
        }
        // 本 Tick 完成的设卡只写入状态，从下一 Tick 开始阻挡，避免同 Tick 追溯拦截。
        return roundEvents.getEvents()
                .stream()
                .filter(event -> "GUARD_SET".equals(event.getType()))
                .anyMatch(event -> Objects.equals(event.getPayload().get("nodeId"), targetNodeState.getNodeId()));
    }

    void setGuard(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                  LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        int extra = Math.max(0, Math.min(2, action.getExtraGoodFruit()));
        LycheeRuleSet.GuardRules guardRules = LycheeGameRoleKeeper.ruleSet(gameContext).getGuard();
        int cost = guardRules.getBaseGoodFruitCost() + extra;
        if (state.getGoodFruit() < cost) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        int maxDefense = maxGuardDefense(gameContext, targetNodeId);
        int defense = Math.min(maxDefense, guardRules.getBaseDefense() + extra * guardRules.getExtraDefensePerGoodFruit());
        state.setFrozenGoodFruit(state.getFrozenGoodFruit() + cost);
        state.setProcessDefense(defense);
        keeper.startProcess(gameContext, state, "SET_GUARD", targetNodeId,
                LycheeGameRoleKeeper.ruleSet(gameContext).getProcess().getSetGuardRound(), round, roundEvents);
    }

    int maxGuardDefense(GameContext gameContext, String nodeId) {
        String nodeType = Optional.ofNullable(LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(nodeId))
                .map(LycheeNodeState::getNodeType)
                .orElse("");
        return LycheeGameRoleKeeper.ruleSet(gameContext).getGuard().getMaxDefenseByNodeType()
                .getOrDefault(nodeType, LycheeGameRoleKeeper.ruleSet(gameContext).getGuard().getMaxDefenseByNodeType()
                        .getOrDefault("NORMAL", 6));
    }

    void breakGuard(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                    LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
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
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        state.setGoodFruit(state.getGoodFruit() - goodFruit);
        state.setBadFruit(state.getBadFruit() - badFruit);
        LycheeRuleSet.RushTacticRule breakOrder = keeper.consumeBreakOrder(gameContext, state, action,
                ActionType.BREAK_GUARD, round, roundEvents);
        int breakOrderAttackBonus = breakOrder == null ? 0 : Math.max(0, breakOrder.getAttackBonus());
        int attackValue = goodFruit * 2 + badFruit * 4 + breakOrderAttackBonus;
        bountyService.recordKeyPassCombat(gameContext, nodeState, round, roundEvents);
        if (attackValue >= guard.getDefense()) {
            guard.setDefense(0);
            bountyService.claimBountyReward(gameContext, state, nodeState, round, roundEvents);
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("attackValue", attackValue)
                    .put("breakOrderAttackBonus", breakOrderAttackBonus)
                    .put("result", "SUCCESS");
        } else if (attackValue > 0) {
            guard.setDefense(guard.getDefense() - attackValue);
            keeper.startProcess(gameContext, state, "RESTING", state.getCurrentNodeId(), 5, round, roundEvents);
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("attackValue", attackValue)
                    .put("breakOrderAttackBonus", breakOrderAttackBonus)
                    .put("result", "PARTIAL");
        }
    }

    void forcedPass(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                    LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (isForcedPassRepeat(state, targetNodeId)) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "FORCED_PASS_REPEAT");
            return;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (!isBlockedByEnemyGuard(state, nodeState, roundEvents)) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        int tax = forcedPassTax(gameContext, nodeState);
        keeper.startProcess(gameContext, state, "FORCED_PASS", targetNodeId, tax, round, roundEvents);
        addEvent(roundEvents, round, "FORCED_PASS_START")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", targetNodeId)
                .put("timeTax", tax);
    }

    int forcedPassTax(GameContext gameContext, LycheeNodeState nodeState) {
        String nodeType = Objects.toString(nodeState.getNodeType(), "");
        int defense = Optional.ofNullable(nodeState.getGuard()).map(LycheeGuardState::getDefense).orElse(0);
        LycheeRuleSet.ForcedPassRules rules = LycheeGameRoleKeeper.ruleSet(gameContext).getForcedPass();
        LycheeRuleSet.TaxRule taxRule = rules.getTaxByNodeType()
                .getOrDefault(nodeType, rules.getTaxByNodeType().get("NORMAL"));
        return Math.min(taxRule.getCap(), taxRule.getBaseTax() + defense * rules.getDefenseTax());
    }

    void verifyGate(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                    LycheeRoundEvents roundEvents) {
        GameMapNode node = LycheeGameRoleKeeper.findNode(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId()).orElse(null);
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        boolean targetMatches = targetNodeId == null || targetNodeId.trim().isEmpty()
                || Objects.equals(targetNodeId, state.getCurrentNodeId());
        if (node == null || !isGateNode(node) || !targetMatches) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        if (state.isVerified()) {
            state.setState("IDLE");
            addEvent(roundEvents, round, "VERIFY_GATE_ALREADY_DONE")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", state.getCurrentNodeId());
            return;
        }
        LycheeRuleSet.RushTacticRule breakOrder = keeper.consumeBreakOrder(gameContext, state, action,
                ActionType.VERIFY_GATE, round, roundEvents);
        int verifyRound = verifyGateRound(gameContext, state.getCurrentNodeId(), breakOrder);
        keeper.startProcess(gameContext, state, "VERIFY_GATE", state.getCurrentNodeId(), verifyRound, round, roundEvents);
    }

    int verifyGateRound(GameContext gameContext, String nodeId, LycheeRuleSet.RushTacticRule breakOrder) {
        int verifyRound = keeper.processRound(gameContext, nodeId, "VERIFY",
                Math.max(1, LycheeGameRoleKeeper.ruleSet(gameContext).getProcess().getVerifyGateRound()));
        if (breakOrder == null) {
            return verifyRound;
        }
        int reduced = verifyRound - Math.max(0, breakOrder.getVerifyRoundReduction());
        return Math.max(Math.max(1, breakOrder.getMinVerifyRound()), reduced);
    }

    boolean isGateNode(GameMapNode node) {
        return "S14".equals(node.getNodeId()) || "GATE".equalsIgnoreCase(Objects.toString(node.getNodeType(), ""));
    }

    void completeSetGuard(GameContext gameContext, LycheeTeamState state, int round,
                          LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes()
                .get(state.getProcessTargetNodeId());
        if (nodeState == null) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "TARGET_NOT_FOUND");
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

    boolean isForcedPassRepeat(LycheeTeamState state, String targetNodeId) {
        // 已经站在目标点时，禁止对同一节点反复使用强行通过。
        return Objects.equals(state.getLastForcedPassNodeId(), targetNodeId)
                && Objects.equals(state.getCurrentNodeId(), targetNodeId);
    }

    private void trimOldGuards(GameContext gameContext, String teamId) {
        List<LycheeNodeState> activeGuards = LycheeGameRoleKeeper.matchState(gameContext).getNodes().values().stream()
                .filter(node -> node.getGuard() != null && node.getGuard().isActive())
                .filter(node -> Objects.equals(node.getGuard().getOwnerTeamId(), teamId))
                .sorted(Comparator.comparingInt((LycheeNodeState node) -> node.getGuard().getCompleteRound())
                        .thenComparing(LycheeNodeState::getNodeId))
                .collect(Collectors.toList());
        int maxGuard = LycheeGameRoleKeeper.ruleSet(gameContext).getGuard().getMaxGuardPerTeam();
        while (activeGuards.size() > maxGuard) {
            LycheeNodeState removed = activeGuards.remove(0);
            removed.setGuard(null);
        }
    }

    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.add(event);
        return event;
    }
}
