package com.huawei.game.Game;
import com.huawei.game.model.Position;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
/**
 * @FileName GenericGameMap
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Slf4j
public class GenericGameMap implements GameMap {
    /**
     * 静态地图
     */
    public GameRoleType[][] staticMap = new GameRoleType[0][0];

    /**
     * 动态地图
     */
    public GameRoleType[][] dynamicMap = new GameRoleType[0][0];

    /**
     * BASE_RED
     */
    @Getter
    private List<Position> redBase = new ArrayList<>();

    /**
     * blueBase
     */
    @Getter
    private List<Position> blueBase = new ArrayList<>();

    public int maxX;

    public int maxY;

    @Getter
    @Setter
    private GameStartMap gameStartMap;

    @Override
    public void loadMap(GameStartMap map) {
        validateMap(map);
        this.gameStartMap = map;
        redBase.clear();
        blueBase.clear();
        maxX = map.getMaxX();
        maxY = map.getMaxY();
        staticMap = new GameRoleType[maxX][maxY];
        dynamicMap = new GameRoleType[maxX][maxY];
        String[] codes = map.getData().split(",");
        int total = maxX * maxY;
        if (codes.length != total) {
            log.warn("地图数据长度不匹配，期望 {}，实际 {}，缺失格子将按空地处理。", total, codes.length);
        }
        for (int index = 0; index < total; index++) {
            int x = index % maxX;
            int y = maxY - index / maxX - 1;
            GameRoleType roleType = index < codes.length ? GameRoleType.fromCode(codes[index]) : GameRoleType.SPACE;
            if (roleType.isStatic()) {
                staticMap[x][y] = roleType;
            } else {
                staticMap[x][y] = GameRoleType.SPACE;
            }
            dynamicMap[x][y] = roleType;

            if (roleType == GameRoleType.BASE_RED) {
                redBase.add(new Position(x, y));
            } else if (roleType == GameRoleType.BASE_BLUE) {
                blueBase.add(new Position(x, y));
            }
        }
    }

    private void validateMap(GameStartMap map) {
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

    private void validateRouteGraph(GameStartMap map) {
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
        for (GameMapEdge edge : edges) {
            if (edge == null) {
                throw new GameException("Map edge can't be null.");
            }
            if (!nodeIds.contains(edge.getFromNode()) || !nodeIds.contains(edge.getToNode())) {
                throw new GameException("Map edge references unknown node: " + edge.getEdgeId());
            }
            adjacency.get(edge.getFromNode()).add(edge.getToNode());
            if (edge.isBidirectional()) {
                adjacency.get(edge.getToNode()).add(edge.getFromNode());
            }
        }
        if (!canReach(adjacency, startNodeId, terminalNodeId)) {
            throw new GameException("Map terminal is not reachable from start.");
        }
    }

    private boolean canReach(Map<String, List<String>> adjacency, String startNodeId, String terminalNodeId) {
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

    @Override
    public boolean addRole(Position position, GameRoleType roleType) {
        int x = position.getX();
        int y = position.getY();
        if (!isValid(x, y)) {
            log.error("The target position {} is invalid!", position);
            return false;
        }
        // 如果指定位置为空地或可移动的，当前角色就可以设置到目标点，目标点的角色是否会离开
        if (canMoveToHere(x, y)) {
            dynamicMap[x][y] = roleType;
            return true;
        }
        log.warn("The target position {} is not space, current is {}!", position, dynamicMap[x][y]);
        return false;
    }

    private boolean canMoveToHere(int x, int y) {
        return !dynamicMap[x][y].isStatic() && !dynamicMap[x][y].isCity();
    }

    @Override
    public boolean removeRole(Position position) {
        int x = position.getX();
        int y = position.getY();
        if (!isValid(x, y)) {
            return false;
        }
        if (!dynamicMap[x][y].isStatic()) {
            dynamicMap[x][y] = staticMap[x][y];
            return true;
        }
        log.error("The target position {} is static, current is {}!", position, dynamicMap[x][y]);
        return false;
    }

    @Override
    public boolean changePosition(Position from, Position to) {
        return addRole(to, getRoleType(from)) && removeRole(from);
    }

    @Override
    public GameRoleType getRoleType(Position position) {
        return getRoleType(position.getX(), position.getY());
    }

    @Override
    public GameRoleType getRoleType(int x, int y) {
        if (isValid(x, y)) {
            return dynamicMap[x][y];
        }
        return GameRoleType.MOUNTAIN;
    }

    @Override
    public boolean isValid(Position position) {
        if (position == null) {
            return false;
        }
        return isValid(position.getX(), position.getY());
    }

    private boolean isValid(int x, int y) {
        return x >= 0 && x < maxX && y >= 0 && y < maxY;
    }

    @Override
    public boolean isValidForHero(Position position) {
        if (position == null) {
            return false;
        }
        return isValid(position.getX(), position.getY())
                && canMoveToHere(position.getX(), position.getY());
    }

    /**
     * Gets the value of maxX
     *
     * @return the value of maxX
     */
    @Override
    public int getMaxX() {
        return maxX;
    }

    /**
     * Gets the value of maxY
     *
     * @return the value of maxY
     */
    @Override
    public int getMaxY() {
        return maxY;
    }

    /**
     * 获取基地坐标
     * @param campType
     * @return
     */
    public List<Position> getBase(CampType campType) {
        if (campType == CampType.RED) {
            return redBase;
        } else if (campType == CampType.BLUE) {
            return blueBase;
        }
        return Collections.emptyList();
    }
}
