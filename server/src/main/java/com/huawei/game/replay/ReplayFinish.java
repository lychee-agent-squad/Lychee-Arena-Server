package com.huawei.game.replay;
import com.huawei.game.Game.GameOverPlayer;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
/**
 * @FileName ReplayFinish
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayFinish {
    /** 类型标识。 */
    private String type = "over";

    /** 对战 ID。 */
    private String matchId = "";

    /** 结束回合。 */
    private int overRound;

    /** 获胜玩家 ID。 */
    private String resultType = "NORMAL";

    private String overReason = "TIME_LIMIT";

    private Integer winnerPlayerId;

    /** 玩家列表。 */
    private List<GameOverPlayer> players = new ArrayList<>();
}
