package com.huawei.game.Game;

/**
 * @FileName GameRoleKeeper
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public interface GameRoleKeeper {

    /**
     * 游戏初始化（驿站，码头，关隘，宫门点，御前急令点）
     *
     * @param gameContext 游戏上下文
     */
    void init(GameContext gameContext);

    /**
     * 动作开始前
     *
     * @param gameContext 游戏上下文
     */
    void beforeAction(com.huawei.game.Game.GameContext gameContext);

    /**
     * 执行动作
     *
     * @param gameContext 游戏上下文
     */
    void action(com.huawei.game.Game.GameContext gameContext);

    /**
     * 动作结束后
     *
     * @param gameContext 游戏上下文
     */
    void afterAction(com.huawei.game.Game.GameContext gameContext);

    /**
     * 获取执行顺序
     *
     * @return 执行顺序
     */
    int getOrder();
}
