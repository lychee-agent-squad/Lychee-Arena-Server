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
    private String matchId = "match_001";

    private int overRound;

    private int winnerPlayerId;

    private List<GameOverPlayer> players = new ArrayList<>();

    public void addPlayer(GameOverPlayer player) {
        this.players.add(player);
    }
}
