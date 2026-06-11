package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
/**
 * @FileName GameStartMap
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameStartMap {
    /** 地图结构版本。 */
    private String schemaVersion;

    /** 地图 ID。 */
    private String mapId;

    /** 地图名称。 */
    private String mapName;

    /** 设计版本。 */
    private String designVersion;

    /** 地图配置文件名。 */
    private String mapConfigFile;

    /** 消息载荷。 */
    private String data;

    /** 地图 X 轴宽度。 */
    private int maxX;

    /** 地图 Y 轴高度。 */
    private int maxY;

    /**
     * 可选分层数据，给 Cocos 回放/渲染使用；服务端第一版仍以 data 兼容旧格式。
     */
    private Map<String, String> layers = new HashMap<>();

    /**
     * 路线图站点。主车队移动按站点和边结算，不在网格上自由寻路。
     */
    private List<GameMapNode> nodes = new ArrayList<>();

    /**
     * 站点之间的路线边，distance 表示移动需要的 Tick 数。
     */
    private List<GameMapEdge> edges = new ArrayList<>();

    /**
     * Unity 地图格式中的渲染折线路径；服务端逻辑不直接寻路使用，但 Reply 必须原样带给前端。
     */
    private List<Object> routePaths = new ArrayList<>();
}
