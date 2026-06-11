package com.huawei.game.Game;

import lombok.Getter;

@Getter
public enum GameRecorder {
    INSTANCE;

    /** 游戏初始化时间。 */
    private long gameInitiateTime;

    /** 游戏开始时间。 */
    private long gameStartTime;

    /** 设置游戏初始化时间。 */
    public void setGameInitiateTime(long gameInitiateTime) {
        this.gameInitiateTime = gameInitiateTime;
    }

    /** 设置游戏开始时间。 */
    public void setGameStartTime(long gameStartTime) {
        this.gameStartTime = gameStartTime;
    }
}
