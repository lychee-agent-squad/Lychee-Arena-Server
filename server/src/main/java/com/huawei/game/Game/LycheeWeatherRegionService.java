package com.huawei.game.Game;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * 统一处理天气区域命中判断。
 *
 * 地图变体只需要调整 weatherData 与 weatherRegionRule；服务端不再把天气覆盖范围写死到具体站点。
 */
class LycheeWeatherRegionService {
    private static final String WEATHER_DATA_LAYER = "weatherData";

    /** 判断处理目标节点是否处于当前天气覆盖范围内。 */
    boolean appliesToProcess(GameContext gameContext, LycheeWeatherEvent weather, String processType, String nodeId) {
        if (weather == null || processType == null || !weather.getProcessRoundAdd().containsKey(processType)) {
            return false;
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        if (!hasWeatherGrid(map)) {
            return true;
        }
        return nodeInsideWeather(gameContext, weather, nodeId);
    }

    /** 判断当前移动帧是否处于当前天气覆盖范围内。 */
    boolean appliesToMovement(GameContext gameContext, LycheeTeamState state,
                              GameMapEdge edge, LycheeWeatherEvent weather) {
        if (weather == null || edge == null) {
            return false;
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        if (!hasWeatherGrid(map)) {
            return true;
        }
        GridPoint point = currentMovementPoint(map, state, edge);
        return point != null && pointInsideWeather(map, weather, point.x, point.y);
    }

    /** 判断目标节点是否处于指定类型的生效天气覆盖范围内。 */
    boolean activeWeatherTypeAtNode(GameContext gameContext, String weatherType, String nodeId, int round,
                                    List<LycheeWeatherEvent> activeWeather) {
        for (LycheeWeatherEvent weather : activeWeather) {
            if (Objects.equals(weatherType, weather.getType()) && weather.isActive(round)) {
                GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
                if (!hasWeatherGrid(map)) {
                    return true;
                }
                if (nodeInsideWeather(gameContext, weather, nodeId)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 判断天气鲜度倍率是否应该作用到队伍当前状态。 */
    boolean appliesToFreshness(GameContext gameContext, LycheeTeamState state,
                               boolean movingThisRound, LycheeWeatherEvent weather) {
        if (weather == null || state == null) {
            return false;
        }
        String region = Objects.toString(weather.getRegion(), "ALL");
        if ("ALL".equals(region) || region.trim().isEmpty()) {
            return true;
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        if (!hasWeatherGrid(map)) {
            return legacyFreshnessRegionMatches(gameContext, state, movingThisRound, weather);
        }
        if (movingThisRound) {
            GameMapEdge edge = findCurrentEdge(map, state);
            return edge != null && appliesToMovement(gameContext, state, edge, weather);
        }
        String processType = state.getCurrentProcessType();
        String processNodeId = state.getProcessTargetNodeId() == null
                ? state.getCurrentNodeId() : state.getProcessTargetNodeId();
        return processType != null
                && weather.getProcessRoundAdd().containsKey(processType)
                && nodeInsideWeather(gameContext, weather, processNodeId);
    }

    private boolean nodeInsideWeather(GameContext gameContext, LycheeWeatherEvent weather, String nodeId) {
        GameMapNode node = LycheeGameRoleKeeper.findNode(LycheeGameRoleKeeper.getStartMap(gameContext), nodeId)
                .orElse(null);
        return node != null && pointInsideWeather(LycheeGameRoleKeeper.getStartMap(gameContext),
                weather, node.getX(), node.getY());
    }

    private boolean pointInsideWeather(GameStartMap map, LycheeWeatherEvent weather, int x, int y) {
        if (isFullscreenWeather(map, weather.getType())) {
            return true;
        }
        int weatherCode = weatherRegionCode(map, weather.getType());
        if (weatherCode <= 0) {
            return false;
        }
        return weatherCodeAt(map, x, y) == weatherCode;
    }

    private boolean legacyFreshnessRegionMatches(GameContext gameContext, LycheeTeamState state,
                                                 boolean movingThisRound, LycheeWeatherEvent weather) {
        String region = Objects.toString(weather.getRegion(), "ALL");
        if ("WATER".equals(region)) {
            if (movingThisRound && "WATER".equals(state.getRouteType())) {
                return true;
            }
            LycheeNodeState node = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(state.getCurrentNodeId());
            return node != null && ("DOCK".equals(node.getNodeType())
                    || "BOARD".equals(node.getProcessType())
                    || "WATER_TRANSFER".equals(node.getProcessType()));
        }
        if ("MOUNTAIN".equals(region)) {
            if (movingThisRound && "MOUNTAIN".equals(state.getRouteType())) {
                return true;
            }
            LycheeNodeState node = LycheeGameRoleKeeper.matchState(gameContext).getNodes().get(state.getCurrentNodeId());
            return node != null && ("MOUNTAIN".equals(node.getNodeType())
                    || "MOUNTAIN_PASS".equals(node.getNodeType()));
        }
        return false;
    }

    private GameMapEdge findCurrentEdge(GameStartMap map, LycheeTeamState state) {
        if (state.getRouteEdgeId() != null) {
            for (GameMapEdge edge : safeEdges(map)) {
                if (Objects.equals(edge.getEdgeId(), state.getRouteEdgeId())) {
                    return edge;
                }
            }
        }
        if (state.getCurrentNodeId() != null && state.getNextNodeId() != null) {
            return LycheeGameRoleKeeper.findEdge(map, state.getCurrentNodeId(), state.getNextNodeId()).orElse(null);
        }
        return null;
    }

    private GridPoint currentMovementPoint(GameStartMap map, LycheeTeamState state, GameMapEdge edge) {
        double ratio = state == null || state.getEdgeTotalMs() <= 0
                ? 0.0D : Math.max(0.0D, Math.min(1.0D, state.getEdgeProgressMs() / (double) state.getEdgeTotalMs()));
        List<GridPoint> routePoints = routePathPoints(map, edge.getEdgeId());
        if (routePoints.size() >= 2) {
            return interpolate(routePoints, ratio);
        }
        GameMapNode from = LycheeGameRoleKeeper.findNode(map, edge.getFromNodeId()).orElse(null);
        GameMapNode to = LycheeGameRoleKeeper.findNode(map, edge.getToNodeId()).orElse(null);
        if (from == null || to == null) {
            return null;
        }
        int x = (int) Math.round(from.getX() + (to.getX() - from.getX()) * ratio);
        int y = (int) Math.round(from.getY() + (to.getY() - from.getY()) * ratio);
        return new GridPoint(x, y);
    }

    private GridPoint interpolate(List<GridPoint> points, double ratio) {
        double total = 0.0D;
        for (int i = 1; i < points.size(); i++) {
            total += distance(points.get(i - 1), points.get(i));
        }
        if (total <= 0.0D) {
            return points.get(0);
        }
        double target = total * ratio;
        double passed = 0.0D;
        for (int i = 1; i < points.size(); i++) {
            GridPoint from = points.get(i - 1);
            GridPoint to = points.get(i);
            double segment = distance(from, to);
            if (passed + segment >= target) {
                double local = segment <= 0.0D ? 0.0D : (target - passed) / segment;
                return new GridPoint((int) Math.round(from.x + (to.x - from.x) * local),
                        (int) Math.round(from.y + (to.y - from.y) * local));
            }
            passed += segment;
        }
        return points.get(points.size() - 1);
    }

    private double distance(GridPoint from, GridPoint to) {
        int dx = to.x - from.x;
        int dy = to.y - from.y;
        return Math.sqrt(dx * dx + dy * dy);
    }

    private List<GridPoint> routePathPoints(GameStartMap map, String edgeId) {
        if (map == null || edgeId == null || map.getRoutePaths() == null) {
            return Collections.emptyList();
        }
        for (Object routePath : map.getRoutePaths()) {
            if (!(routePath instanceof Map)) {
                continue;
            }
            Map<?, ?> path = (Map<?, ?>) routePath;
            if (!edgeId.equals(String.valueOf(path.get("edgeId")))) {
                continue;
            }
            Object pointsObject = path.get("points");
            if (!(pointsObject instanceof Iterable)) {
                return Collections.emptyList();
            }
            List<GridPoint> points = new ArrayList<>();
            for (Object pointObject : (Iterable<?>) pointsObject) {
                if (!(pointObject instanceof Map)) {
                    continue;
                }
                Map<?, ?> point = (Map<?, ?>) pointObject;
                points.add(new GridPoint(numberValue(point.get("x")), numberValue(point.get("y"))));
            }
            return points;
        }
        return Collections.emptyList();
    }

    private int numberValue(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value == null) {
            return 0;
        }
        return Integer.parseInt(String.valueOf(value));
    }

    private boolean isFullscreenWeather(GameStartMap map, String weatherType) {
        GameStartMap.WeatherRegionRule rule = weatherRegionRule(map, weatherType);
        String renderMode = rule == null ? "" : Objects.toString(rule.getRenderMode(), "");
        return renderMode.toUpperCase(Locale.ROOT).startsWith("FULLSCREEN");
    }

    private int weatherRegionCode(GameStartMap map, String weatherType) {
        GameStartMap.WeatherRegionRule rule = weatherRegionRule(map, weatherType);
        if (rule != null && rule.getWeatherRegionCode() > 0) {
            return rule.getWeatherRegionCode();
        }
        if ("HOT".equals(weatherType)) {
            return 1;
        }
        if ("HEAVY_RAIN".equals(weatherType)) {
            return 2;
        }
        if ("MOUNTAIN_FOG".equals(weatherType)) {
            return 3;
        }
        return 0;
    }

    private GameStartMap.WeatherRegionRule weatherRegionRule(GameStartMap map, String weatherType) {
        if (map == null || map.getWeatherRegionRule() == null || weatherType == null) {
            return null;
        }
        return map.getWeatherRegionRule().get(weatherType);
    }

    private int weatherCodeAt(GameStartMap map, int x, int y) {
        if (map == null || map.getLayers() == null || x < 0 || y < 0 || x >= map.getMaxX() || y >= map.getMaxY()) {
            return 0;
        }
        String[] cells = weatherData(map).split(",");
        int index = y * Math.max(1, map.getMaxX()) + x;
        if (index < 0 || index >= cells.length) {
            return 0;
        }
        String cell = cells[index].trim();
        if (cell.isEmpty()) {
            return 0;
        }
        return Integer.parseInt(cell);
    }

    private boolean hasWeatherGrid(GameStartMap map) {
        return map != null && map.getLayers() != null && !weatherData(map).trim().isEmpty();
    }

    private String weatherData(GameStartMap map) {
        return map == null || map.getLayers() == null ? "" : Objects.toString(map.getLayers().get(WEATHER_DATA_LAYER), "");
    }

    private List<GameMapEdge> safeEdges(GameStartMap map) {
        return map == null || map.getEdges() == null ? Collections.emptyList() : map.getEdges();
    }

    private static class GridPoint {
        private final int x;
        private final int y;

        private GridPoint(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }
}
