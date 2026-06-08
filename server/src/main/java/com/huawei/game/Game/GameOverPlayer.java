package com.huawei.game.Game;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
/**
 * @FileName GameOverPlayer
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GameOverPlayer {
    private int playerId;

    private String playerName;

    private boolean online = true;

    // 荔枝送达所需时间
    private int timeRound;

    private int overRound;

    // 当前荔枝鲜度
    private int totalGold;

    // 当前小兵总数
    private int soldierNum;
}
