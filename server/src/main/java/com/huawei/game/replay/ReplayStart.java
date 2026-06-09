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
    private String type = "start";

    private String matchId = "match_001";

    private String rulesVersion = "3.9";

    private long seed = 20260609L;

    private int durationRound = 600;

    private Object mapId;

    private String mapConfigFile;

    private GameStartMap map;

    private List<ReplayPlayer> players = new ArrayList<>();

    private List<GameMapNode> nodes = new ArrayList<>();

    private List<GameMapEdge> edges = new ArrayList<>();

    private List<Object> routePaths = new ArrayList<>();

    /**
     * Reply v2 使用 weatherSchedule；weatherEvents 保留给既有测试和老回放工具。
     */
    private List<LycheeWeatherEvent> weatherSchedule = new ArrayList<>();

    private List<LycheeWeatherEvent> weatherEvents = new ArrayList<>();

    public void setWeatherSchedule(List<LycheeWeatherEvent> weatherSchedule) {
        this.weatherSchedule = weatherSchedule == null ? new ArrayList<>() : weatherSchedule;
    }

    public void setWeatherEvents(List<LycheeWeatherEvent> weatherEvents) {
        this.weatherEvents = weatherEvents == null ? new ArrayList<>() : weatherEvents;
    }
}
