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

    LycheeObjectProcessLockService(LycheeTaskService taskService) {
        this.taskService = taskService;
    }

    /**
     * 在普通动作执行前刷新本回合锁快照，避免同一 Tick 内先完成读条的一方造成处理顺序偏差。
     */
    void refreshRoundLocks(GameContext gameContext) {
        Map<String, LycheeObjectProcessLock> locks = LycheeGameRoleKeeper.matchState(gameContext)
                .getObjectProcessLocks();
        locks.clear();
        for (LycheeTeamState state : LycheeGameRoleKeeper.getTeamStates(gameContext)) {
            activeLock(state).ifPresent(lock -> locks.put(lock.getObjectKey(), lock));
        }
    }

    /**
     * 拦截同一 Tick 内双方同时启动的同对象读条。
     *
     * <p>可窗口化对象仍优先由窗口争夺处理；这里只兜底非窗口对象或未进入窗口的公共对象。
     * 命中后双方都收到 OBJECT_BUSY，不按玩家处理顺序让任一方先占用对象。</p>
     */
    Set<Integer> rejectSameRoundObjectConflicts(GameContext gameContext, Map<Integer, GameActions> actionMap,
                                                Set<Integer> ignoredPlayers, int round,
                                                LycheeRoundEvents roundEvents, LycheeGameRoleKeeper keeper) {
        if (actionMap == null || actionMap.isEmpty()) {
            return Collections.emptySet();
        }
        Set<Integer> skippedPlayers = ignoredPlayers == null ? Collections.emptySet() : ignoredPlayers;
        Map<String, List<ObjectClaim>> claimsByObject = new LinkedHashMap<>();
        for (GameActions actions : actionMap.values()) {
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
            LycheeObjectProcessLock conflictLock = roundConflictLock(claims.get(0).lock);
            for (ObjectClaim claim : claims) {
                keeper.addActionRejectedEvent(roundEvents, round, claim.state, "OBJECT_BUSY", conflictLock);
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

    /** 判断玩家当前是否可以启动新的公共对象读条。 */
    private boolean canStartPublicObjectAction(LycheeTeamState state) {
        return state != null
                && !state.isDelivered()
                && !state.isRetired()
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
        return Optional.empty();
    }

    /** 构造皇榜任务读条锁候选。 */
    private LycheeObjectProcessLock taskClaimLock(LycheeTeamState state, LycheeTaskState task) {
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(taskObjectKey(task.getTaskId()));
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

    /** 用 ownerPlayerId=0 表示本回合同步冲突，不偏向任意玩家。 */
    private LycheeObjectProcessLock roundConflictLock(LycheeObjectProcessLock source) {
        LycheeObjectProcessLock lock = new LycheeObjectProcessLock();
        lock.setObjectKey(source.getObjectKey());
        lock.setOwnerPlayerId(0);
        lock.setOwnerProcessType("ROUND_CONFLICT");
        lock.setTargetNodeId(source.getTargetNodeId());
        lock.setResourceType(source.getResourceType());
        lock.setTaskId(source.getTaskId());
        return lock;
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
                .map(this::activeLock)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .filter(lock -> Objects.equals(lock.getObjectKey(), objectKey))
                .findFirst();
    }

    /**
     * 从队伍当前读条状态投影出公共对象锁；非公共对象读条不生成锁。
     */
    private Optional<LycheeObjectProcessLock> activeLock(LycheeTeamState state) {
        if (state == null || state.getProcessRemainingRound() <= 0) {
            return Optional.empty();
        }
        String objectKey;
        if ("CLAIM_TASK".equals(state.getCurrentProcessType())) {
            objectKey = taskObjectKey(state.getProcessTaskId());
        } else if ("CLAIM_RESOURCE".equals(state.getCurrentProcessType())) {
            objectKey = resourceObjectKey(state.getProcessTargetNodeId(), state.getProcessResourceType());
        } else {
            return Optional.empty();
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
}
