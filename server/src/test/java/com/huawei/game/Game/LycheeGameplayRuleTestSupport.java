package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

abstract class LycheeGameplayRuleTestSupport {
    protected final LycheeGameRoleKeeper keeper = new LycheeGameRoleKeeper();
    protected GameContext createContext(GameConfig config, GameStartMap map) {
        GenericGameContext context = new GenericGameContext();
        context.putBean(config);
        context.putBean(testRuleSet("CLEAR"));
        GameBattlefield battlefield = context.getRequiredBean(GameBattlefield.class);
        battlefield.getGameMap().loadMap(map);

        GamePlayerMetadata red = new GamePlayerMetadata(1001);
        red.setPlayerName("red");
        red.setCamp(CampType.RED);
        red.setOnline(true);
        GamePlayerMetadata blue = new GamePlayerMetadata(2002);
        blue.setPlayerName("blue");
        blue.setCamp(CampType.BLUE);
        blue.setOnline(true);
        context.putBean(red.getPlayerId(), red);
        context.putBean(blue.getPlayerId(), blue);
        battlefield.setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(red.getPlayerId(), red);
            put(blue.getPlayerId(), blue);
        }});
        return context;
    }
    protected Map<String, Object> playDeterministicScenario(long seed) {
        GameConfig config = defaultConfig();
        config.setSeed(seed);
        GameContext context = createContext(config, phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWeatherEvents().clear();
        LycheeRuleSet.WeatherRule hot = new LycheeRuleSet.WeatherRule();
        hot.setWeatherId("HOT_TEMPLATE");
        hot.setType("HOT");
        hot.setFreshnessMultiplier(1.5D);
        LycheeRuleSet.WeatherRule rain = new LycheeRuleSet.WeatherRule();
        rain.setWeatherId("RAIN_TEMPLATE");
        rain.setType("HEAVY_RAIN");
        rain.getRouteCostMultiplier().put("WATER", 1.3D);
        ruleSet.getWeatherEvents().add(hot);
        ruleSet.getWeatherEvents().add(rain);
        ruleSet.getWeatherPolicy().getPool().clear();
        ruleSet.getWeatherPolicy().getPool().addAll(Arrays.asList("HOT", "HEAVY_RAIN"));
        ruleSet.getWeatherPolicy().getWindows().clear();
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(1, 2, 6, 3));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(2, 8, 12, 3));
        ruleSet.getObstacles().getCandidateNodeIds().add("S10");
        ruleSet.getObstacles().getTypes().addAll(Arrays.asList("ROCKFALL", "MUD"));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S03");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S03")
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 3, 1001);
        appendWait(context, 3, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 4, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 4, 2002);
        playRound(context);

        return deterministicSnapshot(context);
    }
    protected Map<String, Object> deterministicSnapshot(GameContext context) {
        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("weather", matchState.getWeatherEvents().stream()
                .map(weather -> weather.getWeatherId() + ":" + weather.getType() + ":" + weather.getStartRound())
                .collect(Collectors.toList()));
        snapshot.put("nodes", matchState.getNodes().values().stream()
                .sorted(java.util.Comparator.comparing(LycheeNodeState::getNodeId))
                .map(node -> {
                    Map<String, Object> nodeSnapshot = new LinkedHashMap<>();
                    nodeSnapshot.put("nodeId", node.getNodeId());
                    nodeSnapshot.put("resourceStock", new LinkedHashMap<>(node.getResourceStock()));
                    nodeSnapshot.put("hasObstacle", node.isHasObstacle());
                    nodeSnapshot.put("obstacleType", node.getObstacleType());
                    return nodeSnapshot;
                })
                .collect(Collectors.toList()));
        snapshot.put("teams", context.getBeansOfType(LycheeTeamState.class).values().stream()
                .sorted(java.util.Comparator.comparingInt(LycheeTeamState::getPlayerId))
                .map(state -> {
                    Map<String, Object> team = new LinkedHashMap<>();
                    team.put("playerId", state.getPlayerId());
                    team.put("node", state.getCurrentNodeId());
                    team.put("freshness", Math.round(state.getFreshness() * 1000.0D) / 1000.0D);
                    team.put("good", state.getGoodFruit());
                    team.put("bad", state.getBadFruit());
                    team.put("resources", new LinkedHashMap<>(state.getResources()));
                    team.put("process", state.getCurrentProcessType());
                    return team;
                })
                .collect(Collectors.toList()));
        snapshot.put("events", context.getBean(LycheeRoundEvents.class)
                .map(events -> events.getEvents().stream()
                        .map(event -> event.getRound() + ":" + event.getType() + ":" + new LinkedHashMap<>(event.getPayload()))
                        .collect(Collectors.toList()))
                .orElse(Collections.emptyList()));
        return snapshot;
    }
    protected GameConfig defaultConfig() {
        GameConfig config = new GameConfig();
        RuntimeSettings runtimeSettings = new RuntimeSettings();
        runtimeSettings.setMaxTime(600);
        config.setRuntimeSettings(runtimeSettings);
        LycheeRuleConfig lycheeRuleConfig = new LycheeRuleConfig();
        config.setLychee(lycheeRuleConfig);
        return config;
    }
    protected LycheeRuleSet testRuleSet(String weatherType) {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteCost().put("OFFICIAL_ROAD", 1.0D);
        ruleSet.getRouteCost().put("WATER", 1.2D);
        ruleSet.getRouteFreshnessLoss().put("OFFICIAL_ROAD", 0.06D);
        ruleSet.getRouteFreshnessLoss().put("WATER", 0.04D);
        ruleSet.getRouteFreshnessLoss().put("WAITING", 0.05D);
        ruleSet.getRouteFreshnessLoss().put("PROCESSING", 0.05D);
        ruleSet.getRouteFreshnessLoss().put("FORCED_PASSING", 0.05D);

        addResource(ruleSet, "S03", "ICE_BOX", 1);
        addResource(ruleSet, "S07", "FAST_HORSE", 1);

        LycheeRuleSet.WeatherRule weather = new LycheeRuleSet.WeatherRule();
        weather.setWeatherId("W_TEST");
        weather.setType(weatherType);
        weather.setStartRound(1);
        weather.setDurationRound(60);
        if ("HOT".equals(weatherType)) {
            weather.setFreshnessMultiplier(1.5D);
        } else if ("HEAVY_RAIN".equals(weatherType)) {
            weather.setFreshnessMultiplier(1.3D);
            weather.getRouteCostMultiplier().put("WATER", 1.35D);
        }
        ruleSet.getWeatherEvents().add(weather);
        ruleSet.getGuard().getMaxDefenseByNodeType().put("NORMAL", 6);
        ruleSet.getGuard().getMaxDefenseByNodeType().put("KEY_PASS", 7);
        ruleSet.getGuard().getMaxDefenseByNodeType().put("GATE", 4);
        ruleSet.getGuard().getMaxDefenseByNodeType().put("OBSTACLE", 5);
        ruleSet.getForcedPass().getTaxByNodeType().put("KEY_PASS", tax(15, 50));
        ruleSet.getForcedPass().getTaxByNodeType().put("NORMAL", tax(10, 40));
        ruleSet.getWindow().getBeats().put("BING_ZHENG", Arrays.asList("YAN_DIE", "QIANG_XING"));
        ruleSet.getWindow().getBeats().put("QIANG_XING", Arrays.asList("XIAN_GONG"));
        ruleSet.getWindow().getBeats().put("YAN_DIE", Arrays.asList("QIANG_XING", "XIAN_GONG"));
        ruleSet.getWindow().getBeats().put("XIAN_GONG", Arrays.asList("BING_ZHENG"));
        LycheeRuleSet.ResourceEffect iceBox = new LycheeRuleSet.ResourceEffect();
        iceBox.setEffectType("FRESHNESS_ADD");
        iceBox.setFreshnessAdd(8);
        ruleSet.getResourceEffects().put("ICE_BOX", iceBox);
        LycheeRuleSet.ResourceEffect fastHorse = new LycheeRuleSet.ResourceEffect();
        fastHorse.setEffectType("MOVE_BUFF");
        fastHorse.setDurationRound(12);
        fastHorse.setMoveMultiplier(0.8D);
        ruleSet.getResourceEffects().put("FAST_HORSE", fastHorse);
        LycheeRuleSet.ResourceEffect shortHorse = new LycheeRuleSet.ResourceEffect();
        shortHorse.setEffectType("MOVE_BUFF");
        shortHorse.setDurationRound(8);
        shortHorse.setMoveMultiplier(0.85D);
        ruleSet.getResourceEffects().put("SHORT_HORSE", shortHorse);
        LycheeRuleSet.RushTacticRule rushSpeed = new LycheeRuleSet.RushTacticRule();
        rushSpeed.setGoodFruitCost(2);
        rushSpeed.setDurationRound(15);
        rushSpeed.setMoveMultiplier(0.7D);
        rushSpeed.setFreshnessMultiplier(1.25D);
        ruleSet.getRush().getTactics().put("RUSH_SPEED", rushSpeed);
        LycheeRuleSet.RushTacticRule rushProtect = new LycheeRuleSet.RushTacticRule();
        rushProtect.setGoodFruitCost(0);
        rushProtect.setDurationRound(30);
        rushProtect.setFreshnessMultiplier(0.2D);
        ruleSet.getRush().getTactics().put("RUSH_PROTECT", rushProtect);
        LycheeRuleSet.RushTacticRule breakOrder = new LycheeRuleSet.RushTacticRule();
        breakOrder.setGoodFruitCost(1);
        breakOrder.setBadFruitCost(2);
        breakOrder.setAttackBonus(3);
        breakOrder.setVerifyRoundReduction(3);
        breakOrder.setMinVerifyRound(3);
        breakOrder.getBindActions().addAll(Arrays.asList("BREAK_GUARD", "VERIFY_GATE"));
        ruleSet.getRush().getTactics().put("BREAK_ORDER", breakOrder);
        ruleSet.getSquad().getResolveOrder().addAll(Arrays.asList(
                "SQUAD_REINFORCE", "SQUAD_WEAKEN", "SQUAD_CLEAR", "SQUAD_SCOUT"));
        ruleSet.getTasks().setMinTheoreticalArrivalRound(0);
        ruleSet.getTasks().setMaxTheoreticalArrivalDiffRound(0);
        LycheeRuleSet.SquadTacticRule reinforce = new LycheeRuleSet.SquadTacticRule();
        reinforce.setManpowerCost(2);
        reinforce.setDefenseDelta(2);
        ruleSet.getSquad().getTactics().put("SQUAD_REINFORCE", reinforce);
        LycheeRuleSet.SquadTacticRule weaken = new LycheeRuleSet.SquadTacticRule();
        weaken.setManpowerCost(2);
        weaken.setDefenseDelta(-2);
        ruleSet.getSquad().getTactics().put("SQUAD_WEAKEN", weaken);
        LycheeRuleSet.SquadTacticRule clear = new LycheeRuleSet.SquadTacticRule();
        clear.setManpowerCost(2);
        ruleSet.getSquad().getTactics().put("SQUAD_CLEAR", clear);
        LycheeRuleSet.SquadTacticRule scout = new LycheeRuleSet.SquadTacticRule();
        scout.setManpowerCost(1);
        ruleSet.getSquad().getTactics().put("SQUAD_SCOUT", scout);
        LycheeRuleSet.BountyRewardRule normalBounty = new LycheeRuleSet.BountyRewardRule();
        normalBounty.setScore(10);
        ruleSet.getBounty().getRewards().put("NORMAL_BOUNTY", normalBounty);
        LycheeRuleSet.BountyRewardRule keyBounty = new LycheeRuleSet.BountyRewardRule();
        keyBounty.setScore(18);
        ruleSet.getBounty().getRewards().put("KEY_BOUNTY", keyBounty);
        return ruleSet;
    }
    protected void addResource(LycheeRuleSet ruleSet, String nodeId, String resourceType, int count) {
        LycheeRuleSet.ResourceStock resource = new LycheeRuleSet.ResourceStock();
        resource.setNodeId(nodeId);
        resource.setResourceType(resourceType);
        resource.setCount(count);
        resource.setClaimRound(3);
        ruleSet.getResources().add(resource);
    }
    protected LycheeRuleSet.TaxRule tax(int baseTax, int cap) {
        LycheeRuleSet.TaxRule taxRule = new LycheeRuleSet.TaxRule();
        taxRule.setBaseTax(baseTax);
        taxRule.setCap(cap);
        return taxRule;
    }
    protected LycheeRuleSet.WeatherWindow weatherWindow(int eventIndex, int startMin, int startMax, int durationRound) {
        LycheeRuleSet.WeatherWindow window = new LycheeRuleSet.WeatherWindow();
        window.setEventIndex(eventIndex);
        window.setStartMin(startMin);
        window.setStartMax(startMax);
        window.setDurationRound(durationRound);
        return window;
    }
    protected LycheeRuleSet.ProcessNodeRule processNode(String nodeId, String processType,
                                                      int processRound, boolean canWindow) {
        LycheeRuleSet.ProcessNodeRule processNode = new LycheeRuleSet.ProcessNodeRule();
        processNode.setNodeId(nodeId);
        processNode.setProcessType(processType);
        processNode.setProcessRound(processRound);
        processNode.setCanWindow(canWindow);
        return processNode;
    }
    protected GameStartMap phase3Map() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(6);
        map.setMaxY(1);
        map.setData("101,0,103,104,109,110");

        GameMapNode s01 = node("S01", "start", 0, true, false, "START");
        GameMapNode s02 = node("S02", "official", 1, false, false, "STATION");
        GameMapNode s03 = node("S03", "resource", 2, false, false, "PASS");
        GameMapNode s04 = node("S04", "dock", 3, false, false, "DOCK");
        GameMapNode s07 = node("S07", "middle", 4, false, false, "STATION");
        GameMapNode s09 = node("S09", "before pass", 4, false, false, "STATION");
        GameMapNode s10 = node("S10", "pass", 5, false, true, "KEY_PASS");
        map.setNodes(Arrays.asList(s01, s02, s03, s04, s07, s09, s10));

        map.setEdges(Arrays.asList(
                edge("E01", "S01", "S02", 2, "OFFICIAL_ROAD"),
                edge("E02", "S01", "S04", 10, "WATER"),
                edge("E03", "S02", "S03", 1, "OFFICIAL_ROAD"),
                edge("E04", "S03", "S07", 1, "OFFICIAL_ROAD"),
                edge("E05", "S07", "S09", 1, "OFFICIAL_ROAD"),
                edge("E06", "S09", "S10", 1, "OFFICIAL_ROAD")
        ));
        return map;
    }
    protected GameStartMap phase3MapWithS05() {
        GameStartMap map = phase3Map();
        List<GameMapNode> nodes = new java.util.ArrayList<>(map.getNodes());
        nodes.add(node("S05", "water transfer", 4, false, false, "DOCK"));
        map.setNodes(nodes);
        List<GameMapEdge> edges = new java.util.ArrayList<>(map.getEdges());
        edges.add(edge("E07", "S04", "S05", 1, "WATER"));
        map.setEdges(edges);
        return map;
    }
    protected GameStartMap balancedRouteMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(8);
        map.setMaxY(1);
        map.setData("101,103,104,105,106,107,108,115");
        GameMapNode s01 = node("S01", "start", 0, true, false, "START");
        GameMapNode s03 = node("S03", "road task", 1, false, false, "STATION");
        GameMapNode s04 = node("S04", "water task", 2, false, false, "DOCK");
        GameMapNode s05 = node("S05", "water transfer", 3, false, false, "DOCK");
        GameMapNode s06 = node("S06", "mountain task", 4, false, false, "STATION");
        GameMapNode s07 = node("S07", "road middle", 5, false, false, "STATION");
        GameMapNode s08 = node("S08", "mountain middle", 6, false, false, "STATION");
        GameMapNode s15 = node("S15", "palace", 7, false, true, "PALACE");
        map.setNodes(Arrays.asList(s01, s03, s04, s05, s06, s07, s08, s15));
        map.setEdges(Arrays.asList(
                edge("ER1", "S01", "S03", 2, "OFFICIAL_ROAD"),
                edge("ER2", "S03", "S07", 2, "OFFICIAL_ROAD"),
                edge("EW1", "S01", "S04", 2, "WATER"),
                edge("EW2", "S04", "S05", 2, "WATER"),
                edge("EM1", "S01", "S06", 2, "MOUNTAIN"),
                edge("EM2", "S06", "S08", 2, "MOUNTAIN"),
                edge("EF1", "S07", "S15", 2, "PALACE_ROAD"),
                edge("EF2", "S05", "S15", 2, "PALACE_ROAD"),
                edge("EF3", "S08", "S15", 2, "PALACE_ROAD")
        ));
        return map;
    }
    protected GameStartMap gateContestMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(5);
        map.setMaxY(1);
        map.setData("101,114,115,103,107");
        GameMapNode s01 = node("S01", "start", 0, true, false, "START");
        GameMapNode s14 = node("S14", "gate", 1, false, false, "GATE");
        GameMapNode s10 = node("S10", "key pass", 2, false, false, "KEY_PASS");
        GameMapNode s15 = node("S15", "palace", 2, false, true, "PALACE");
        GameMapNode s03 = node("S03", "resource", 3, false, false, "PASS");
        GameMapNode s07 = node("S07", "middle", 4, false, false, "STATION");
        map.setNodes(Arrays.asList(s01, s14, s10, s15, s03, s07));
        map.setEdges(Arrays.asList(
                edge("E01", "S01", "S14", 1, "OFFICIAL_ROAD"),
                edge("E02", "S14", "S10", 1, "OFFICIAL_ROAD"),
                edge("E03", "S14", "S15", 1, "PALACE_ROAD")
        ));
        return map;
    }
    protected GameStartMap taskScheduleMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(8);
        map.setMaxY(1);
        map.setData("101,102,103,104,107,109,114,115");
        GameMapNode s01 = node("S01", "start", 0, true, false, "START");
        GameMapNode s02 = node("S02", "station-02", 1, false, false, "STATION");
        GameMapNode s03 = node("S03", "station-03", 2, false, false, "STATION");
        GameMapNode s04 = node("S04", "dock", 3, false, false, "DOCK");
        GameMapNode s07 = node("S07", "station-07", 4, false, false, "STATION");
        GameMapNode s09 = node("S09", "station-09", 5, false, false, "STATION");
        GameMapNode s14 = node("S14", "gate", 6, false, false, "GATE");
        GameMapNode s15 = node("S15", "palace", 7, false, true, "PALACE");
        map.setNodes(Arrays.asList(s01, s02, s03, s04, s07, s09, s14, s15));
        map.setEdges(Arrays.asList(
                edge("E01", "S01", "S02", 1, "OFFICIAL_ROAD"),
                edge("E02", "S02", "S03", 1, "OFFICIAL_ROAD"),
                edge("E03", "S03", "S04", 1, "OFFICIAL_ROAD"),
                edge("E04", "S04", "S07", 1, "OFFICIAL_ROAD"),
                edge("E05", "S07", "S09", 1, "OFFICIAL_ROAD"),
                edge("E06", "S09", "S14", 1, "OFFICIAL_ROAD"),
                edge("E07", "S14", "S15", 1, "OFFICIAL_ROAD")
        ));
        return map;
    }
    protected GameStartMap nearCoordinateLongRouteGateMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(3);
        map.setMaxY(1);
        map.setData("101,114,115");
        GameMapNode s01 = node("S01", "start", 0, true, false, "START");
        GameMapNode s14 = node("S14", "gate", 1, false, false, "GATE");
        GameMapNode s15 = node("S15", "palace", 2, false, true, "PALACE");
        map.setNodes(Arrays.asList(s01, s14, s15));
        map.setEdges(Arrays.asList(
                edge("E01", "S01", "S14", 100, "OFFICIAL_ROAD"),
                edge("E02", "S14", "S15", 1, "OFFICIAL_ROAD")
        ));
        return map;
    }
    protected GameStartMap edgeFairnessTaskMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(3);
        map.setMaxY(1);
        map.setData("101,102,103");
        GameMapNode s01 = node("S01", "start", 0, true, false, "START");
        GameMapNode s02 = node("S02", "task", 1, false, false, "STATION");
        GameMapNode s03 = node("S03", "terminal", 2, false, true, "PALACE");
        map.setNodes(Arrays.asList(s01, s02, s03));
        map.setEdges(Arrays.asList(
                edge("E01", "S01", "S02", 20, "OFFICIAL_ROAD"),
                edge("E02", "S02", "S03", 1, "OFFICIAL_ROAD")
        ));
        return map;
    }
    protected GameMapNode node(String id, String name, int x, boolean start, boolean terminal, String type) {
        GameMapNode node = new GameMapNode();
        node.setNodeId(id);
        node.setName(name);
        node.setX(x);
        node.setY(0);
        node.setStart(start);
        node.setTerminal(terminal);
        node.setNodeType(type);
        return node;
    }
    protected GameMapEdge edge(String id, String from, String to, int distance, String routeType) {
        GameMapEdge edge = new GameMapEdge();
        edge.setEdgeId(id);
        edge.setFromNode(from);
        edge.setToNode(to);
        edge.setDistance(distance);
        edge.setRouteType(routeType);
        edge.setBidirectional(true);
        return edge;
    }
    protected LycheeRuleSet.TaskTemplateRule taskTemplate(String templateId, String processType,
                                                        String nodeId, int processRound, int score) {
        return taskTemplate(templateId, processType, java.util.Collections.singletonList(nodeId), processRound, score);
    }
    protected LycheeRuleSet.TaskTemplateRule taskTemplate(String templateId, String processType,
                                                        List<String> nodeIds, int processRound, int score) {
        LycheeRuleSet.TaskTemplateRule template = new LycheeRuleSet.TaskTemplateRule();
        template.setTaskTemplateId(templateId);
        template.setName(templateId);
        template.getCandidateNodeIds().addAll(nodeIds);
        template.setProcessType(processType);
        template.setProcessRound(processRound);
        template.setScore(score);
        return template;
    }
    protected LycheeRuleSet.TaskRefreshRule taskRefresh(int round, int count, int expireRound) {
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(round);
        refresh.setCount(count);
        refresh.setExpireRound(expireRound);
        return refresh;
    }
    protected void addDefaultTaskScheduleTemplates(LycheeRuleSet ruleSet) {
        ruleSet.getTasks().getTemplates().add(taskTemplate("T01", "PASS_NODE", "S02", 3, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T02", "STATION_PROCESS", "S03", 4, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T04", "CLEAR_OBSTACLE", "S04", 8, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T06", "CLAIM_TASK", "S07", 4, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T08", "CLAIM_TASK", "S09", 6, 15));
    }
    protected LycheeTaskState addTask(GameContext context, LycheeRuleSet.TaskTemplateRule template, String taskId,
                                    String nodeId, int refreshRound, int expireRound) {
        LycheeTaskState task = new LycheeTaskState();
        task.setTaskId(taskId);
        task.setTaskTemplateId(template.getTaskTemplateId());
        task.setName(template.getName());
        task.setNodeId(nodeId);
        task.setProcessType(template.getProcessType());
        task.setProcessRound(template.getProcessRound());
        task.setScore(template.getScore());
        task.setRefreshRound(refreshRound);
        task.setExpireRound(expireRound);
        task.setActive(true);
        context.getRequiredBean(LycheeMatchState.class).getTasks().add(task);
        return task;
    }
    protected void playRound(GameContext context) {
        keeper.beforeAction(context);
        keeper.action(context);
        keeper.afterAction(context);
    }
    protected LycheeContestState playTaskDrawContest(GameContext context, int startRound, String taskId) {
        appendMain(context, startRound, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(taskId)
                .build());
        appendMain(context, startRound, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(taskId)
                .build());
        playRound(context);
        LycheeContestState contest = lastContest(context);
        nextRound(context);
        playDrawWindowCards(context, startRound, contest);
        return contest;
    }
    protected LycheeContestState playResourceDrawContest(GameContext context, int startRound,
                                                       String targetNodeId, String resourceType) {
        appendMain(context, startRound, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId(targetNodeId)
                .resourceType(resourceType)
                .build());
        appendMain(context, startRound, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId(targetNodeId)
                .resourceType(resourceType)
                .build());
        playRound(context);
        LycheeContestState contest = lastContest(context);
        nextRound(context);
        playDrawWindowCards(context, startRound, contest);
        return contest;
    }
    protected void playDrawWindowCards(GameContext context, int startRound, LycheeContestState contest) {
        for (int round = startRound + 1; round <= startRound + 3; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }
    }
    protected void playRedWinsWindowCards(GameContext context, int firstCardRound, LycheeContestState contest) {
        for (int round = firstCardRound; round < firstCardRound + 3; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "XIAN_GONG");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            if (round < firstCardRound + 2) {
                nextRound(context);
            }
        }
    }
    protected void playWaitRounds(GameContext context, int startRound, int endRound) {
        for (int round = startRound; round <= endRound; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }
    }
    protected LycheeContestState lastContest(GameContext context) {
        List<LycheeContestState> contests = context.getRequiredBean(LycheeMatchState.class).getActiveContests();
        return contests.get(contests.size() - 1);
    }
    protected LycheeContestState activeContest(String contestId, String contestType, String targetNodeId) {
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId(contestId);
        contest.setContestType(contestType);
        contest.setTargetNodeId(targetNodeId);
        contest.setRedPlayerId(1001);
        contest.setBluePlayerId(2002);
        contest.setDeadlineRound(1);
        return contest;
    }
    protected void nextRound(GameContext context) {
        context.getRequiredBean(GameRoundManager.class).nextRound();
    }
    protected void appendWait(GameContext context, int round, int playerId) {
        appendMain(context, round, playerId, RoleAction.builder().action(ActionType.WAIT).build());
    }
    protected void appendMain(GameContext context, int round, int playerId, RoleAction action) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(action);
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }
    protected void appendWindow(GameContext context, int round, int playerId, String contestId, String card) {
        appendMain(context, round, playerId, RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contestId)
                .card(card)
                .build());
    }
}
