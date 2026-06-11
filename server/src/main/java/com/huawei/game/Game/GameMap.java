package com.huawei.game.Game;

/**
 * 当前对战地图接口。
 *
 * <p>新规则使用节点、边和路线承载移动逻辑；旧版二维占格移动 API 已删除。</p>
 */
public interface GameMap {
    /**
     * 加载并校验当前对战使用的节点路线地图。
     *
     * @param map 对战地图
     */
    void loadMap(GameStartMap map);

    /**
     * 返回已加载的地图，供规则服务读取节点、边、路线和渲染层数据。
     *
     * @return 当前对战地图
     */
    GameStartMap getGameStartMap();
}
