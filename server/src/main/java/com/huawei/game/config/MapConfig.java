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
    /** 资源路径。 */
    private String path = "file:./ui_map_config_unity_full_coverage_v2.json";

    /** 地图 Y 轴高度。 */
    private int maxY;

    /** 地图 X 轴宽度。 */
    private int maxX;

    /** 地图 ID。 */
    private int mapId;
}
