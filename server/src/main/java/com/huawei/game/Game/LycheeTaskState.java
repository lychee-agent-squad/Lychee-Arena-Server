package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeTaskState {
    /** 皇榜任务 ID。 */
    private String taskId;

    /** 任务模板 ID。 */
    private String taskTemplateId;

    /** 名称。 */
    private String name;

    /** 站点 ID。 */
    private String nodeId;

    /** 任务所属路线桶：ROAD、WATER、MOUNTAIN 或 BRANCH。 */
    private String routeBucket;

    /** 处理类型。 */
    private String processType;

    /** 处理回合数。 */
    private int processRound;

    /** 任务分值。 */
    private int score;

    /** 刷新回合。 */
    private int refreshRound;

    /** 过期回合。 */
    private int expireRound;

    /** 是否生效。 */
    private boolean active = true;

    /** 是否完成。 */
    private boolean completed;

    /** 是否失败。 */
    private boolean failed;

    /** 失败原因。 */
    private String failureReason;

    /** 归属玩家 ID。 */
    private int ownerPlayerId;

    /** 保护期内唯一允许完成该任务的玩家 ID，0 表示无保护期。 */
    private int protectionPlayerId;
}
