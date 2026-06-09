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
    private String type = "over";

    private String matchId = "match_001";

    private int overRound;

    private int winnerPlayerId;

    private List<GameOverPlayer> players = new ArrayList<>();
}
