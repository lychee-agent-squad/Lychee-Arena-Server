package com.huawei.game.Game;
import com.huawei.game.config.LycheeRuleSet;
import lombok.Getter;
import lombok.Setter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
     * 可选分层数据，给 Cocos 回放/渲染使用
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

    /** 天气类型到地图天气区域编码、渲染方式的映射。 */
    private Map<String, WeatherRegionRule> weatherRegionRule = new LinkedHashMap<>();

    /**
     * 可选玩法绑定。存在时，地图相关点位从 map_config.json 派生；不存在时兼容旧 rule-set 配置。
     */
    private GameplayConfig gameplay;

    @Getter
    @Setter
    public static class GameplayConfig {
        /** 地图语义角色点位。 */
        private GameplayRoles roles = new GameplayRoles();

        /** 资源库存点位。 */
        private List<LycheeRuleSet.ResourceStock> resources = new ArrayList<>();

        /** 可处理站点点位。 */
        private List<LycheeRuleSet.ProcessNodeRule> processNodes = new ArrayList<>();

        /** 任务模板候选点位，key 为任务模板 ID。 */
        private Map<String, List<String>> taskCandidates = new LinkedHashMap<>();

        /** 路线任务桶，key 为 ROAD/WATER/MOUNTAIN/BRANCH。 */
        private Map<String, List<String>> routeTaskBuckets = new LinkedHashMap<>();

        /** 障碍候选点位。 */
        private List<String> obstacleCandidateNodeIds = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class GameplayRoles {
        /** 起点站点 ID。 */
        private String startNodeId;

        /** 终点站点 ID 列表。 */
        private List<String> terminalNodeIds = new ArrayList<>();

        /** 宫门站点 ID。 */
        private String gateNodeId;

        /** 安全区站点 ID 列表。 */
        private List<String> safeZoneNodeIds = new ArrayList<>();

        /** 重新验核站点 ID。 */
        private String reverifyNodeId;

        /** 宫宴冲刺提前触发排除点位。 */
        private List<String> rushExcludedNodeIds = new ArrayList<>();
    }
    @Getter
    @Setter
    public static class WeatherRegionRule {
        /** 天气区域格子中的编码值。 */
        private int weatherRegionCode;

        /** 前端渲染方式，例如 FULLSCREEN_OVERLAY 或 REGION_OVERLAY。 */
        private String renderMode;
    }
}
