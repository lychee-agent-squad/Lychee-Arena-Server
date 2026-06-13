package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.Arrays;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

/**
 * 节点路线地图实现。
 *
 * <p>服务端对战逻辑只依赖站点、路线边和渲染层数据；旧版二维格子上的角色占位、移动和基地坐标缓存已删除。</p>
 */
public class GenericGameMap implements GameMap {
    /** 服务端对外地图协议允许的路线类型。 */
    private static final Set<String> ROUTE_TYPES = new HashSet<>(Arrays.asList(
            "ROAD", "OFFICIAL_ROAD", "WATER", "MOUNTAIN", "BRANCH", "PALACE_ROAD"));

    /** 游戏开局地图。 */
    @Getter
    @Setter
    private GameStartMap gameStartMap;

    /** 加载地图配置。 */
    @Override
    public void loadMap(GameStartMap map) {
        validateStartMap(map);
        this.gameStartMap = map;
    }

    /**
     * 校验地图基础数据和渲染层尺寸，避免坏地图进入对战流程。
     */
    public static void validateStartMap(GameStartMap map) {
        if (map == null) {
            throw new GameException("Map can't be null.");
        }
        if (map.getMaxX() <= 0 || map.getMaxY() <= 0) {
            throw new GameException("Map size must be positive.");
        }
        int total = map.getMaxX() * map.getMaxY();
        if (map.getData() == null || map.getData().split(",").length != total) {
            throw new GameException(String.format("Map data length must be %d.", total));
        }
        if (map.getLayers() != null) {
            map.getLayers().forEach((name, data) -> {
                if (data != null && !data.trim().isEmpty() && data.split(",").length != total) {
                    throw new GameException(String.format("Map layer %s length must be %d.", name, total));
                }
            });
        }
        validateRouteGraph(map);
    }

    /**
     * 校验节点和路线边，保证有唯一出发点、终点，并且终点从出发点可达。
     */
    private static void validateRouteGraph(GameStartMap map) {
        List<GameMapNode> nodes = map.getNodes() == null ? Collections.emptyList() : map.getNodes();
        List<GameMapEdge> edges = map.getEdges() == null ? Collections.emptyList() : map.getEdges();
        if (nodes.isEmpty()) {
            throw new GameException("Map nodes can't be empty.");
        }

        Set<String> nodeIds = new HashSet<>();
        String startNodeId = null;
        String terminalNodeId = null;
        for (GameMapNode node : nodes) {
            String nodeId = node == null ? null : node.getNodeId();
            if (nodeId == null || nodeId.trim().isEmpty()) {
                throw new GameException("Map node id can't be empty.");
            }
            if (!nodeIds.add(nodeId)) {
                throw new GameException("Map node id duplicated: " + nodeId);
            }
            if (node.isStart()) {
                if (startNodeId != null) {
                    throw new GameException("Map start node must be unique.");
                }
                startNodeId = nodeId;
            }
            if (node.isTerminal()) {
                if (terminalNodeId != null) {
                    throw new GameException("Map terminal node must be unique.");
                }
                terminalNodeId = nodeId;
            }
        }
        if (startNodeId == null || terminalNodeId == null) {
            throw new GameException("Map must contain one start node and one terminal node.");
        }

        Map<String, List<String>> adjacency = new HashMap<>();
        for (String nodeId : nodeIds) {
            adjacency.put(nodeId, new ArrayList<>());
        }
        Set<String> edgeIds = new LinkedHashSet<>();
        for (GameMapEdge edge : edges) {
            if (edge == null) {
                throw new GameException("Map edge can't be null.");
            }
            if (edge.getEdgeId() == null || edge.getEdgeId().trim().isEmpty()) {
                throw new GameException("Map edge id can't be empty.");
            }
            if (!edgeIds.add(edge.getEdgeId())) {
                throw new GameException("Map edge id duplicated: " + edge.getEdgeId());
            }
            if (!nodeIds.contains(edge.getFromNode()) || !nodeIds.contains(edge.getToNode())) {
                throw new GameException("Map edge references unknown node: " + edge.getEdgeId());
            }
            if (edge.getDistance() <= 0) {
                throw new GameException("Map edge distance must be positive: " + edge.getEdgeId());
            }
            String routeType = edge.getRouteType();
            if (routeType == null || !ROUTE_TYPES.contains(routeType.trim().toUpperCase())) {
                throw new GameException("Map edge routeType unsupported: " + edge.getEdgeId());
            }
            adjacency.get(edge.getFromNode()).add(edge.getToNode());
            if (edge.isBidirectional()) {
                adjacency.get(edge.getToNode()).add(edge.getFromNode());
            }
        }
        if (!canReach(adjacency, startNodeId, terminalNodeId)) {
            throw new GameException("Map terminal is not reachable from start.");
        }
        validateRoutePaths(map, edgeIds);
    }

    /**
     * 宽度优先遍历路线图，确认终点可达。
     */
    private static boolean canReach(Map<String, List<String>> adjacency, String startNodeId, String terminalNodeId) {
        Queue<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        queue.add(startNodeId);
        visited.add(startNodeId);
        while (!queue.isEmpty()) {
            String nodeId = queue.poll();
            if (Objects.equals(nodeId, terminalNodeId)) {
                return true;
            }
            for (String nextNodeId : adjacency.getOrDefault(nodeId, Collections.emptyList())) {
                if (visited.add(nextNodeId)) {
                    queue.add(nextNodeId);
                }
            }
        }
        return false;
    }

    /**
     * 校验渲染折线引用的路线边，避免前端回放时出现有路径无逻辑边的坏地图。
     */
    private static void validateRoutePaths(GameStartMap map, Set<String> edgeIds) {
        List<Object> routePaths = map.getRoutePaths();
        if (routePaths == null || routePaths.isEmpty()) {
            return;
        }
        Set<String> routePathEdgeIds = new HashSet<>();
        for (Object routePath : routePaths) {
            if (!(routePath instanceof Map)) {
                throw new GameException("Map routePath must be object.");
            }
            Object edgeIdValue = ((Map<?, ?>) routePath).get("edgeId");
            String edgeId = edgeIdValue == null ? "" : String.valueOf(edgeIdValue).trim();
            if (edgeId.isEmpty()) {
                throw new GameException("Map routePath edgeId can't be empty.");
            }
            if (!edgeIds.contains(edgeId)) {
                throw new GameException("Map routePath references unknown edge: " + edgeId);
            }
            routePathEdgeIds.add(edgeId);
        }
        if (!routePathEdgeIds.containsAll(edgeIds)) {
            Set<String> missing = new LinkedHashSet<>(edgeIds);
            missing.removeAll(routePathEdgeIds);
            throw new GameException("Map routePath missing edge: " + missing.iterator().next());
        }
    }
}
