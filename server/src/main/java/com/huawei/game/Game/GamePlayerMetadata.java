package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedList;
import java.util.List;
/**
 * @FileName GamePlayerMetadata
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GamePlayerMetadata {
    private int playerId;

    private String playerName;

    private String version;

    private CampType camp = CampType.NONE;

    private int supplies = 100;

    private int morale;

    private boolean online = false;

    public GamePlayerMetadata(int playerId) {
        this.playerId = playerId;
    }
}
