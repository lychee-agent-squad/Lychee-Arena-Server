package com.huawei.game.Game;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 公共对象读条锁服务。
 */
class LycheeObjectProcessLockService {
    /** 任务对象标识前缀。 */
    private static final String TASK_KEY_PREFIX = "TASK:";

    /** 资源对象标识前缀。 */
    private static final String RESOURCE_KEY_PREFIX = "RESOURCE:";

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
