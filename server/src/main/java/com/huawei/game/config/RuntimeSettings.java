package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;
/**
 * @FileName RuntimeSettings
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class RuntimeSettings {
    /** 最大游戏回合数。 */
    private int maxGameRound = 1600;

    /** 单回合最大等待时间。 */
    private long roundMaxTimeout = 1000;

    /** 最大注册等待时间。 */
    private long maxRegisterTimeout = 30000;

    /** 最大准备等待时间。 */
    private long maxReadyTimeout = 30000;

    /** 最大比赛时长。 */
    private int maxTime = 600;
}
