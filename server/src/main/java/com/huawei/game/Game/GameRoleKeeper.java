package com.huawei.game.Game;

import com.huawei.game.model.GameActions;

import java.util.List;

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
     * 游戏开始
     *
     * @param gameContext 游戏上下文
     * @param gameActions 动作消息体
     */
    void start(GameContext gameContext, GameActions gameActions);


    /**
     * 询问行动计划
     *
     * @param gameContext 游戏上下文
     * @return 行动计划
     */
    List<GameActions> inquire(GameContext gameContext);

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
