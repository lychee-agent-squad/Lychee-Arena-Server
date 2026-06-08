package com.huawei.game.Game;
import com.huawei.game.model.Position;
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

    private Map<CampType, Map<String, Integer>> campKillMap = new ConcurrentHashMap<>();

    public boolean isPlayersOnline(int playerNumber) {
        return gamePlayers.size() >= playerNumber && gamePlayers.values()
                .stream()
                .allMatch(GamePlayerMetadata::isOnline);
    }

    public boolean isGameOver() {
        return this.status == GameStatus.OVER;
    }

    public void sweep() {
        // 从战场和地图上移除所有永久死亡的单位
    }
}
