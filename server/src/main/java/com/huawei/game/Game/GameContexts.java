package com.huawei.game.Game;
import java.util.Objects;
/**
 * @FileName GameContexts
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public abstract class GameContexts {
    /** 全局游戏上下文。 */
    private static GameContext gameContext;

    /**
     * Gets the value of gameContext
     *
     * @return the value of gameContext
     */
    public static GameContext getGameContext() {
        return Objects.requireNonNull(gameContext, "The GameContext has not be initialized!");
    }

    /**
     * Sets the gameContext
     * <p>You can use getGameContext() to get the value of gameContext</p>
     *
     * @param gameContext gameContext
     */
    public static void setGameContext(GameContext gameContext) {
        GameContexts.gameContext = gameContext;
    }
}
