package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
/**
 * @FileName GameOver
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameOver {
    /** 对战 ID。 */
    private String matchId = "";

    /** 结束回合。 */
    private int overRound;

    /** 结束类型。 */
    private String resultType = "NORMAL";

    /** 结束原因。 */
    private String overReason = "TIME_LIMIT";

    /** 获胜玩家 ID。 */
    private Integer winnerPlayerId;

    /** 玩家列表。 */
    private List<GameOverPlayer> players = new ArrayList<>();

    /** 添加玩家配置。 */
    public void addPlayer(GameOverPlayer player) {
        this.players.add(player);
    }
}
