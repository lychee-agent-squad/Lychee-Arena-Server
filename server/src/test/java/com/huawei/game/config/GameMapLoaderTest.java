package com.huawei.game.config;

import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GenericGameMap;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GameMapLoaderTest {
    @Test
    void loadUnityMapConfigJsonKeepsRenderContractFields() {
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");

        assertThat(map.getMaxX()).isEqualTo(80);
        assertThat(map.getMaxY()).isEqualTo(60);
        assertThat(map.getData().split(",")).hasSize(4800);
        assertThat(map.getLayers()).containsKeys("terrainData", "objectData", "weatherData");
        assertThat(map.getWeatherRegionRule()).containsKeys("HOT", "HEAVY_RAIN", "MOUNTAIN_FOG");
        assertThat(map.getWeatherRegionRule().get("HOT").getWeatherRegionCode()).isEqualTo(1);
        assertThat(map.getWeatherRegionRule().get("HOT").getRenderMode()).isEqualTo("FULLSCREEN_OVERLAY");
        assertThat(map.getWeatherRegionRule().get("HEAVY_RAIN").getWeatherRegionCode()).isEqualTo(2);
        assertThat(map.getWeatherRegionRule().get("MOUNTAIN_FOG").getWeatherRegionCode()).isEqualTo(3);
        assertThat(map.getNodes()).hasSize(15);
        assertThat(map.getMapName()).contains("中等难度竞技地图");
        assertThat(map.getDesignVersion()).isEqualTo("V4.2-MEDIUM");
        assertThat(map.getEdges()).hasSize(26);
        assertThat(map.getRoutePaths()).hasSize(26);
        assertThat(map.getEdges()).filteredOn(edge -> "ROAD".equals(edge.getRouteType())).hasSize(11);
        assertThat(map.getEdges()).filteredOn(edge -> "WATER".equals(edge.getRouteType())).hasSize(2);
        assertThat(map.getEdges()).filteredOn(edge -> "MOUNTAIN".equals(edge.getRouteType())).hasSize(3);
        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(10);
        assertThat(map.getNodes().get(0).getCode()).isEqualTo(101);
        assertThat(map.getNodes().get(0).getType()).isEqualTo("START");
        assertThat(map.getNodes().get(0).getIcon()).isEqualTo("node_start");
        assertThat(map.getEdges().get(0).getFromNodeId()).isEqualTo("S01");
        assertThat(map.getEdges().get(0).getToNodeId()).isEqualTo("S02");
        assertThat(map.getEdges().get(0).getPathId()).isEqualTo("P_E01");
        assertEdge(map, "E14", "S09", "S11", "BRANCH", 72);
        assertEdge(map, "E18", "S03", "S06", "BRANCH", 38);
        assertEdge(map, "E13", "S05", "S07", "BRANCH", 46);
        assertEdge(map, "E19", "S05", "S09", "WATER", 48);
        assertEdge(map, "E20", "S07", "S08", "MOUNTAIN", 42);
        assertEdge(map, "E21", "S04", "S07", "BRANCH", 54);
        assertEdge(map, "E22", "S05", "S08", "BRANCH", 88);
        assertEdge(map, "E23", "S06", "S09", "BRANCH", 76);
        assertEdge(map, "E24", "S07", "S10", "BRANCH", 78);
        assertEdge(map, "E25", "S08", "S11", "BRANCH", 80);
        assertEdge(map, "E26", "S10", "S12", "BRANCH", 60);
        assertThat(map.getRoutePaths())
                .extracting(path -> ((JSONObject) path).getString("edgeId"))
                .contains("E18", "E19", "E20", "E21", "E22", "E23", "E24", "E25", "E26");
        new GenericGameMap().loadMap(map);
    }

    @Test
    void loadMapConfigXlsxBuildsGameStartMapAndReusesMapValidation(@TempDir Path tempDir) throws Exception {
        Path workbookPath = tempDir.resolve("map_config.xlsx");
        writeWorkbook(workbookPath);

        GameStartMap map = GameMapLoader.load(workbookPath.toUri().toString());

        assertThat(map.getMaxX()).isEqualTo(80);
        assertThat(map.getMaxY()).isEqualTo(60);
        assertThat(map.getData().split(",")).hasSize(4800);
        assertThat(map.getLayers()).containsKeys("terrainData", "objectData", "weatherData");
        assertThat(map.getNodes()).hasSize(15);
        assertThat(map.getNodes()).anySatisfy(node -> {
            assertThat(node.getNodeId()).isEqualTo("S01");
            assertThat(node.isStart()).isTrue();
        });
        assertThat(map.getNodes()).anySatisfy(node -> {
            assertThat(node.getNodeId()).isEqualTo("S15");
            assertThat(node.isTerminal()).isTrue();
        });
        assertThat(map.getEdges()).hasSize(14);
        new GenericGameMap().loadMap(map);
    }

    @Test
    void loadGeneratedMapVariantFromJson() {
        GameStartMap jsonMap = GameMapLoader.load("classpath:maps/map_config.json");
        assertGeneratedMap(jsonMap);
        assertThat(jsonMap.getMapConfigFile()).isEqualTo("map_config.json");
        assertThat(jsonMap.getEdges()).hasSize(26);
        assertThat(jsonMap.getRoutePaths()).hasSize(26);
        assertThat(jsonMap.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(10);
        assertThat(jsonMap.getMapId()).isEqualTo("litchi_map_unity_full_coverage_v2");
    }

    @Test
    void loadClasspathJsonFallsBackToSourceResourcesWhenRuntimeClasspathMissesResource(@TempDir Path tempDir)
            throws Exception {
        Path resourcePath = tempDir.resolve("src/main/resources/maps/dev_map_config.json");
        Files.createDirectories(resourcePath.getParent());
        Files.write(resourcePath, ("{"
                + "\"mapId\":\"dev-map\","
                + "\"mapName\":\"development map\","
                + "\"maxX\":2,"
                + "\"maxY\":1,"
                + "\"data\":\"101,115\","
                + "\"nodes\":["
                + "{\"nodeId\":\"S01\",\"code\":101,\"name\":\"start\",\"x\":0,\"y\":0,\"type\":\"START\"},"
                + "{\"nodeId\":\"S02\",\"code\":115,\"name\":\"finish\",\"x\":1,\"y\":0,\"type\":\"TERMINAL\"}"
                + "],"
                + "\"edges\":[{\"edgeId\":\"E01\",\"fromNode\":\"S01\",\"toNode\":\"S02\",\"routeType\":\"ROAD\","
                + "\"distance\":1,\"bidirectional\":true}]"
                + "}").getBytes(StandardCharsets.UTF_8));

        String previousUserDir = System.getProperty("user.dir");
        try {
            System.setProperty("user.dir", tempDir.toString());

            GameStartMap map = GameMapLoader.load("classpath:maps/dev_map_config.json");

            assertThat(map.getMapId()).isEqualTo("dev-map");
            assertThat(map.getMapConfigFile()).isEqualTo("dev_map_config.json");
            assertThat(map.getNodes()).hasSize(2);
            assertThat(map.getEdges()).hasSize(1);
        } finally {
            System.setProperty("user.dir", previousUserDir);
        }
    }

    @Test
    void loadJsonAppliesGameplayRolesToStartAndTerminalNodes(@TempDir Path tempDir) throws Exception {
        Path resourcePath = tempDir.resolve("src/main/resources/maps/gameplay_roles_map.json");
        Files.createDirectories(resourcePath.getParent());
        Files.write(resourcePath, ("{"
                + "\"mapId\":\"gameplay-roles\","
                + "\"mapName\":\"gameplay roles map\","
                + "\"maxX\":2,"
                + "\"maxY\":1,"
                + "\"data\":\"101,115\","
                + "\"nodes\":["
                + "{\"nodeId\":\"N01\",\"code\":101,\"name\":\"start\",\"x\":0,\"y\":0,\"type\":\"STATION\"},"
                + "{\"nodeId\":\"N02\",\"code\":115,\"name\":\"finish\",\"x\":1,\"y\":0,\"type\":\"STATION\"}"
                + "],"
                + "\"edges\":[{\"edgeId\":\"E01\",\"fromNode\":\"N01\",\"toNode\":\"N02\",\"routeType\":\"ROAD\","
                + "\"distance\":1,\"bidirectional\":true}],"
                + "\"gameplay\":{\"roles\":{\"startNodeId\":\"N01\",\"terminalNodeIds\":[\"N02\"],"
                + "\"gateNodeId\":\"N01\",\"safeZoneNodeIds\":[\"N02\"],\"reverifyNodeId\":\"N01\"}}"
                + "}").getBytes(StandardCharsets.UTF_8));

        String previousUserDir = System.getProperty("user.dir");
        try {
            System.setProperty("user.dir", tempDir.toString());

            GameStartMap map = GameMapLoader.load("classpath:maps/gameplay_roles_map.json");

            assertThat(map.getGameplay()).isNotNull();
            assertThat(map.getGameplay().getRoles().getGateNodeId()).isEqualTo("N01");
            assertThat(map.getNodes()).anySatisfy(node -> {
                assertThat(node.getNodeId()).isEqualTo("N01");
                assertThat(node.isStart()).isTrue();
                assertThat(node.isTerminal()).isFalse();
            });
            assertThat(map.getNodes()).anySatisfy(node -> {
                assertThat(node.getNodeId()).isEqualTo("N02");
                assertThat(node.isStart()).isFalse();
                assertThat(node.isTerminal()).isTrue();
            });
        } finally {
            System.setProperty("user.dir", previousUserDir);
        }
    }

    @Test
    void loadJsonRejectsUnknownEdgeEndpoint(@TempDir Path tempDir) throws Exception {
        Path resourcePath = tempDir.resolve("src/main/resources/maps/bad_edge_map.json");
        Files.createDirectories(resourcePath.getParent());
        Files.write(resourcePath, ("{"
                + "\"mapId\":\"bad-edge\","
                + "\"mapName\":\"bad edge map\","
                + "\"maxX\":2,"
                + "\"maxY\":1,"
                + "\"data\":\"101,115\","
                + "\"nodes\":["
                + "{\"nodeId\":\"S01\",\"code\":101,\"name\":\"start\",\"x\":0,\"y\":0,\"type\":\"START\"},"
                + "{\"nodeId\":\"S02\",\"code\":115,\"name\":\"finish\",\"x\":1,\"y\":0,\"type\":\"TERMINAL\"}"
                + "],"
                + "\"edges\":[{\"edgeId\":\"E01\",\"fromNode\":\"S01\",\"toNode\":\"S99\",\"routeType\":\"ROAD\","
                + "\"distance\":1,\"bidirectional\":true}]"
                + "}").getBytes(StandardCharsets.UTF_8));

        String previousUserDir = System.getProperty("user.dir");
        try {
            System.setProperty("user.dir", tempDir.toString());

            assertThatThrownBy(() -> GameMapLoader.load("classpath:maps/bad_edge_map.json"))
                    .isInstanceOf(GameException.class)
                    .hasMessageContaining("unknown node");
        } finally {
            System.setProperty("user.dir", previousUserDir);
        }
    }

    @Test
    void loadJsonRejectsRoutePathWithoutMatchingEdge(@TempDir Path tempDir) throws Exception {
        Path resourcePath = tempDir.resolve("src/main/resources/maps/bad_route_path_map.json");
        Files.createDirectories(resourcePath.getParent());
        Files.write(resourcePath, ("{"
                + "\"mapId\":\"bad-route-path\","
                + "\"mapName\":\"bad route path map\","
                + "\"maxX\":2,"
                + "\"maxY\":1,"
                + "\"data\":\"101,115\","
                + "\"nodes\":["
                + "{\"nodeId\":\"S01\",\"code\":101,\"name\":\"start\",\"x\":0,\"y\":0,\"type\":\"START\"},"
                + "{\"nodeId\":\"S02\",\"code\":115,\"name\":\"finish\",\"x\":1,\"y\":0,\"type\":\"TERMINAL\"}"
                + "],"
                + "\"edges\":[{\"edgeId\":\"E01\",\"fromNode\":\"S01\",\"toNode\":\"S02\",\"routeType\":\"ROAD\","
                + "\"distance\":1,\"bidirectional\":true}],"
                + "\"routePaths\":[{\"edgeId\":\"E99\",\"pathId\":\"P_E99\",\"points\":[[0,0],[1,0]]}]"
                + "}").getBytes(StandardCharsets.UTF_8));

        String previousUserDir = System.getProperty("user.dir");
        try {
            System.setProperty("user.dir", tempDir.toString());

            assertThatThrownBy(() -> GameMapLoader.load("classpath:maps/bad_route_path_map.json"))
                    .isInstanceOf(GameException.class)
                    .hasMessageContaining("routePath references unknown edge");
        } finally {
            System.setProperty("user.dir", previousUserDir);
        }
    }

    @Test
    void loadMapConfigXlsxRejectsUnknownResourceNode(@TempDir Path tempDir) throws Exception {
        Path workbookPath = tempDir.resolve("bad_resource.xlsx");
        writeWorkbook(workbookPath, workbook -> {
            Sheet resources = workbook.getSheet("resources");
            writeRow(resources.createRow(1), new String[]{"S99", "ICE_BOX", "1", "STATIC", "3"});
        });

        assertThatThrownBy(() -> GameMapLoader.load(workbookPath.toUri().toString()))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("resource node");
    }

    @Test
    void loadMapConfigXlsxRejectsUnknownTaskCandidateNode(@TempDir Path tempDir) throws Exception {
        Path workbookPath = tempDir.resolve("bad_task.xlsx");
        writeWorkbook(workbookPath, workbook -> {
            Sheet tasks = workbook.getSheet("task_candidates");
            writeRow(tasks.createRow(1), new String[]{"T_BAD", "S02,S99", "30", "3", "15"});
        });

        assertThatThrownBy(() -> GameMapLoader.load(workbookPath.toUri().toString()))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("task candidate node");
    }

    @Test
    void loadMapConfigXlsxRejectsWeatherGridWithoutRequiredRegions(@TempDir Path tempDir) throws Exception {
        Path workbookPath = tempDir.resolve("bad_weather.xlsx");
        writeWorkbook(workbookPath, workbook -> writeGrid(workbook.getSheet("weather_grid"), 0));

        assertThatThrownBy(() -> GameMapLoader.load(workbookPath.toUri().toString()))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("weather_grid");
    }

    @Test
    void loadMapConfigXlsxValidationFailureDoesNotLogError(@TempDir Path tempDir) throws Exception {
        Path workbookPath = tempDir.resolve("bad_resource.xlsx");
        writeWorkbook(workbookPath, workbook -> {
            Sheet resources = workbook.getSheet("resources");
            writeRow(resources.createRow(1), new String[]{"S99", "ICE_BOX", "1", "STATIC", "3"});
        });

        CapturingAppender appender = attachAppender(GameMapLoader.class);
        try {
            assertThatThrownBy(() -> GameMapLoader.load(workbookPath.toUri().toString()))
                    .isInstanceOf(GameException.class)
                    .hasMessageContaining("resource node");

            assertThat(appender.getEvents())
                    .noneMatch(event -> event.getLevel().isMoreSpecificThan(Level.ERROR));
        } finally {
            detachAppender(GameMapLoader.class, appender);
        }
    }

    private void writeWorkbook(Path workbookPath) throws Exception {
        writeWorkbook(workbookPath, workbook -> {
        });
    }

    private void writeWorkbook(Path workbookPath, Consumer<XSSFWorkbook> customizer) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            writeGrid(workbook.createSheet("terrain_grid"), 0);
            Sheet objectGrid = workbook.createSheet("object_grid");
            writeGrid(objectGrid, 0);
            for (int i = 1; i <= 15; i++) {
                objectGrid.getRow(i - 1).getCell(i - 1).setCellValue(100 + i);
            }
            Sheet weatherGrid = workbook.createSheet("weather_grid");
            writeGrid(weatherGrid, 0);
            weatherGrid.getRow(0).getCell(0).setCellValue(1);
            weatherGrid.getRow(0).getCell(1).setCellValue(2);
            weatherGrid.getRow(0).getCell(2).setCellValue(3);
            writeNodes(workbook.createSheet("nodes"));
            writeEdges(workbook.createSheet("edges"));
            Sheet resources = workbook.createSheet("resources");
            writeRow(resources.createRow(0), new String[]{"node_id", "resource_type", "count", "refresh_type",
                    "claim_time"});
            Sheet taskCandidates = workbook.createSheet("task_candidates");
            writeRow(taskCandidates.createRow(0), new String[]{"task_template_id", "candidate_node_ids",
                    "time_limit", "process_time", "score"});
            workbook.createSheet("weather_events");
            workbook.createSheet("validation");
            customizer.accept(workbook);
            try (OutputStream output = Files.newOutputStream(workbookPath)) {
                workbook.write(output);
            }
        }
    }

    private void writeGrid(Sheet sheet, int value) {
        for (int y = 0; y < 60; y++) {
            Row row = sheet.createRow(y);
            for (int x = 0; x < 80; x++) {
                row.createCell(x).setCellValue(value);
            }
        }
    }

    private void writeNodes(Sheet sheet) {
        String[] headers = {"node_id", "node_code", "name", "x", "y", "node_type", "is_safe_zone",
                "is_gate", "mandatory_process_type", "mandatory_process_time", "can_set_guard", "can_resource",
                "can_task", "can_window"};
        writeRow(sheet.createRow(0), headers);
        for (int i = 1; i <= 15; i++) {
            String nodeId = String.format("S%02d", i);
            Row row = sheet.createRow(i);
            row.createCell(0).setCellValue(nodeId);
            row.createCell(1).setCellValue(100 + i);
            row.createCell(2).setCellValue("node-" + i);
            row.createCell(3).setCellValue(i - 1);
            row.createCell(4).setCellValue(0);
            row.createCell(5).setCellValue(i == 15 ? "PALACE" : "STATION");
            row.createCell(6).setCellValue(i == 15);
            row.createCell(7).setCellValue(i == 14);
            row.createCell(13).setCellValue(true);
        }
    }

    private void writeEdges(Sheet sheet) {
        String[] headers = {"edge_id", "from_node", "to_node", "route_type", "distance", "bidirectional",
                "weather_region", "requires_process_node"};
        writeRow(sheet.createRow(0), headers);
        for (int i = 1; i < 15; i++) {
            Row row = sheet.createRow(i);
            row.createCell(0).setCellValue(String.format("E%02d", i));
            row.createCell(1).setCellValue(String.format("S%02d", i));
            row.createCell(2).setCellValue(String.format("S%02d", i + 1));
            row.createCell(3).setCellValue("OFFICIAL_ROAD");
            row.createCell(4).setCellValue(1);
            row.createCell(5).setCellValue(true);
        }
    }

    private void writeRow(Row row, String[] values) {
        for (int i = 0; i < values.length; i++) {
            row.createCell(i).setCellValue(values[i]);
        }
    }

    private void assertEdge(GameStartMap map, String edgeId, String fromNodeId, String toNodeId,
                            String routeType, int distance) {
        assertThat(map.getEdges()).anySatisfy(edge -> {
            assertThat(edge.getEdgeId()).isEqualTo(edgeId);
            assertThat(edge.getFromNodeId()).isEqualTo(fromNodeId);
            assertThat(edge.getToNodeId()).isEqualTo(toNodeId);
            assertThat(edge.getRouteType()).isEqualTo(routeType);
            assertThat(edge.getDistance()).isEqualTo(distance);
        });
    }

    private void assertGeneratedMap(GameStartMap map) {
        assertThat(map.getMaxX()).isEqualTo(80);
        assertThat(map.getMaxY()).isEqualTo(60);
        assertThat(map.getData().split(",")).hasSize(4800);
        assertThat(map.getLayers()).containsKeys("terrainData", "objectData", "weatherData");
        assertThat(map.getNodes()).hasSize(15);
        assertThat(map.getNodes()).anySatisfy(node -> {
            assertThat(node.getNodeId()).isEqualTo("S01");
            assertThat(node.isStart()).isTrue();
        });
        assertThat(map.getNodes()).anySatisfy(node -> {
            assertThat(node.getNodeId()).isEqualTo("S15");
            assertThat(node.isTerminal()).isTrue();
        });
        assertThat(map.getEdges())
                .filteredOn(edge -> "ROAD".equals(edge.getRouteType()) || "OFFICIAL_ROAD".equals(edge.getRouteType()))
                .hasSize(11);
        assertThat(map.getEdges()).filteredOn(edge -> "WATER".equals(edge.getRouteType())).hasSize(2);
        assertThat(map.getEdges()).filteredOn(edge -> "MOUNTAIN".equals(edge.getRouteType())).hasSize(3);
        new GenericGameMap().loadMap(map);
    }

    private CapturingAppender attachAppender(Class<?> loggerClass) {
        org.apache.logging.log4j.core.Logger logger =
                (org.apache.logging.log4j.core.Logger) LogManager.getLogger(loggerClass);
        CapturingAppender appender = new CapturingAppender("capture-" + loggerClass.getSimpleName());
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private void detachAppender(Class<?> loggerClass, CapturingAppender appender) {
        org.apache.logging.log4j.core.Logger logger =
                (org.apache.logging.log4j.core.Logger) LogManager.getLogger(loggerClass);
        logger.removeAppender(appender);
        appender.stop();
    }

    private static final class CapturingAppender extends AbstractAppender {
        private final List<LogEvent> events = new ArrayList<>();

        private CapturingAppender(String name) {
            super(name, null, PatternLayout.newBuilder().withPattern("%m").build(),
                    false, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            events.add(event.toImmutable());
        }

        private List<LogEvent> getEvents() {
            return events;
        }
    }
}
