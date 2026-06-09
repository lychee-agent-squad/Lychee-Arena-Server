package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
/**
 * @FileName GameStartMap
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameStartMap {
    private String data;

    private int maxX;

    private int maxY;

    /**
     * 可选分层数据，给 Cocos 回放/渲染使用；服务端第一版仍以 data 兼容旧格式。
     */
    private Map<String, String> layers = new HashMap<>();

    /**
     * 路线图站点。主车队移动按站点和边结算，不在网格上自由寻路。
     */
    private List<GameMapNode> nodes = new ArrayList<>();

    /**
     * 站点之间的路线边，distance 表示移动需要的 Tick 数。
     */
    private List<GameMapEdge> edges = new ArrayList<>();
}
