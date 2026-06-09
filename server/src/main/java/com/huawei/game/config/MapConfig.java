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
    private String path = "file:./ui_map_config_unity_full_coverage_v2.json";

    private int maxY;

    private int maxX;

    private int mapId;
}
