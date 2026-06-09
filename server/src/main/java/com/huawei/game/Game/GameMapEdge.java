package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * 站点路线边配置。distance 按 Tick 计，bidirectional=true 时可双向通行。
 */
@Getter
@Setter
public class GameMapEdge {
    private String edgeId;

    private String fromNode;

    private String toNode;

    private String fromNodeId;

    private String toNodeId;

    private String routeType;

    private int distance;

    private boolean bidirectional = true;

    private String pathId;

    public void setFromNode(String fromNode) {
        this.fromNode = fromNode;
        this.fromNodeId = fromNode;
    }

    public void setToNode(String toNode) {
        this.toNode = toNode;
        this.toNodeId = toNode;
    }

    public void setFromNodeId(String fromNodeId) {
        this.fromNodeId = fromNodeId;
        this.fromNode = fromNodeId;
    }

    public void setToNodeId(String toNodeId) {
        this.toNodeId = toNodeId;
        this.toNode = toNodeId;
    }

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
