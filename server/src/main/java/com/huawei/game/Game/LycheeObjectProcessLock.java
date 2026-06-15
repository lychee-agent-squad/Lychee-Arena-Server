package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 公共对象读条锁快照。
 */
@Getter
@Setter
class LycheeObjectProcessLock {
    /** 被锁定的公共对象标识。 */
    private String objectKey;

    /** 占用对象读条的玩家 ID。 */
    private int ownerPlayerId;

    /** 占用对象的读条类型。 */
    private String ownerProcessType;

    /** 占用对象所在站点 ID。 */
    private String targetNodeId;

    /** 占用资源类型，非资源读条为空。 */
    private String resourceType;

    /** 占用任务 ID，非任务读条为空。 */
    private String taskId;
}
