package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
/**
 * @FileName GameBattlefield
 * @Description 游戏对战
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Slf4j
public class GameBattlefield {

    @Getter
    @Setter
    private GameStatus status = GameStatus.IDLE;

    @Getter
    @Setter
    private GameMap gameMap = new GenericGameMap();

    @Getter
    @Setter
    private Map<Integer, GamePlayerMetadata> gamePlayers = new ConcurrentHashMap<>();

    public boolean isPlayersOnline(int playerNumber) {
        return gamePlayers.size() >= playerNumber && gamePlayers.values()
                .stream()
                .allMatch(GamePlayerMetadata::isOnline);
    }

    public boolean isGameOver() {
        return this.status == GameStatus.OVER;
    }
}
