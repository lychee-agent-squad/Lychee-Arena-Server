package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.model.GameActions;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * 公共对象读条锁服务。
 */
class LycheeObjectProcessLockService {
    /** 任务对象标识前缀。 */
    private static final String TASK_KEY_PREFIX = "TASK:";

    /** 资源对象标识前缀。 */
    private static final String RESOURCE_KEY_PREFIX = "RESOURCE:";

    /** 皇榜任务服务，用于复用 CLAIM_TASK 的有效性校验。 */
    private final LycheeTaskService taskService;

    private final LycheeGuardService guardService;

    LycheeObjectProcessLockService(LycheeTaskService taskService, LycheeGuardService guardService) {
        this.taskService = taskService;
        this.guardService = guardService;
    }

    /**
     * 在普通动作执行前刷新本回合锁快照，避免同一 Tick 内先完成读条的一方造成处理顺序偏差。
     */
    void refreshRoundLocks(GameContext gameContext) {
        Map<String, LycheeObjectProcessLock> locks = LycheeGameRoleKeeper.matchState(gameContext)
                .getObjectProcessLocks();
        locks.clear();
        for (LycheeTeamState state : LycheeGameRoleKeeper.getTeamStates(gameContext)) {
            activeLock(gameContext, state).ifPresent(lock -> locks.put(lock.getObjectKey(), lock));
        }
    }

    /**
     * 拦截同一 Tick 内双方同时启动的同对象读条。
     *
     * <p>可窗口化对象仍优先由窗口争夺处理；这里只兜底非窗口对象或未进入窗口的公共对象。
     * 命中后使用对象级公平顺序选出读条方，其余玩家收到 OBJECT_BUSY，避免固定红蓝、连接顺序或低 playerId 获得长期先手。</p>
     */
    Set<Integer> rejectSameRoundObjectConflicts(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                                Set<Integer> ignoredPlayers, int round,
                                                LycheeRoundEvents roundEvents, LycheeGameRoleKeeper keeper) {
        if (actionMap == null || actionMap.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Integer> skippedPlayers = ignoredPlayers == null ? Collections.emptySet() : ignoredPlayers;
        Map<String, List<ObjectClaim>> claimsByObject = new LinkedHashMap<>();
        ResolveOrderPolicy policy = LycheeGameRoleKeeper.resolveOrderPolicy(gameContext);
        for (GameActions actions : policy.actionsInResolveOrder(gameContext, actionMap, ResolvePhase.OBJECT_LOCK, round)) {
            if (actions == null || skippedPlayers.contains(actions.getPlayerId())) {
                continue;
            }
            LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, actions.getPlayerId()).orElse(null);
            if (!canStartPublicObjectAction(state)) {
                continue;
            }
            RoleAction action = firstAction(actions);
            LycheeObjectProcessLock lock = claimLockForAction(gameContext, state, action, round).orElse(null);
            if (lock == null || lock.getObjectKey() == null) {
                continue;
            }
            claimsByObject.computeIfAbsent(lock.getObjectKey(), ignored -> new ArrayList<>())
                    .add(new ObjectClaim(state, lock));
        }
        Set<Integer> rejectedPlayers = new HashSet<>();
        for (List<ObjectClaim> claims : claimsByObject.values()) {
            if (claims.size() < 2) {
                continue;
            }
            ObjectClaim owner = winnerClaim(gameContext, claims, round);
            if (owner == null) {
                continue;
            }
            for (ObjectClaim claim : claims) {
                if (claim.state.getPlayerId() == owner.state.getPlayerId()) {
                    continue;
                }
                keeper.addActionRejectedEvent(roundEvents, round, claim.state, "OBJECT_BUSY", owner.lock);
                rejectedPlayers.add(claim.state.getPlayerId());
            }
        }
        return rejectedPlayers;
    }

    /**
     * 拦截正在被对手读条占用的皇榜任务。
     */
    boolean rejectIfTaskObjectBusy(GameContext gameContext, LycheeTeamState state, String taskId,
                                   int round, LycheeRoundEvents roundEvents, LycheeGameRoleKeeper keeper) {
        return rejectIfObjectBusy(gameContext, state, taskObjectKey(taskId), round, roundEvents, keeper);
    }

    /**
     * 拦截正在被对手读条占用的资源库存。
     */
    boolean rejectIfResourceObjectBusy(GameContext gameContext, LycheeTeamState state, String targetNodeId,
                                        String resourceType, int round, LycheeRoundEvents roundEvents,
                                        LycheeGameRoleKeeper keeper) {
        return rejectIfObjectBusy(gameContext, state, resourceObjectKey(targetNodeId, resourceType),
                round, roundEvents, keeper);
    }

    /**
     * 在主动作进入具体处理前拦截公共对象忙。
     */
    boolean rejectIfActionObjectBusy(GameContext gameContext, LycheeTeamState state, RoleAction action,
                                     int round, LycheeRoundEvents roundEvents, LycheeGameRoleKeeper keeper) {
        LycheeObjectProcessLock lock = claimLockForAction(gameContext, state, action, round).orElse(null);
        if (lock == null) {
            return false;
        }
        return rejectIfObjectBusy(gameContext, state, lock.getObjectKey(), round, roundEvents, keeper);
    }

    /** 判断玩家当前是否可以启动新的公共对象读条。 */
    private boolean canStartPublicObjectAction(LycheeTeamState state) {
        return state != null
                && !state.isDelivered()
                && !state.isRetired()
                && (state.getRouteEdgeId() == null || state.getRouteEdgeId().trim().isEmpty())
                && state.getProcessRemainingRound() <= 0
                && state.getCurrentProcessType() == null;
    }

    /** 只读取本回合动作列表的首个主动作。 */
    private RoleAction firstAction(GameActions actions) {
        if (actions == null || actions.getActions() == null || actions.getActions().isEmpty()) {
            return null;
        }
        return actions.getActions().get(0);
    }

    /** 将本回合动作转换为公共对象读条锁候选。 */
    private Optional<LycheeObjectProcessLock> claimLockForAction(GameContext gameContext, LycheeTeamState state,
                                                                 RoleAction action, int round) {
        if (action == null || action.getAction() == null) {
            return Optional.empty();
        }
        if (action.getAction() == ActionType.CLAIM_TASK) {
            return taskService.validTaskClaimForContest(gameContext, state, action, round)
                    .map(task -> taskClaimLock(state, task));
        }
        if (action.getAction() == ActionType.CLAIM_RESOURCE) {
            return resourceClaimLock(gameContext, state, action);
        }
        if (action.getAction() == ActionType.VERIFY_GATE) {
            if (!LycheeGameRoleKeeper.isRushPhase(gameContext, round)) {
                return Optional.empty();
            }
            return gateClaimLock(gameContext, state, action);
        }
        if (action.getAction() != null && action.getAction().isProcessAction()) {
            return processClaimLock(gameContext, state, action);
        }
        if (action.getAction() == ActionType.CLEAR) {
            return obstacleClaimLock(gameContext, state, action);
        }
        if (action.getAction() == ActionType.FORCED_PASS) {
            return forcedPassClaimLock(gameContext, state, action.getTargetNodeId());
        }
        if (action.getAction() == ActionType.SET_GUARD) {
            return setGuardClaimLock(gameContext, state, action);
        }
        if (action.getAction() == ActionType.BREAK_GUARD) {
            return breakGuardClaimLock(gameContext, state, action);
        }
        return Optional.empty();
    }

    /** 构造皇榜任务读条锁候选。 */
    private LycheeObjectProcessLock taskClaimLock(LycheeTeamState state, LycheeTaskState task) {
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey("CLEAR_OBSTACLE".equals(task.getProcessType())
                ? nodeObjectKey("OBSTACLE", task.getNodeId()) : taskObjectKey(task.getTaskId()));
        lock.setOwnerPlayerId(state.getPlayerId());
        lock.setOwnerProcessType("CLAIM_TASK");
        lock.setTargetNodeId(task.getNodeId());
        lock.setTaskId(task.getTaskId());
        return lock;
    }

    /** 构造资源领取读条锁候选。 */
    private Optional<LycheeObjectProcessLock> resourceClaimLock(GameContext gameContext, LycheeTeamState state,
                                                               RoleAction action) {
        String targetNodeId = action.getTargetNodeId();
        String resourceType = action.getResourceType();
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            return Optional.empty();
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || resourceType == null || resourceType.trim().isEmpty()
                || nodeState.getResourceStock().getOrDefault(resourceType, 0) <= 0) {
            return Optional.empty();
        }
        String objectKey = resourceObjectKey(targetNodeId, resourceType);
        if (objectKey == null) {
            return Optional.empty();
        }
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(objectKey);
        lock.setOwnerPlayerId(state.getPlayerId());
        lock.setOwnerProcessType("CLAIM_RESOURCE");
        lock.setTargetNodeId(targetNodeId);
        lock.setResourceType(resourceType);
        return Optional.of(lock);
    }

    /** 构造宫门验核读条锁候选。 */
    private Optional<LycheeObjectProcessLock> gateClaimLock(GameContext gameContext, LycheeTeamState state,
                                                            RoleAction action) {
        if (state.isVerified()) {
            return Optional.empty();
        }
        String targetNodeId = action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || !Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            return Optional.empty();
        }
        String nodeType = Objects.toString(nodeState.getNodeType(), "");
        String processType = Objects.toString(nodeState.getProcessType(), "");
        if (!"GATE".equalsIgnoreCase(nodeType) && !"VERIFY".equalsIgnoreCase(processType)
                && !"S14".equals(targetNodeId)) {
            return Optional.empty();
        }
        return nodeClaimLock(state, "GATE", targetNodeId, "VERIFY_GATE");
    }

    /** 构造通用处理点读条锁候选。 */
    private Optional<LycheeObjectProcessLock> processClaimLock(GameContext gameContext, LycheeTeamState state,
                                                               RoleAction action) {
        String targetNodeId = action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        if (!Objects.equals(targetNodeId, state.getCurrentNodeId())) {
            return Optional.empty();
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || nodeState.getProcessType() == null || nodeState.getProcessType().trim().isEmpty()) {
            return Optional.empty();
        }
        if ("VERIFY".equals(nodeState.getProcessType())) {
            return Optional.empty();
        }
        if (action.getAction() != null && action.getAction().isDockAction()
                && !"BOARD".equals(nodeState.getProcessType())) {
            return Optional.empty();
        }
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(processObjectKey(targetNodeId, nodeState.getProcessType()));
        lock.setOwnerPlayerId(state.getPlayerId());
        lock.setOwnerProcessType(nodeState.getProcessType());
        lock.setTargetNodeId(targetNodeId);
        return Optional.of(lock);
    }

    /** 构造障碍清理读条锁候选。 */
    private Optional<LycheeObjectProcessLock> obstacleClaimLock(GameContext gameContext, LycheeTeamState state,
                                                                RoleAction action) {
        String targetNodeId = action.getTargetNodeId();
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            targetNodeId = state.getCurrentNodeId();
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (nodeState == null || !nodeState.isHasObstacle()) {
            return Optional.empty();
        }
        if (!Objects.equals(state.getCurrentNodeId(), targetNodeId)
                && !LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), targetNodeId).isPresent()) {
            return Optional.empty();
        }
        return nodeClaimLock(state, "OBSTACLE", targetNodeId, "CLEAR_OBSTACLE");
    }

    /** 构造按节点独占的公共对象锁候选。 */
    private Optional<LycheeObjectProcessLock> forcedPassClaimLock(GameContext gameContext, LycheeTeamState state,
                                                                  String targetNodeId) {
        String objectKey = forcedPassObjectKey(gameContext, state, targetNodeId);
        if (objectKey == null) {
            return Optional.empty();
        }
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(objectKey);
        lock.setOwnerPlayerId(state.getPlayerId());
        lock.setOwnerProcessType("FORCED_PASS");
        lock.setTargetNodeId(targetNodeId);
        return Optional.of(lock);
    }

    /** 只有当前位置可设卡且节点未被有效设卡占用时，才参与同帧 GUARD 锁裁决。 */
    private Optional<LycheeObjectProcessLock> setGuardClaimLock(GameContext gameContext, LycheeTeamState state,
                                                                RoleAction action) {
        if (!guardService.canStartSetGuardProcess(gameContext, state, action)) {
            return Optional.empty();
        }
        String targetNodeId = action.getTargetNodeId();
        return nodeClaimLock(state, "GUARD", targetNodeId, ActionType.SET_GUARD.name());
    }

    /** 只有相邻敌方有效设卡才参与同帧 GUARD 锁裁决，避免非法远程攻坚先占锁。 */
    private Optional<LycheeObjectProcessLock> breakGuardClaimLock(GameContext gameContext, LycheeTeamState state,
                                                                  RoleAction action) {
        String targetNodeId = action == null ? null : action.getTargetNodeId();
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        if (state == null || nodeState == null || !canReachNodeTarget(gameContext, state, targetNodeId)) {
            return Optional.empty();
        }
        int goodFruit = action == null ? 0 : action.getGoodFruit();
        int badFruit = action == null ? 0 : action.getBadFruit();
        if (goodFruit < 0 || goodFruit > 2 || badFruit < 0 || badFruit > 2) {
            return Optional.empty();
        }
        LycheeGuardState guard = nodeState.getGuard();
        String teamId = state.getCamp() == null ? null : state.getCamp().name();
        if (guard == null || !guard.isActive() || Objects.equals(guard.getOwnerTeamId(), teamId)) {
            return Optional.empty();
        }
        return nodeClaimLock(state, "GUARD", targetNodeId, ActionType.BREAK_GUARD.name());
    }

    private boolean canReachNodeTarget(GameContext gameContext, LycheeTeamState state, String targetNodeId) {
        if (state == null || targetNodeId == null || Objects.equals(state.getCurrentNodeId(), targetNodeId)) {
            return false;
        }
        return LycheeGameRoleKeeper.findEdge(LycheeGameRoleKeeper.getStartMap(gameContext),
                state.getCurrentNodeId(), targetNodeId).isPresent();
    }

    private Optional<LycheeObjectProcessLock> nodeClaimLock(LycheeTeamState state, String objectType,
                                                            String targetNodeId, String processType) {
        if (state == null || targetNodeId == null || targetNodeId.trim().isEmpty()) {
            return Optional.empty();
        }
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(nodeObjectKey(objectType, targetNodeId));
        lock.setOwnerPlayerId(state.getPlayerId());
        lock.setOwnerProcessType(processType);
        lock.setTargetNodeId(targetNodeId);
        return Optional.of(lock);
    }

    /**
     * 如果对象已被对手占用，则写入可解释拒绝事件，且不按非法动作处理。
     */
    private boolean rejectIfObjectBusy(GameContext gameContext, LycheeTeamState state, String objectKey,
                                       int round, LycheeRoundEvents roundEvents, LycheeGameRoleKeeper keeper) {
        if (objectKey == null) {
            return false;
        }
        LycheeObjectProcessLock lock = findBusyLock(gameContext, state, objectKey).orElse(null);
        if (lock == null) {
            return false;
        }
        keeper.addActionRejectedEvent(roundEvents, round, state, "OBJECT_BUSY", lock);
        return true;
    }

    /**
     * 同时检查回合开始快照和当前实时读条，覆盖“本 Tick 先完成”和“本 Tick 新启动”两种情况。
     */
    private Optional<LycheeObjectProcessLock> findBusyLock(GameContext gameContext, LycheeTeamState state,
                                                           String objectKey) {
        LycheeObjectProcessLock snapshotLock = LycheeGameRoleKeeper.matchState(gameContext)
                .getObjectProcessLocks()
                .get(objectKey);
        if (snapshotLock != null && snapshotLock.getOwnerPlayerId() != state.getPlayerId()) {
            return Optional.of(snapshotLock);
        }
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .filter(other -> other.getPlayerId() != state.getPlayerId())
                .map(other -> activeLock(gameContext, other))
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(lock -> Objects.equals(lock.getObjectKey(), objectKey))
                .findFirst();
    }

    /**
     * 从队伍当前读条状态投影出公共对象锁；非公共对象读条不生成锁。
     */
    private Optional<LycheeObjectProcessLock> activeLock(GameContext gameContext, LycheeTeamState state) {
        if (state == null || state.getProcessRemainingRound() <= 0) {
            return Optional.empty();
        }
        String objectKey;
        if ("CLAIM_TASK".equals(state.getCurrentProcessType())) {
            LycheeTaskState task = taskService.findTask(gameContext, state.getProcessTaskId()).orElse(null);
            objectKey = task != null && "CLEAR_OBSTACLE".equals(task.getProcessType())
                    ? nodeObjectKey("OBSTACLE", task.getNodeId()) : taskObjectKey(state.getProcessTaskId());
        } else if ("CLAIM_RESOURCE".equals(state.getCurrentProcessType())) {
            objectKey = resourceObjectKey(state.getProcessTargetNodeId(), state.getProcessResourceType());
        } else if ("VERIFY_GATE".equals(state.getCurrentProcessType())) {
            objectKey = nodeObjectKey("GATE", state.getProcessTargetNodeId());
        } else if ("CLEAR_OBSTACLE".equals(state.getCurrentProcessType())) {
            objectKey = nodeObjectKey("OBSTACLE", state.getProcessTargetNodeId());
        } else if ("FORCED_PASS".equals(state.getCurrentProcessType())) {
            objectKey = forcedPassObjectKey(gameContext, state, state.getProcessTargetNodeId());
        } else if ("SET_GUARD".equals(state.getCurrentProcessType())
                || "BREAK_GUARD".equals(state.getCurrentProcessType())) {
            objectKey = nodeObjectKey("GUARD", state.getProcessTargetNodeId());
        } else {
            objectKey = processObjectKey(state.getProcessTargetNodeId(), state.getCurrentProcessType());
        }
        if (objectKey == null) {
            return Optional.empty();
        }
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(objectKey);
        lock.setOwnerPlayerId(state.getPlayerId());
        lock.setOwnerProcessType(state.getCurrentProcessType());
        lock.setTargetNodeId(state.getProcessTargetNodeId());
        lock.setResourceType(state.getProcessResourceType());
        lock.setTaskId(state.getProcessTaskId());
        return Optional.of(lock);
    }

    /** 按对象级公平顺序选出本 Tick 允许启动读条的一方。 */
    private ObjectClaim winnerClaim(GameContext gameContext, List<ObjectClaim> claims, int round) {
        if (claims == null || claims.isEmpty()) {
            return null;
        }
        List<Integer> playerIds = new ArrayList<>();
        for (ObjectClaim claim : claims) {
            playerIds.add(claim.state.getPlayerId());
        }
        String objectKey = claims.get(0).lock.getObjectKey();
        ResolveOrderPolicy policy = LycheeGameRoleKeeper.resolveOrderPolicy(gameContext);
        List<Integer> orderedPlayerIds = policy.playerIdsInFairConflictOrder(
                gameContext, playerIds, ResolvePhase.OBJECT_LOCK, round, objectKey);
        for (Integer playerId : orderedPlayerIds) {
            for (ObjectClaim claim : claims) {
                if (Objects.equals(playerId, claim.state.getPlayerId())) {
                    policy.recordFairConflictWinner(gameContext, playerIds,
                            ResolvePhase.OBJECT_LOCK, round, objectKey, claim.state.getPlayerId());
                    return claim;
                }
            }
        }
        ObjectClaim fallback = claims.get(0);
        policy.recordFairConflictWinner(gameContext, playerIds,
                ResolvePhase.OBJECT_LOCK, round, objectKey, fallback.state.getPlayerId());
        return fallback;
    }

    /** 本回合同对象读条候选。 */
    private static class ObjectClaim {
        /** 发起读条的玩家队伍状态。 */
        private final LycheeTeamState state;

        /** 玩家本回合想占用的公共对象锁。 */
        private final LycheeObjectProcessLock lock;

        ObjectClaim(LycheeTeamState state, LycheeObjectProcessLock lock) {
            this.state = state;
            this.lock = lock;
        }
    }

    /** 生成任务对象锁 key。 */
    private String taskObjectKey(String taskId) {
        if (taskId == null || taskId.trim().isEmpty()) {
            return null;
        }
        return TASK_KEY_PREFIX + taskId;
    }

    /** 生成资源对象锁 key。 */
    private String resourceObjectKey(String targetNodeId, String resourceType) {
        if (targetNodeId == null || targetNodeId.trim().isEmpty()
                || resourceType == null || resourceType.trim().isEmpty()) {
            return null;
        }
        return RESOURCE_KEY_PREFIX + targetNodeId + ":" + resourceType;
    }

    /** 生成通用处理对象锁 key。 */
    private String processObjectKey(String targetNodeId, String processType) {
        if (targetNodeId == null || targetNodeId.trim().isEmpty()
                || processType == null || processType.trim().isEmpty()) {
            return null;
        }
        return "PROCESS:" + targetNodeId + ":" + processType;
    }

    /** 生成节点型公共对象锁 key。 */
    private String forcedPassObjectKey(GameContext gameContext, LycheeTeamState state, String targetNodeId) {
        if (state == null || targetNodeId == null || targetNodeId.trim().isEmpty()) {
            return null;
        }
        LycheeNodeState nodeState = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(targetNodeId);
        String teamId = state.getCamp() == null ? null : state.getCamp().name();
        LycheeGuardState guard = nodeState == null ? null : nodeState.getGuard();
        if (guard != null && guard.isActive() && !Objects.equals(guard.getOwnerTeamId(), teamId)) {
            return "PASS:" + targetNodeId + ":" + guard.getOwnerTeamId();
        }
        if (nodeState != null && nodeState.isHasObstacle()) {
            return "PASS:" + targetNodeId + ":OBSTACLE:" + teamId;
        }
        return nodeObjectKey("PASS", targetNodeId);
    }

    private String nodeObjectKey(String objectType, String targetNodeId) {
        if (objectType == null || objectType.trim().isEmpty()
                || targetNodeId == null || targetNodeId.trim().isEmpty()) {
            return null;
        }
        return objectType + ":" + targetNodeId;
    }
}
