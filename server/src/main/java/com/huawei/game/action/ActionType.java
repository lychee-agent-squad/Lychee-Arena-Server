package com.huawei.game.action;
/**
 * @FileName ActionType
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public enum ActionType {
    /**
     * 选择主车队
     */
    PICK,
    /**
     * 生产小分队
     */
    MAKE,
    /**
     * 获取增益效果
     */
    BUFF,
    /**
     * 等待，本 Tick 不执行主动操作
     */
    WAIT,
    /**
     * 移动
     */
    MOVE,
    /**
     * 到达终点后交付荔枝
     */
    DELIVER,
    /**
     * 占领驿站
     */
    AC,

    /**
     * 设置关隘
     */
    SG,

    /**
     * 选择路线
     */
    route,

    /**
     * 获取御前急令点
     */
   checkpoint,

    /**
     * 进入码头
     */
    dock;
}
