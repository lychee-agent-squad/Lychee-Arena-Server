package com.huawei.game.action;
import com.huawei.game.model.Position;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import java.util.List;

/**
 * @FileName RoleAction
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RoleAction {
    private int id = -1;

    @lombok.Builder.Default
    private int roleId = -1;

    private ActionType action;

    @lombok.Builder.Default
    private int skillId = -1;

    private Position position;

    /**
     * 路线图模式下的目标站点，例如 S07。
     */
    private String targetNodeId;

    /**
     * Phase3 资源动作使用的资源类型，例如 ICE_BOX。
     */
    private String resourceType;

    /**
     * Phase3 窗口争夺 ID。
     */
    private String contestId;

    /**
     * Phase3 窗口牌，例如 BING_ZHENG。
     */
    private String card;

    /**
     * 终局急策绑定参数，Phase3 中仅保留协议字段。
     */
    private String rushTactic;

    /**
     * 皇榜任务 ID，用于 CLAIM_TASK 领取/处理当前公开任务。
     */
    private String taskId;

    /**
     * SET_GUARD 额外投入好果。
     */
    @lombok.Builder.Default
    private int extraGoodFruit = 0;

    /**
     * BREAK_GUARD 投入好果。
     */
    @lombok.Builder.Default
    private int goodFruit = 0;

    /**
     * BREAK_GUARD 投入坏果。
     */
    @lombok.Builder.Default
    private int badFruit = 0;

    /**
     * PICK选择主车队，必选
     */
    private List<Integer> roles;

    /**
     * MAKE生产小分队，必选
     */
    @lombok.Builder.Default
    private int num = -1;

    // 是否已经执行过
    @lombok.Builder.Default
    private boolean executed = false;
}
