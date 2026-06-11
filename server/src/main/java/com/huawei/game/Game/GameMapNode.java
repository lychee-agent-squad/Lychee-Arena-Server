package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;

/**
 * 路线图站点配置。第一版只依赖站点 ID、坐标、起点和终点。
 */
@Getter
@Setter
public class GameMapNode {
    /** 站点 ID。 */
    private String nodeId;

    /** 地图节点编码。 */
    private int code;

    /** 名称。 */
    private String name;

    /** 地图 X 坐标。 */
    private int x;

    /** 地图 Y 坐标。 */
    private int y;

    /** 类型标识。 */
    private String type;

    /** 地图图标标识。 */
    private String icon;

    /** 站点类型。 */
    private String nodeType;

    /** 是否起点。 */
    private boolean start;

    /** 是否终点。 */
    private boolean terminal;

    /** 设置类型标识。 */
    public void setType(String type) {
        this.type = type;
        this.nodeType = type;
    }

    /** 设置站点类型。 */
    public void setNodeType(String nodeType) {
        this.nodeType = nodeType;
        this.type = nodeType;
    }
}
