package com.huawei.game.config;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName MapConfig
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class MapConfig {
    private String path = "classpath:maps/map_00_unity_full_coverage.json";

    private int maxY;

    private int maxX;

    private int mapId;
}
