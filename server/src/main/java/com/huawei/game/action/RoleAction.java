package com.huawei.game.action;

import com.alibaba.fastjson.annotation.JSONField;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RoleAction {
    /** 动作类型。 */
    @JSONField(deserializeUsing = ActionTypeDeserializer.class)
    private ActionType action;

    /** 目标站点 ID。 */
    private String targetNodeId;

    /** 资源类型。 */
    private String resourceType;

    /** 争夺窗口 ID。 */
    private String contestId;

    /** 窗口争夺出牌。 */
    private String card;

    /** 宫宴冲刺战术。 */
    private String rushTactic;

    /** 皇榜任务 ID。 */
    private String taskId;

    /** 额外好果数量。 */
    @lombok.Builder.Default
    private int extraGoodFruit = 0;

    /** 好果数量。 */
    @lombok.Builder.Default
    private int goodFruit = 0;

    /** 坏果数量。 */
    @lombok.Builder.Default
    private int badFruit = 0;

    /** 服务端生成的系统动作，例如主动作冲突后的系统 WAIT。 */
    @lombok.Builder.Default
    private boolean systemGenerated = false;
}
