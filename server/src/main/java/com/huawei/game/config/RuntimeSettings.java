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
    private int maxGameRound = 1600;

    private long roundMaxTimeout = 1000;

    private long maxRegisterTimeout = 30000;

    private long maxReadyTimeout = 30000;

    private int maxTime = 600;
}
