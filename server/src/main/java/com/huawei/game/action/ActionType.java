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
     * 朱雀门宫门验核
     */
    VERIFY_GATE,
    /**
     * 设置关隘/设卡
     */
    SET_GUARD,
    /**
     * 攻坚破关
     */
    BREAK_GUARD,
    /**
     * 强制通行
     */
    FORCED_PASS,
    /**
     * 领取资源
     */
    CLAIM_RESOURCE,
    /**
     * 使用资源
     */
    USE_RESOURCE,
    /**
     * 处理皇榜任务
     */
    CLAIM_TASK,
    /**
     * 主车队清障
     */
    CLEAR,
    /**
     * 执行当前处理站点配置的读条动作，例如 BOARD/WATER_TRANSFER。
     */
    PROCESS,
    SQUAD_SCOUT,
    SQUAD_CLEAR,
    SQUAD_REINFORCE,
    SQUAD_WEAKEN,
    WINDOW_CARD,
    RUSH_SPEED,
    RUSH_PROTECT,
    BREAK_ORDER,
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
