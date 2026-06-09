package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
public class LycheeNodeState {
    private String nodeId;

    private String name;

    private int x;

    private int y;

    private String nodeType;

    private String processType;

    private int processRound;

    private boolean start;

    private boolean terminal;

    private boolean visible = true;

    private LycheeGuardState guard;

    private boolean resourceVisible = true;

    private Map<String, Integer> resourceStock = new LinkedHashMap<>();

    private int effectiveCombatCount;

    private int guardBlockCount;

    private int keyPassCombatCount;

    private boolean hasObstacle;

    private String obstacleType;

    private boolean canWindow = true;

    public static LycheeNodeState fromNode(GameMapNode node) {
        LycheeNodeState state = new LycheeNodeState();
        state.setNodeId(node.getNodeId());
        state.setName(node.getName());
        state.setX(node.getX());
        state.setY(node.getY());
        state.setNodeType(node.getNodeType());
        state.setStart(node.isStart());
        state.setTerminal(node.isTerminal());
        return state;
    }
}
