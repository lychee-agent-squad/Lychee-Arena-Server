package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class LycheeNodeState {
    /** 站点 ID。 */
    private String nodeId;

    /** 名称。 */
    private String name;

    /** 地图 X 坐标。 */
    private int x;

    /** 地图 Y 坐标。 */
    private int y;

    /** 站点类型。 */
    private String nodeType;

    /** 处理类型。 */
    private String processType;

    /** 处理回合数。 */
    private int processRound;

    /** 是否起点。 */
    private boolean start;

    /** 是否终点。 */
    private boolean terminal;

    /** 是否可见。 */
    private boolean visible = true;

    /** 关隘设卡状态。 */
    private LycheeGuardState guard;

    /** 资源是否可见。 */
    private boolean resourceVisible = true;

    /** 资源库存表。 */
    private Map<String, Integer> resourceStock = new LinkedHashMap<>();

    /** 有效攻坚次数。 */
    private int effectiveCombatCount;

    /** 设卡阻挡次数。 */
    private int guardBlockCount;

    /** 关键关隘攻坚次数。 */
    private int keyPassCombatCount;

    /** 是否存在障碍。 */
    private boolean hasObstacle;

    /** 障碍类型。 */
    private String obstacleType;

    /** 是否允许窗口争夺。 */
    private boolean canWindow = true;

    private List<Map<String, Object>> scouted = new ArrayList<>();

    /** 处理起始站点 ID逻辑。 */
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
