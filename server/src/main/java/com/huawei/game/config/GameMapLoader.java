package com.huawei.game.config;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GenericGameMap;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.FileUrlResource;
import org.springframework.util.ResourceUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Slf4j
public final class GameMapLoader {
    /** 常量：默认地图宽度。 */
    private static final int MAP_WIDTH = 80;

    /** 常量：默认地图高度。 */
    private static final int MAP_HEIGHT = 60;

    /** 常量：Excel 单元格格式化器。 */
    private static final DataFormatter FORMATTER = new DataFormatter();

    /** 创建对象实例。 */
    private GameMapLoader() {
    }

    /** 加载资源并转换为目标对象。 */
    public static GameStartMap load(String path) {
        if (StringUtils.endsWithIgnoreCase(path, ".xlsx")) {
            return loadXlsx(path);
        }
        return loadJson(path);
    }

    /** 加载 JSON 地图配置。 */
    private static GameStartMap loadJson(String path) {
        try (InputStream input = openInput(path)) {
            JSONObject root = JSON.parseObject(input, java.nio.charset.StandardCharsets.UTF_8, JSONObject.class);
            GameStartMap map = isUnityMapConfig(root)
                    ? readUnityMapConfig(root)
                    : root.toJavaObject(GameStartMap.class);
            map.setMapConfigFile(fileName(path));
            normalizeAliases(map);
            GenericGameMap.validateStartMap(map);
            return map;
        } catch (Exception ex) {
            if (ex instanceof GameException) {
                log.debug("Rejected invalid json map {}: {}", path, ex.getMessage());
                throw (GameException) ex;
            }
            log.error("Failed to read json map {}", path, ex);
            throw new GameException("Failed to load json map: " + path, ex);
        }
    }

    /** 打开地图配置输入流。 */
    private static InputStream openInput(String path) throws Exception {
        try {
            return new FileUrlResource(ResourceUtils.getURL(path)).getInputStream();
        } catch (FileNotFoundException ex) {
            for (File candidate : fallbackFiles(path)) {
                if (candidate.isFile()) {
                    return new FileInputStream(candidate);
                }
            }
            throw ex;
        }
    }

    /** 判断是否为 Unity 地图配置格式。 */
    private static List<File> fallbackFiles(String path) {
        List<File> candidates = new ArrayList<>();
        String resourcePath = resourcePath(path);
        String name = fileName(path);
        File base = new File(System.getProperty("user.dir")).getAbsoluteFile();
        while (base != null) {
            if (StringUtils.isNotBlank(resourcePath)) {
                candidates.add(new File(base, resourcePath));
                candidates.add(new File(new File(base, "src/main/resources"), resourcePath));
                candidates.add(new File(new File(base, "server/src/main/resources"), resourcePath));
            }
            if (StringUtils.isNotBlank(name)) {
                candidates.add(new File(base, name));
            }
            base = base.getParentFile();
        }
        return candidates;
    }

    private static String resourcePath(String path) {
        String normalized = StringUtils.substringBefore(path, "?");
        normalized = StringUtils.removeStart(normalized, "classpath:");
        normalized = StringUtils.removeStart(normalized, "classpath*:");
        while (StringUtils.startsWith(normalized, "/") || StringUtils.startsWith(normalized, "\\")) {
            normalized = normalized.substring(1);
        }
        return normalized;
    }

    private static boolean isUnityMapConfig(JSONObject root) {
        return root != null && root.containsKey("grid") && root.containsKey("map") && root.containsKey("routePaths");
    }

    /** 读取 Unity 地图配置。 */
    private static GameStartMap readUnityMapConfig(JSONObject root) {
        GameStartMap map = new GameStartMap();
        map.setSchemaVersion(root.getString("schemaVersion"));
        map.setMapId(root.getString("mapId"));
        map.setMapName(root.getString("mapName"));
        map.setDesignVersion(root.getString("designVersion"));

        JSONObject grid = root.getJSONObject("grid");
        map.setMaxX(grid == null ? MAP_WIDTH : grid.getIntValue("width"));
        map.setMaxY(grid == null ? MAP_HEIGHT : grid.getIntValue("height"));
        map.setData(extractCsv(root.getJSONObject("map")));

        JSONObject layers = root.getJSONObject("layers");
        if (layers != null) {
            map.getLayers().put("terrainData", extractCsv(layers.get("terrainData")));
            map.getLayers().put("objectData", extractCsv(layers.get("objectData")));
            // Unity 使用 weatherRegionData；服务端和 Reply 对外统一叫 weatherData。
            map.getLayers().put("weatherData", extractCsv(layers.get("weatherRegionData")));
        }
        map.setNodes(readUnityNodes(root.getJSONArray("nodes")));
        map.setEdges(readUnityEdges(root.getJSONArray("edges")));
        map.setRoutePaths(rawList(root.getJSONArray("routePaths")));
        map.setWeatherRegionRule(readWeatherRegionRule(root.getJSONObject("weatherRegionRule")));
        map.setGameplay(root.getObject("gameplay", GameStartMap.GameplayConfig.class));
        return map;
    }

    /** 提取 CSV 网格数据。 */
    private static String extractCsv(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof JSONObject) {
            return ((JSONObject) value).getString("data");
        }
        if (value instanceof JSONArray) {
            return ((JSONArray) value).stream()
                    .map(String::valueOf)
                    .collect(Collectors.joining(","));
        }
        return String.valueOf(value);
    }

    /** 读取 Unity 站点配置。 */
    private static List<GameMapNode> readUnityNodes(JSONArray array) {
        if (array == null) {
            return new ArrayList<>();
        }
        List<GameMapNode> nodes = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            JSONObject item = array.getJSONObject(i);
            GameMapNode node = new GameMapNode();
            node.setNodeId(item.getString("nodeId"));
            node.setCode(item.getIntValue("code"));
            node.setName(item.getString("name"));
            node.setType(item.getString("type"));
            node.setX(item.getIntValue("x"));
            node.setY(item.getIntValue("y"));
            node.setIcon(item.getString("icon"));
            String type = item.getString("type");
            node.setStart("START".equalsIgnoreCase(type));
            node.setTerminal("PALACE".equalsIgnoreCase(type)
                    || "TERMINAL".equalsIgnoreCase(type)
                    || "FINISH".equalsIgnoreCase(type));
            nodes.add(node);
        }
        return nodes;
    }

    /** 读取 Unity 路线边配置。 */
    private static List<GameMapEdge> readUnityEdges(JSONArray array) {
        if (array == null) {
            return new ArrayList<>();
        }
        List<GameMapEdge> edges = new ArrayList<>();
        for (int i = 0; i < array.size(); i++) {
            JSONObject item = array.getJSONObject(i);
            GameMapEdge edge = new GameMapEdge();
            edge.setEdgeId(item.getString("edgeId"));
            edge.setFromNodeId(item.getString("fromNodeId"));
            edge.setToNodeId(item.getString("toNodeId"));
            edge.setRouteType(item.getString("routeType"));
            edge.setDistance(item.getIntValue("distance"));
            edge.setBidirectional(item.getBooleanValue("bidirectional"));
            edge.setPathId(item.getString("pathId"));
            edges.add(edge);
        }
        return edges;
    }

    /** 转换原始 JSON 数组为普通列表。 */
    private static List<Object> rawList(JSONArray array) {
        return array == null ? new ArrayList<>() : new ArrayList<>(array);
    }

    /** 规范化地图节点和路线别名。 */
    /** 读取天气区域编码与渲染方式配置。 */
    private static Map<String, GameStartMap.WeatherRegionRule> readWeatherRegionRule(JSONObject object) {
        Map<String, GameStartMap.WeatherRegionRule> rules = new LinkedHashMap<>();
        if (object == null) {
            return rules;
        }
        for (String weatherType : object.keySet()) {
            JSONObject item = object.getJSONObject(weatherType);
            if (item == null) {
                continue;
            }
            GameStartMap.WeatherRegionRule rule = new GameStartMap.WeatherRegionRule();
            rule.setWeatherRegionCode(item.getIntValue("weatherRegionCode"));
            rule.setRenderMode(item.getString("renderMode"));
            rules.put(weatherType, rule);
        }
        return rules;
    }

    private static void normalizeAliases(GameStartMap map) {
        if (map == null) {
            throw new GameException("Map json can't be empty.");
        }
        GameStartMap.GameplayRoles roles = gameplayRoles(map);
        String roleStartNodeId = roles == null ? null : roles.getStartNodeId();
        Set<String> roleTerminalNodeIds = roles == null || roles.getTerminalNodeIds() == null
                ? Collections.emptySet()
                : new HashSet<>(roles.getTerminalNodeIds());
        if (map.getNodes() != null) {
            for (GameMapNode node : map.getNodes()) {
                if (StringUtils.isBlank(node.getNodeType())) {
                    node.setNodeType(node.getType());
                } else if (StringUtils.isBlank(node.getType())) {
                    node.setType(node.getNodeType());
                }
                String type = StringUtils.defaultString(node.getType());
                if (!node.isStart() && "START".equalsIgnoreCase(type)) {
                    node.setStart(true);
                }
                if (!node.isTerminal() && ("PALACE".equalsIgnoreCase(type)
                        || "TERMINAL".equalsIgnoreCase(type)
                        || "FINISH".equalsIgnoreCase(type))) {
                    node.setTerminal(true);
                }
                if (StringUtils.isNotBlank(roleStartNodeId)) {
                    node.setStart(roleStartNodeId.equals(node.getNodeId()));
                }
                if (!roleTerminalNodeIds.isEmpty()) {
                    node.setTerminal(roleTerminalNodeIds.contains(node.getNodeId()));
                }
            }
        }
        if (map.getEdges() != null) {
            for (GameMapEdge edge : map.getEdges()) {
                if (StringUtils.isBlank(edge.getFromNode())) {
                    edge.setFromNode(edge.getFromNodeId());
                } else if (StringUtils.isBlank(edge.getFromNodeId())) {
                    edge.setFromNodeId(edge.getFromNode());
                }
                if (StringUtils.isBlank(edge.getToNode())) {
                    edge.setToNode(edge.getToNodeId());
                } else if (StringUtils.isBlank(edge.getToNodeId())) {
                    edge.setToNodeId(edge.getToNode());
                }
            }
        }
    }

    private static GameStartMap.GameplayRoles gameplayRoles(GameStartMap map) {
        if (map.getGameplay() == null || map.getGameplay().getRoles() == null) {
            return null;
        }
        return map.getGameplay().getRoles();
    }

    /** 提取配置文件名。 */
    private static String fileName(String path) {
        String normalized = StringUtils.substringAfterLast(path, "/");
        if (StringUtils.startsWith(normalized, "classpath:")) {
            normalized = StringUtils.removeStart(normalized, "classpath:");
        }
        int queryIndex = normalized.indexOf('?');
        return queryIndex >= 0 ? normalized.substring(0, queryIndex) : normalized;
    }

    /** 加载 Excel 地图配置。 */
    private static GameStartMap loadXlsx(String path) {
        try (InputStream input = new FileUrlResource(ResourceUtils.getURL(path)).getInputStream();
             Workbook workbook = new XSSFWorkbook(input)) {
            GameStartMap map = new GameStartMap();
            map.setMaxX(MAP_WIDTH);
            map.setMaxY(MAP_HEIGHT);
            String terrainData = readGrid(workbook, "terrain_grid");
            map.setData(terrainData);
            map.getLayers().put("terrainData", terrainData);
            map.getLayers().put("objectData", readGrid(workbook, "object_grid"));
            String weatherData = readGrid(workbook, "weather_grid");
            map.getLayers().put("weatherData", weatherData);
            map.setNodes(readNodes(workbook));
            map.setEdges(readEdges(workbook));
            map.setMapConfigFile(fileName(path));
            validateWorkbookSheets(workbook, map, weatherData);
            normalizeAliases(map);
            GenericGameMap.validateStartMap(map);
            return map;
        } catch (Exception ex) {
            if (ex instanceof GameException) {
                log.debug("Rejected invalid xlsx map {}: {}", path, ex.getMessage());
                throw (GameException) ex;
            }
            log.error("Failed to read xlsx map {}", path, ex);
            throw new GameException("Failed to load xlsx map: " + path, ex);
        }
    }

    /** 读取地图网格工作表。 */
    private static String readGrid(Workbook workbook, String sheetName) {
        Sheet sheet = requireSheet(workbook, sheetName);
        List<String> values = new ArrayList<>(MAP_WIDTH * MAP_HEIGHT);
        for (int y = 0; y < MAP_HEIGHT; y++) {
            Row row = sheet.getRow(y);
            for (int x = 0; x < MAP_WIDTH; x++) {
                values.add(cellText(row == null ? null : row.getCell(x), "0"));
            }
        }
        return String.join(",", values);
    }

    /** 读取地图站点列表。 */
    private static List<GameMapNode> readNodes(Workbook workbook) {
        Sheet sheet = requireSheet(workbook, "nodes");
        Map<String, Integer> headers = headers(sheet.getRow(0));
        List<GameMapNode> nodes = new ArrayList<>();
        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            String nodeId = value(row, headers, "node_id");
            if (StringUtils.isBlank(nodeId)) {
                continue;
            }
            GameMapNode node = new GameMapNode();
            node.setNodeId(nodeId);
            node.setCode(intValue(row, headers, "node_code", 0));
            node.setName(value(row, headers, "name"));
            node.setX(intValue(row, headers, "x", 0));
            node.setY(intValue(row, headers, "y", 0));
            node.setNodeType(value(row, headers, "node_type"));
            node.setIcon(value(row, headers, "icon"));
            node.setStart("S01".equals(nodeId));
            node.setTerminal("S15".equals(nodeId));
            nodes.add(node);
        }
        return nodes;
    }

    /** 读取地图路线边列表。 */
    private static List<GameMapEdge> readEdges(Workbook workbook) {
        Sheet sheet = requireSheet(workbook, "edges");
        Map<String, Integer> headers = headers(sheet.getRow(0));
        List<GameMapEdge> edges = new ArrayList<>();
        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            String edgeId = value(row, headers, "edge_id");
            if (StringUtils.isBlank(edgeId)) {
                continue;
            }
            GameMapEdge edge = new GameMapEdge();
            edge.setEdgeId(edgeId);
            edge.setFromNode(value(row, headers, "from_node"));
            edge.setToNode(value(row, headers, "to_node"));
            edge.setRouteType(value(row, headers, "route_type"));
            edge.setDistance(intValue(row, headers, "distance", 1));
            edge.setBidirectional(boolValue(row, headers, "bidirectional", true));
            edge.setPathId(value(row, headers, "path_id"));
            edges.add(edge);
        }
        return edges;
    }

    /** 校验 Excel 地图工作表。 */
    private static void validateWorkbookSheets(Workbook workbook, GameStartMap map, String weatherData) {
        // 任务书要求这些扩展 sheet 随地图一起校验；规则细节仍由 lychee-rule-set.json 承载。
        Set<String> nodeIds = map.getNodes().stream()
                .map(GameMapNode::getNodeId)
                .collect(Collectors.toSet());
        validateResourceNodes(workbook, nodeIds);
        validateTaskCandidateNodes(workbook, nodeIds);
        validateWeatherRegions(weatherData);
        requireSheet(workbook, "weather_events");
        requireSheet(workbook, "validation");
    }

    /** 校验资源配置引用的站点。 */
    private static void validateResourceNodes(Workbook workbook, Set<String> nodeIds) {
        Sheet sheet = requireSheet(workbook, "resources");
        Map<String, Integer> headers = headers(sheet.getRow(0));
        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            String nodeId = value(row, headers, "node_id");
            if (StringUtils.isBlank(nodeId)) {
                continue;
            }
            if (!nodeIds.contains(nodeId)) {
                throw new GameException("Map xlsx resource node not found: " + nodeId);
            }
        }
    }

    /** 校验任务候选站点配置。 */
    private static void validateTaskCandidateNodes(Workbook workbook, Set<String> nodeIds) {
        Sheet sheet = requireSheet(workbook, "task_candidates");
        Map<String, Integer> headers = headers(sheet.getRow(0));
        for (int i = 1; i <= sheet.getLastRowNum(); i++) {
            Row row = sheet.getRow(i);
            String candidateNodeIds = value(row, headers, "candidate_node_ids");
            if (StringUtils.isBlank(candidateNodeIds)) {
                continue;
            }
            for (String nodeId : candidateNodeIds.split(",")) {
                String normalized = nodeId.trim();
                if (!normalized.isEmpty() && !nodeIds.contains(normalized)) {
                    throw new GameException("Map xlsx task candidate node not found: " + normalized);
                }
            }
        }
    }

    /** 校验天气区域网格。 */
    private static void validateWeatherRegions(String weatherData) {
        Set<String> weatherCodes = new HashSet<>();
        for (String code : weatherData.split(",")) {
            weatherCodes.add(code.trim());
        }
        if (!weatherCodes.contains("1") || !weatherCodes.contains("2") || !weatherCodes.contains("3")) {
            throw new GameException("Map xlsx weather_grid must contain HOT, HEAVY_RAIN and MOUNTAIN_FOG regions.");
        }
    }

    /** 获取必需的 Excel 工作表。 */
    private static Sheet requireSheet(Workbook workbook, String sheetName) {
        Sheet sheet = workbook.getSheet(sheetName);
        if (sheet == null) {
            throw new GameException("Map xlsx missing sheet: " + sheetName);
        }
        return sheet;
    }

    /** 读取表头索引。 */
    private static Map<String, Integer> headers(Row row) {
        if (row == null) {
            throw new GameException("Map xlsx sheet header can't be empty.");
        }
        return IntStream.range(0, row.getLastCellNum())
                .boxed()
                .collect(Collectors.toMap(index -> cellText(row.getCell(index), "")
                                .trim()
                                .toLowerCase(Locale.ENGLISH),
                        index -> index,
                        (left, right) -> left,
                        LinkedHashMap::new));
    }

    /** 读取单元格文本值。 */
    private static String value(Row row, Map<String, Integer> headers, String name) {
        Integer index = headers.get(name);
        return index == null ? "" : cellText(row == null ? null : row.getCell(index), "");
    }

    /** 读取整型单元格值。 */
    private static int intValue(Row row, Map<String, Integer> headers, String name, int defaultValue) {
        String value = value(row, headers, name);
        return StringUtils.isBlank(value) ? defaultValue : (int) Math.round(Double.parseDouble(value));
    }

    /** 读取布尔单元格值。 */
    private static boolean boolValue(Row row, Map<String, Integer> headers, String name, boolean defaultValue) {
        String value = value(row, headers, name);
        if (StringUtils.isBlank(value)) {
            return defaultValue;
        }
        String normalized = value.trim().toLowerCase(Locale.ENGLISH);
        return "true".equals(normalized) || "1".equals(normalized) || "yes".equals(normalized);
    }

    /** 格式化单元格文本。 */
    private static String cellText(Cell cell, String defaultValue) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return defaultValue;
        }
        String value = FORMATTER.formatCellValue(cell);
        if (StringUtils.endsWith(value, ".0")) {
            return StringUtils.removeEnd(value, ".0");
        }
        return value;
    }
}
