package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.LycheeRuleSet;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 负责设卡、攻坚、宫门验核和强行通过规则。
 */
class LycheeGuardService {
    /** 执行器。 */
    private final LycheeGameRoleKeeper keeper;
    /** 悬赏服务。 */
    private final LycheeBountyService bountyService;

    /** 创建对象实例。 */
    LycheeGuardService(LycheeGameRoleKeeper keeper, LycheeBountyService bountyService) {
        this.keeper = keeper;
        this.bountyService = bountyService;
    }

    // 判断目标节点是否被敌方设卡阻挡：同Tick刚放置的卡不追溯生效。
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

    // 本Tick刚完成的设卡不在本回合拦截，避免“即时追溯”争议。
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

    // 处理 SET_GUARD：校验位置和成本后进入设卡读条，记录防御值。
    void setGuard(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                  LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        LycheeGuardState existingGuard = nodeState.getGuard();
        if (existingGuard != null && existingGuard.isActive()) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "OBJECT_BUSY",
                    existingGuardLock(targetNodeId));
            return;
        }
        int extra = action.getExtraGoodFruit();
        if (extra < 0 || extra > 2) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "PARAM_OUT_OF_RANGE");
            return;
        }
        LycheeRuleSet.GuardRules guardRules = LycheeGameRoleKeeper.ruleSet(gameContext).getGuard();
        int cost = baseGuardGoodFruitCost(gameContext, nodeState) + extra;
        if (state.getGoodFruit() < cost) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        int maxDefense = maxGuardDefense(gameContext, targetNodeId);
        int defense = Math.min(maxDefense, guardRules.getBaseDefense() + extra * guardRules.getExtraDefensePerGoodFruit());
        state.setFrozenGoodFruit(state.getFrozenGoodFruit() + cost);
        state.setProcessDefense(defense);
        keeper.startProcess(gameContext, state, "SET_GUARD", targetNodeId,
                LycheeGameRoleKeeper.ruleSet(gameContext).getProcess().getSetGuardRound(), round, roundEvents);
    }

    // 计算单点可用最高防御：先读节点类型上限，再回退全局默认值。
    boolean canStartSetGuardProcess(GameContext gameContext, LycheeTeamState state, RoleAction action) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (state == null || action == null || !Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            return false;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            return false;
        }
        LycheeGuardState existingGuard = nodeState.getGuard();
        if (existingGuard != null && existingGuard.isActive()) {
            return false;
        }
        int extra = action.getExtraGoodFruit();
        if (extra < 0 || extra > 2) {
            return false;
        }
        int cost = baseGuardGoodFruitCost(gameContext, nodeState) + extra;
        return state.getGoodFruit() >= cost;
    }

    int maxGuardDefense(GameContext gameContext, String nodeId) {
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(nodeId);
        String nodeType = effectiveGuardNodeType(gameContext, nodeState);
        return LycheeGameRoleKeeper.ruleSet(gameContext).getGuard().getMaxDefenseByNodeType()
                .getOrDefault(nodeType, LycheeGameRoleKeeper.ruleSet(gameContext).getGuard().getMaxDefenseByNodeType()
                        .getOrDefault("NORMAL", 6));
    }

    // 处理 BREAK_GUARD：按好果/臭果/诡计加成组成攻击值，失败则损耗防御。
    void breakGuard(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                    LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        if (!canReachNodeTarget(gameContext, state, targetNodeId)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_REACHABLE");
            return;
        }
        LycheeGuardState guard = nodeState == null ? null : nodeState.getGuard();
        if (guard == null || !guard.isActive() || Objects.equals(guard.getOwnerTeamId(), state.getCamp().name())) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        int goodFruit = action.getGoodFruit();
        int badFruit = action.getBadFruit();
        if (goodFruit < 0 || goodFruit > 2 || badFruit < 0 || badFruit > 2) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "PARAM_OUT_OF_RANGE");
            return;
        }
        if (state.getGoodFruit() < goodFruit || state.getBadFruit() < badFruit) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "RESOURCE_NOT_ENOUGH");
            return;
        }
        if (keeper.rejectIfBreakOrderUnavailableAfterDeclaredCost(gameContext, state, action,
                ActionType.BREAK_GUARD, goodFruit, badFruit, round, roundEvents)) {
            return;
        }
        state.setGoodFruit(state.getGoodFruit() - goodFruit);
        state.setBadFruit(state.getBadFruit() - badFruit);
        LycheeRuleSet.RushTacticRule breakOrder = keeper.consumeBreakOrder(gameContext, state, action,
                ActionType.BREAK_GUARD, round, roundEvents);
        int breakOrderAttackBonus = breakOrder == null ? 0 : Math.max(0, breakOrder.getAttackBonus());
        int attackValue = goodFruit * 2 + badFruit * 3 + breakOrderAttackBonus;
        bountyService.recordKeyPassCombat(gameContext, nodeState, round, roundEvents);
        if (attackValue >= guard.getDefense()) {
            guard.setDefense(0);
            bountyService.claimBountyReward(gameContext, state, nodeState, round, roundEvents);
            bountyService.resetBountyPressure(nodeState);
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("attackValue", attackValue)
                    .put("breakOrderAttackBonus", breakOrderAttackBonus)
                    .put("result", "SUCCESS");
        } else if (attackValue > 0) {
            guard.setDefense(guard.getDefense() - attackValue);
            bountyService.recordGuardBlock(gameContext, nodeState, round, roundEvents);
            keeper.startProcess(gameContext, state, "RESTING", state.getCurrentNodeId(), 5, round, roundEvents);
            addEvent(roundEvents, round, "GUARD_BREAK")
                    .put("playerId", state.getPlayerId())
                    .put("targetNodeId", targetNodeId)
                    .put("attackValue", attackValue)
                    .put("breakOrderAttackBonus", breakOrderAttackBonus)
                    .put("result", "PARTIAL");
        }
    }

    // 处理 FORCED_PASS：不能重复对同一节点立即冲关，成功则按税率进入通行读条。
    void forcedPass(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                    LycheeRoundEvents roundEvents) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        if (isForcedPassRepeat(state, targetNodeId)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "FORCED_PASS_REPEAT");
            return;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        if (!canReachNodeTarget(gameContext, state, targetNodeId)) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_REACHABLE");
            return;
        }
        boolean blockedByGuard = isBlockedByEnemyGuard(state, nodeState, roundEvents);
        boolean blockedByObstacle = nodeState.isHasObstacle();
        if (!blockedByGuard && !blockedByObstacle) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            return;
        }
        int tax = activeForcedPassTax(gameContext, state, nodeState);
        int totalRound = keeper.forcedPassTotalRound(gameContext, state, targetNodeId, tax, round);
        keeper.startForcedPassProcess(gameContext, state, targetNodeId, tax, totalRound, round, roundEvents);
        addEvent(roundEvents, round, "FORCED_PASS_START")
                .put("playerId", state.getPlayerId())
                .put("targetNodeId", targetNodeId)
                .put("timeTax", tax)
                .put("totalRound", totalRound)
                .put("blockType", activeForcedPassBlockType(gameContext, state, nodeState));
    }

    // 强行通过消耗回合：按节点类型+防御计算并受税率上限限制。
    int forcedPassTax(GameContext gameContext, LycheeNodeState nodeState) {
        if (nodeState == null) {
            return 1;
        }
        int guardTax = hasActiveGuard(nodeState) ? forcedPassGuardTax(gameContext, nodeState) : 0;
        int obstacleTax = forcedPassObstacleTax(gameContext, nodeState);
        int tax = Math.max(guardTax, obstacleTax);
        return tax <= 0 ? 1 : tax;
    }

    int activeForcedPassTax(GameContext gameContext, LycheeTeamState state, LycheeNodeState nodeState) {
        if (nodeState == null) {
            return 0;
        }
        int guardTax = activeForcedPassGuardTax(gameContext, state, nodeState);
        int obstacleTax = forcedPassObstacleTax(gameContext, nodeState);
        return Math.max(guardTax, obstacleTax);
    }

    int activeForcedPassGuardTax(GameContext gameContext, LycheeTeamState state, LycheeNodeState nodeState) {
        if (!isActiveEnemyGuard(state, nodeState)) {
            return 0;
        }
        return forcedPassGuardTax(gameContext, nodeState);
    }

    int forcedPassObstacleTax(GameContext gameContext, LycheeNodeState nodeState) {
        return nodeState != null && nodeState.isHasObstacle() ? forcedPassTaxByNodeType(gameContext, "OBSTACLE", 0) : 0;
    }

    private int forcedPassGuardTax(GameContext gameContext, LycheeNodeState nodeState) {
        return hasActiveGuard(nodeState)
                ? forcedPassTaxByNodeType(gameContext, forcedPassGuardNodeType(gameContext, nodeState),
                nodeState.getGuard().getDefense()) : 0;
    }

    /** 计算强闯时间税；障碍强闯按 OBSTACLE 税率，不叠加设卡防御值。 */
    String forcedPassBlockType(GameContext gameContext, LycheeNodeState nodeState) {
        if (nodeState == null) {
            return "GUARD";
        }
        int guardTax = forcedPassGuardTax(gameContext, nodeState);
        int obstacleTax = forcedPassObstacleTax(gameContext, nodeState);
        return obstacleTax > 0 && obstacleTax >= guardTax ? "OBSTACLE" : "GUARD";
    }

    String activeForcedPassBlockType(GameContext gameContext, LycheeTeamState state, LycheeNodeState nodeState) {
        if (nodeState == null) {
            return "NONE";
        }
        int guardTax = activeForcedPassGuardTax(gameContext, state, nodeState);
        int obstacleTax = forcedPassObstacleTax(gameContext, nodeState);
        if (guardTax <= 0 && obstacleTax <= 0) {
            return "NONE";
        }
        return obstacleTax > 0 && obstacleTax >= guardTax ? "OBSTACLE" : "GUARD";
    }

    private boolean isActiveEnemyGuard(LycheeTeamState state, LycheeNodeState nodeState) {
        LycheeGuardState guard = nodeState == null ? null : nodeState.getGuard();
        return guard != null && guard.isActive()
                && state != null && state.getCamp() != null
                && !Objects.equals(guard.getOwnerTeamId(), state.getCamp().name());
    }

    private int forcedPassTaxByNodeType(GameContext gameContext, String nodeType, int defense) {
        LycheeRuleSet.ForcedPassRules rules = LycheeGameRoleKeeper.ruleSet(gameContext).getForcedPass();
        LycheeRuleSet.TaxRule taxRule = rules.getTaxByNodeType()
                .getOrDefault(nodeType, rules.getTaxByNodeType().get("NORMAL"));
        if (taxRule == null) {
            return 1;
        }
        return Math.min(taxRule.getCap(), taxRule.getBaseTax() + defense * rules.getDefenseTax());
    }

    /** 判断障碍强闯目标是否为当前位置或相邻可达节点，避免远程强闯障碍。 */
    private boolean canReachNodeTarget(GameContext gameContext, LycheeTeamState state, String targetNodeId) {
        if (Objects.equals(state.getCurrentNodeId(), targetNodeId)) {
            return false;
        }
        return LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), targetNodeId).isPresent();
    }

    // 处理 VERIFY_GATE：目标必须为宫门节点并未验收，支持诡计减少读条。
    void verifyGate(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                    LycheeRoundEvents roundEvents) {
        if (!LycheeGameRoleKeeper.isRushPhase(gameContext, round)) {
            keeper.addInvalidEvent(gameContext, roundEvents, round, state, "INVALID_ACTION_TYPE");
            return;
        }
        GameMapNode node = LycheeGameRoleKeeper.findNode(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId()).orElse(null);
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        boolean targetMatches = targetNodeId == null || targetNodeId.trim().isEmpty()
                || Objects.equals(targetNodeId, state.getCurrentNodeId());
        if (node == null || !isGateNode(node) || !targetMatches) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "NOT_AT_TARGET_NODE");
            return;
        }
        if (state.isVerified()) {
            state.setState("IDLE");
            keeper.addActionRejectedEvent(roundEvents, round, state, "ALREADY_VERIFIED");
            addEvent(roundEvents, round, "VERIFY_GATE_ALREADY_DONE")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", state.getCurrentNodeId());
            return;
        }
        LycheeRuleSet.RushTacticRule breakOrder = keeper.consumeBreakOrder(gameContext, state, action,
                ActionType.VERIFY_GATE, round, roundEvents);
        int verifyRound = verifyGateRound(gameContext, state, state.getCurrentNodeId(), breakOrder, round, roundEvents);
        keeper.startProcess(gameContext, state, "VERIFY_GATE", state.getCurrentNodeId(), verifyRound, round, roundEvents);
    }

    // 计算验宫回合：底层规则加诡计减免后还要受最小值下限约束。
    int verifyGateRound(GameContext gameContext, String nodeId, LycheeRuleSet.RushTacticRule breakOrder) {
        return verifyGateRound(gameContext, null, nodeId, breakOrder, 0, null);
    }

    // 计算带队伍上下文的宫门验核回合，用于探路标记锁定减时。
    int verifyGateRound(GameContext gameContext, LycheeTeamState state, String nodeId,
                        LycheeRuleSet.RushTacticRule breakOrder, int round, LycheeRoundEvents roundEvents) {
        int verifyRound = keeper.processRound(gameContext, state, nodeId, "VERIFY",
                Math.max(1, LycheeGameRoleKeeper.ruleSet(gameContext).getProcess().getVerifyGateRound()),
                round, roundEvents);
        if (breakOrder == null) {
            return verifyRound;
        }
        int reduced = verifyRound - Math.max(0, breakOrder.getVerifyRoundReduction());
        return Math.max(Math.max(1, breakOrder.getMinVerifyRound()), reduced);
    }

    // 判定节点是否可作为宫门节点（固定ID或类型匹配）。
    boolean isGateNode(GameMapNode node) {
        return "S14".equals(node.getNodeId()) || "GATE".equalsIgnoreCase(Objects.toString(node.getNodeType(), ""));
    }

    // 设卡读条完成：扣除冻结果，写入节点 Guard 并清理超量设卡。
    void completeSetGuard(GameContext gameContext, LycheeTeamState state, int round,
                          LycheeRoundEvents roundEvents) {
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes()
                .get(state.getProcessTargetNodeId());
        if (nodeState == null) {
            keeper.addActionRejectedEvent(roundEvents, round, state, "TARGET_NOT_FOUND");
            state.setState("IDLE");
            return;
        }
        int cost = state.getFrozenGoodFruit();
        state.setGoodFruit(Math.max(0, state.getGoodFruit() - cost));
        nodeState.setGuard(LycheeGuardState.of(state.getCamp().name(), state.getProcessDefense(),
                maxGuardDefense(gameContext, nodeState.getNodeId()), round));
        bountyService.resetBountyPressure(nodeState);
        trimOldGuards(gameContext, state.getCamp().name());
        state.setState("IDLE");
        addEvent(roundEvents, round, "GUARD_SET")
                .put("playerId", state.getPlayerId())
                .put("nodeId", nodeState.getNodeId())
                .put("defense", state.getProcessDefense());
    }

    // 强行通过重试约束：避免当前节点同回合重复对同一目标发起。
    boolean isForcedPassRepeat(LycheeTeamState state, String targetNodeId) {
        // 已经站在目标点时，禁止对同一节点反复使用强行通过。
        return state.getLastForcedPassNodeId() != null
                && Objects.equals(state.getLastForcedPassNodeId(), state.getCurrentNodeId());
    }

    // 超出队伍最大设卡数后，按老到新移除最早的设卡占用。
    private boolean hasActiveGuard(LycheeNodeState nodeState) {
        return nodeState != null && nodeState.getGuard() != null && nodeState.getGuard().isActive();
    }

    private int baseGuardGoodFruitCost(GameContext gameContext, LycheeNodeState nodeState) {
        LycheeRuleSet.GuardRules guardRules = LycheeGameRoleKeeper.ruleSet(gameContext).getGuard();
        String nodeType = effectiveGuardNodeType(gameContext, nodeState);
        Map<String, Integer> costByNodeType = guardRules.getBaseGoodFruitCostByNodeType();
        if (costByNodeType != null && costByNodeType.containsKey(nodeType)) {
            return Math.max(0, costByNodeType.get(nodeType));
        }
        return "KEY_PASS".equals(nodeType) || "GATE".equals(nodeType)
                ? Math.max(0, guardRules.getBaseGoodFruitCost()) : 0;
    }

    private String effectiveGuardNodeType(GameContext gameContext, LycheeNodeState nodeState) {
        if (nodeState == null) {
            return "NORMAL";
        }
        if (nodeState.isHasObstacle()) {
            return "OBSTACLE";
        }
        String nodeType = Objects.toString(nodeState.getNodeType(), "");
        Map<String, Integer> maxDefense = LycheeGameRoleKeeper.ruleSet(gameContext).getGuard().getMaxDefenseByNodeType();
        return maxDefense != null && maxDefense.containsKey(nodeType) ? nodeType : "NORMAL";
    }

    private String forcedPassGuardNodeType(GameContext gameContext, LycheeNodeState nodeState) {
        if (nodeState == null) {
            return "NORMAL";
        }
        Map<String, LycheeRuleSet.TaxRule> taxByNodeType =
                LycheeGameRoleKeeper.ruleSet(gameContext).getForcedPass().getTaxByNodeType();
        if (nodeState.isHasObstacle() && taxByNodeType != null && taxByNodeType.containsKey("OBSTACLE")) {
            return "OBSTACLE";
        }
        String nodeType = Objects.toString(nodeState.getNodeType(), "");
        return taxByNodeType != null && taxByNodeType.containsKey(nodeType) ? nodeType : "NORMAL";
    }

    private LycheeObjectProcessLock existingGuardLock(String targetNodeId) {
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey("GUARD:" + targetNodeId);
        lock.setOwnerPlayerId(0);
        lock.setOwnerProcessType("EXISTING_GUARD");
        lock.setTargetNodeId(targetNodeId);
        return lock;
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

    /** 添加事件。 */
    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.add(event);
        return event;
    }
}
