package com.huawei.game.replay;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.LycheeWeatherEvent;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
/**
 * @FileName ReplayStart
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayStart {
    /** 类型标识。 */
    private String type = "start";

    /** 对战 ID。 */
    private String matchId = "";

    /** 规则版本号。 */
    private String rulesVersion = "3.9";

    /** 对战随机种子。 */
    private long seed = 20260609L;

    /** 总持续回合数。 */
    private int durationRound = 600;

    /** 地图 ID。 */
    private Object mapId;

    /** 地图配置文件名。 */
    private String mapConfigFile;

    /** 地图配置映射表。 */
    private GameStartMap map;

    /** 玩家列表。 */
    private List<ReplayPlayer> players = new ArrayList<>();

    /** 地图站点列表。 */
    private List<GameMapNode> nodes = new ArrayList<>();

    /** 地图路线边列表。 */
    private List<GameMapEdge> edges = new ArrayList<>();

    /** 前端渲染路线折线列表。 */
    private List<Object> routePaths = new ArrayList<>();

    /**
     * Reply v2 使用 weatherSchedule；weatherEvents 保留给既有测试和老回放工具。
     */
    /** 本局资源初始投放配置。 */
    private List<Object> resources = new ArrayList<>();

    /** 本局任务模板配置。 */
    private List<Object> taskTemplates = new ArrayList<>();

    private List<LycheeWeatherEvent> weatherSchedule = new ArrayList<>();

    /** 天气事件列表。 */
    private List<LycheeWeatherEvent> weatherEvents = new ArrayList<>();

    /** 设置天气计划列表。 */
    public void setWeatherSchedule(List<LycheeWeatherEvent> weatherSchedule) {
        this.weatherSchedule = weatherSchedule == null ? new ArrayList<>() : weatherSchedule;
    }

    /** 设置天气事件列表。 */
    public void setWeatherEvents(List<LycheeWeatherEvent> weatherEvents) {
        this.weatherEvents = weatherEvents == null ? new ArrayList<>() : weatherEvents;
    }
}
