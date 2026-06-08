package com.huawei.game.Game;

import lombok.Getter;

@Getter
public enum GameRecorder {
    INSTANCE;

    private long gameInitiateTime;

    private long gameStartTime;

    public void setGameInitiateTime(long gameInitiateTime) {
        this.gameInitiateTime = gameInitiateTime;
    }

    public void setGameStartTime(long gameStartTime) {
        this.gameStartTime = gameStartTime;
    }
}
