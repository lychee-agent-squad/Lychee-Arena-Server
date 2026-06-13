package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 站点路线边配置。distance 表示路线逻辑距离，bidirectional=true 时可双向通行。
 */
@Getter
@Setter
public class GameMapEdge {
    /** 路线边 ID。 */
    private String edgeId;

    /** 起始站点 ID。 */
    private String fromNode;

    /** 目标站点 ID。 */
    private String toNode;

    /** 起始站点别名 ID。 */
    private String fromNodeId;

    /** 目标站点别名 ID。 */
    private String toNodeId;

    /** 当前路线类型。 */
    private String routeType;

    /** 路线距离。 */
    private int distance;

    /** 是否双向通行。 */
    private boolean bidirectional = true;

    /** 路径 ID。 */
    private String pathId;

    /** 设置起始站点 ID。 */
    public void setFromNode(String fromNode) {
        this.fromNode = fromNode;
        this.fromNodeId = fromNode;
    }

    /** 设置目标站点 ID。 */
    public void setToNode(String toNode) {
        this.toNode = toNode;
        this.toNodeId = toNode;
    }

    /** 设置起始站点别名 ID。 */
    public void setFromNodeId(String fromNodeId) {
        this.fromNodeId = fromNodeId;
        this.fromNode = fromNodeId;
    }

    /** 设置目标站点别名 ID。 */
    public void setToNodeId(String toNodeId) {
        this.toNodeId = toNodeId;
        this.toNode = toNodeId;
    }

    /** 判断路线边是否匹配起止站点。 */
    public boolean matches(String from, String to) {
        if (from == null || to == null) {
            return false;
        }
        if (from.equals(fromNode) && to.equals(toNode)) {
            return true;
        }
        return bidirectional && from.equals(toNode) && to.equals(fromNode);
    }
}
