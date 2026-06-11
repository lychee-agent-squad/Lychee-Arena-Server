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

    /** 对战状态。 */
    @Getter
    @Setter
    private GameStatus status = GameStatus.IDLE;

    /** 当前对战地图映射表。 */
    @Getter
    @Setter
    private GameMap gameMap = new GenericGameMap();

    /** 在线玩家元数据表。 */
    @Getter
    @Setter
    private Map<Integer, GamePlayerMetadata> gamePlayers = new ConcurrentHashMap<>();

    /** 判断指定数量的玩家是否都已在线。 */
    public boolean isPlayersOnline(int playerNumber) {
        return gamePlayers.size() >= playerNumber && gamePlayers.values()
                .stream()
                .allMatch(GamePlayerMetadata::isOnline);
    }

    /** 判断当前对战是否已经结束。 */
    public boolean isGameOver() {
        return this.status == GameStatus.OVER;
    }
}
