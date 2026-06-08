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
    private GameStartMap map;

    private List<GameStartPlayer> players = new ArrayList<>();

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
        return this;
    }
}
