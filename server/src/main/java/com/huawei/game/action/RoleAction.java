package com.huawei.game.action;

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
    private ActionType action;

    private String targetNodeId;

    private String resourceType;

    private String contestId;

    private String card;

    private String rushTactic;

    private String taskId;

    @lombok.Builder.Default
    private int extraGoodFruit = 0;

    @lombok.Builder.Default
    private int goodFruit = 0;

    @lombok.Builder.Default
    private int badFruit = 0;
}
