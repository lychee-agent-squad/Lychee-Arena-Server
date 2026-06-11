package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
/**
 * @FileName GameStart
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameStart {
    /** 对战 ID。 */
    private String matchId = "match_001";

    /** 规则版本号。 */
    private String rulesVersion = "4.1";

    /** 随机种子摘要。 */
    private String seedHash;

    /** 回合号。 */
    private int round = 1;

    /** 帧序号。 */
    private int tick = 0;

    /** 总持续回合数。 */
    private int durationRound = 600;

    /** 地图配置映射表。 */
    private GameStartMap map;

    /** 玩家列表。 */
    private List<GameStartPlayer> players = new ArrayList<>();

    /** 地图站点列表。 */
    private List<GameMapNode> nodes = new ArrayList<>();

    /** 地图路线边列表。 */
    private List<GameMapEdge> edges = new ArrayList<>();

    /** 前端渲染路线折线列表。 */
    private List<Object> routePaths = new ArrayList<>();

    /** 资源持有表列表。 */
    private List<Object> resources = new ArrayList<>();

    /** 任务模板列表。 */
    private List<Object> taskTemplates = new ArrayList<>();

    /**
     * 指定玩家开始游戏
     *
     * @param players 玩家列表
     * @return 创建游戏开始对象
     */
    public static GameStart withPlayers(GameStartPlayer... players) {
        GameStart gameStart = new GameStart();
        Collections.addAll(gameStart.players, players);
        return gameStart;
    }

    /**
     * 在指定地图上游戏
     *
     * @param gameStartMap 游戏开始地图
     * @return 当前对象
     */
    public GameStart playOnMap(GameStartMap gameStartMap) {
        this.map = gameStartMap;
        if (gameStartMap != null) {
            this.nodes = gameStartMap.getNodes();
            this.edges = gameStartMap.getEdges();
            this.routePaths = gameStartMap.getRoutePaths();
        }
        return this;
    }
}
