package com.huawei.game.config;

import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GenericGameMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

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
        assertThat(map.getMapName()).contains("一骑红尘：荔枝争运战竞技地图");
        assertThat(map.getDesignVersion()).isEqualTo("V4.18");
        assertThat(map.getEdges()).hasSize(21);
        assertThat(map.getRoutePaths()).hasSize(21);
        assertThat(map.getEdges()).filteredOn(edge -> "ROAD".equals(edge.getRouteType())).hasSize(11);
        assertThat(map.getEdges()).filteredOn(edge -> "WATER".equals(edge.getRouteType())).hasSize(2);
        assertThat(map.getEdges()).filteredOn(edge -> "MOUNTAIN".equals(edge.getRouteType())).hasSize(3);
        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(5)
                .extracting(GameMapEdge::getEdgeId)
                .containsExactly("E13", "E17", "E18", "E21", "E22");
        assertThat(map.getNodes().get(0).getCode()).isEqualTo(101);
        assertThat(map.getNodes().get(0).getType()).isEqualTo("START");
        assertThat(map.getNodes().get(0).getIcon()).isEqualTo("node_start");
        assertThat(map.getEdges().get(0).getFromNodeId()).isEqualTo("S01");
        assertThat(map.getEdges().get(0).getToNodeId()).isEqualTo("S02");
        assertThat(map.getEdges().get(0).getPathId()).isEqualTo("P_E01");
        assertEdge(map, "E18", "S03", "S06", "BRANCH", 38);
        assertEdge(map, "E13", "S05", "S07", "BRANCH", 46);
        assertEdge(map, "E19", "S05", "S09", "WATER", 48);
        assertEdge(map, "E20", "S07", "S08", "MOUNTAIN", 42);
        assertEdge(map, "E21", "S04", "S07", "BRANCH", 54);
        assertEdge(map, "E22", "S08", "S09", "BRANCH", 64);
        assertThat(map.getRoutePaths())
                .extracting(path -> ((JSONObject) path).getString("edgeId"))
                .contains("E18", "E19", "E20", "E21", "E22")
                .doesNotContain("E14", "E23", "E24", "E25", "E26");
        new GenericGameMap().loadMap(map);
    }

    @Test
    void loadGeneratedMapVariantFromJson() {
        GameStartMap jsonMap = GameMapLoader.load("classpath:maps/map_config.json");
        assertGeneratedMap(jsonMap);
        assertThat(jsonMap.getMapConfigFile()).isEqualTo("map_config.json");
        assertThat(jsonMap.getEdges()).hasSize(21);
        assertThat(jsonMap.getRoutePaths()).hasSize(21);
        assertThat(jsonMap.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(5);
        assertThat(jsonMap.getMapId()).isEqualTo("litchi_map_full_coverage");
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
        assertThat(map.getEdges()).filteredOn(edge -> "ROAD".equals(edge.getRouteType())).hasSize(11);
        assertThat(map.getEdges()).filteredOn(edge -> "WATER".equals(edge.getRouteType())).hasSize(2);
        assertThat(map.getEdges()).filteredOn(edge -> "MOUNTAIN".equals(edge.getRouteType())).hasSize(3);
        new GenericGameMap().loadMap(map);
    }

    @Test
    void genericMapRejectsLegacyRouteTypeAliases() {
        for (String routeType : java.util.Arrays.asList("OFFICIAL_ROAD", "PALACE_ROAD")) {
            GameStartMap map = new GameStartMap();
            map.setMaxX(2);
            map.setMaxY(1);
            map.setData("101,115");
            GameMapNode start = new GameMapNode();
            start.setNodeId("S01");
            start.setStart(true);
            GameMapNode terminal = new GameMapNode();
            terminal.setNodeId("S02");
            terminal.setTerminal(true);
            GameMapEdge edge = new GameMapEdge();
            edge.setEdgeId("E01");
            edge.setFromNode("S01");
            edge.setToNode("S02");
            edge.setDistance(1);
            edge.setRouteType(routeType);
            map.setNodes(java.util.Arrays.asList(start, terminal));
            map.setEdges(java.util.Collections.singletonList(edge));

            assertThatThrownBy(() -> new GenericGameMap().loadMap(map))
                    .isInstanceOf(GameException.class)
                    .hasMessageContaining("routeType unsupported");
        }
    }

}
