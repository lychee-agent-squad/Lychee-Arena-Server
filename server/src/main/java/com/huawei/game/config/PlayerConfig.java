package com.huawei.game.config;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName PlayerConfig
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class PlayerConfig {
    private int number = 2;

    private int heroNumber;

    private int[] joinIds;
}
