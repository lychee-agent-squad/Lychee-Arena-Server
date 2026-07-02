package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.GameConfigurer;
import com.huawei.game.config.GameMapLoader;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;
import com.huawei.game.utils.JsonUtils;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LycheeGameRoleKeeperTest {
    private final LycheeGameRoleKeeper keeper = new LycheeGameRoleKeeper();

    @Test
    void loadMapFromJsonWithNodesAndEdges() {
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");

        assertThat(map).isNotNull();
        assertThat(map.getMaxX()).isEqualTo(80);
        assertThat(map.getMaxY()).isEqualTo(60);
        assertThat(map.getData().split(",")).hasSize(80 * 60);
        assertThat(map.getNodes()).hasSize(15);
        assertThat(map.getEdges()).hasSize(21);
        assertThat(map.getNodes()).extracting(GameMapNode::getNodeId)
                .containsExactly("S01", "S02", "S03", "S04", "S05", "S06", "S07", "S08",
                        "S09", "S10", "S11", "S12", "S13", "S14", "S15");
        assertThat(map.getEdges()).extracting(GameMapEdge::getRouteType)
                .contains("ROAD", "WATER", "MOUNTAIN", "BRANCH");
        assertThat(map.getEdges()).anySatisfy(edge -> {
            assertThat(edge.getFromNode()).isEqualTo("S01");
            assertThat(edge.getToNode()).isEqualTo("S02");
            assertThat(edge.getDistance()).isEqualTo(30);
            assertThat(edge.getRouteType()).isEqualTo("ROAD");
        });
        assertThat(map.getEdges()).anySatisfy(edge -> {
            assertThat(edge.getFromNode()).isEqualTo("S04");
            assertThat(edge.getToNode()).isEqualTo("S05");
            assertThat(edge.getDistance()).isEqualTo(44);
            assertThat(edge.getRouteType()).isEqualTo("WATER");
        });
        assertThat(map.getEdges()).anySatisfy(edge -> {
            assertThat(edge.getFromNode()).isEqualTo("S06");
            assertThat(edge.getToNode()).isEqualTo("S08");
            assertThat(edge.getDistance()).isEqualTo(54);
            assertThat(edge.getRouteType()).isEqualTo("MOUNTAIN");
        });
    }

    @Test
    void defaultRuleSetContainsV483StaticSettings() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertThat(ruleSet).isNotNull();
        assertThat(ruleSet.getInitial().getGoodFruit()).isEqualTo(100);
        assertThat(ruleSet.getInitial().getFreshness()).isEqualTo(100.0D);
        assertThat(ruleSet.getInitial().getSquadAvailable()).isEqualTo(8);
        assertThat(ruleSet.getInitial().getGuardActionPoint()).isEqualTo(4);
        assertThat(ruleSet.getFreshness().getThresholds())
                .containsExactly(90, 80, 70, 60, 50, 40, 30, 20, 10);
        assertThat(ruleSet.getScoring().getDeliveryScore()).isEqualTo(240);
        assertThat(ruleSet.getScoring().getGoodFruitScore()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getFreshnessScore()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getTimeScore()).isEqualTo(70);
        assertThat(ruleSet.getScoring().getTaskScoreCap()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getBountyScoreCap()).isEqualTo(80);
        assertThat(ruleSet.getScoring().getUnfinishedTaskScoreCap()).isEqualTo(80);
        assertThat(ruleSet.getScoring().getUnfinishedBountyScoreCap()).isEqualTo(25);
        assertThat(ruleSet.getScoring().getDeliveryScoreFullTaskScore()).isEqualTo(180);
        assertThat(ruleSet.getScoring().getDeliveryScoreMinFactor()).isEqualTo(0.5D);
        assertThat(ruleSet.getScoring().getTimeScoreFullTaskScore()).isEqualTo(90);
        assertThat(ruleSet.getScoring().getTaskMilestoneBonuses())
                .containsEntry("60", 15)
                .containsEntry("90", 20)
                .containsEntry("110", 15);
        assertThat(ruleSet.getScoring().getBountyCompletionBonus()).isEqualTo(20);
        assertThat(ruleSet.getResources())
                .extracting(resource -> resource.getNodeId() + ":" + resource.getResourceType() + ":" + resource.getCount())
                .containsExactly(
                        "S03:ICE_BOX:1", "S03:PASS_TOKEN:1", "S03:INTEL:1",
                        "S04:SHORT_HORSE:1", "S04:BOAT_RIGHT:1", "S04:INTEL:1",
                        "S06:ICE_BOX:1", "S06:INTEL:1",
                        "S08:SHORT_HORSE:1", "S08:PASS_TOKEN:1", "S08:INTEL:1",
                        "S07:ICE_BOX:1", "S07:SHORT_HORSE:1", "S11:INTEL:1",
                        "S09:FAST_HORSE:1", "S09:OFFICIAL_PERMIT:1", "S10:INTEL:1",
                        "S13:PASS_TOKEN:1", "S13:OFFICIAL_PERMIT:1", "S13:INTEL:1");
        assertThat(ruleSet.getRouteCost()).containsEntry("ROAD", 1.38D)
                .containsEntry("WATER", 1.25D)
                .containsEntry("MOUNTAIN", 1.78D)
                .containsEntry("BRANCH", 1.55D)
                .doesNotContainKeys("OFFICIAL_ROAD", "PALACE_ROAD");
        assertThat(ruleSet.getRouteFreshnessLoss()).containsEntry("ROAD", 0.055D)
                .containsEntry("WATER", 0.045D)
                .containsEntry("MOUNTAIN", 0.07D)
                .containsEntry("COST_BANKRUPT", 0.0D)
                .doesNotContainKeys("OFFICIAL_ROAD", "PALACE_ROAD");
        assertThat(ruleSet.getSquad().getMaxActionsPerRound()).isEqualTo(1);
        assertThat(ruleSet.getSquad().getScoutMarkerProcessTypes())
                .contains("TRANSFER", "PASS_TRANSFER", "PALACE_TRANSFER");
        assertThat(ruleSet.getSquad().getTactics().keySet())
                .containsExactlyInAnyOrder("SQUAD_SCOUT", "SQUAD_CLEAR", "SQUAD_REINFORCE", "SQUAD_WEAKEN");
        assertThat(ruleSet.getRush().getTrigger().getMinRound()).isEqualTo(390);
        assertThat(ruleSet.getRush().getTactics().keySet())
                .containsExactlyInAnyOrder("RUSH_SPEED", "RUSH_PROTECT", "BREAK_ORDER");
        assertThat(ruleSet.getWindow().getDockProcessTypes()).contains("BOARD", "WATER_TRANSFER");
        assertThat(ruleSet.getWeatherEvents()).anySatisfy(weather -> {
            assertThat(weather.getType()).isEqualTo("HEAVY_RAIN");
            assertThat(weather.getRouteCostMultiplier()).containsEntry("WATER", 1.35D);
            assertThat(weather.getProcessRoundAdd()).containsEntry("BOARD", 4)
                    .containsEntry("WATER_TRANSFER", 4);
        });
        assertThat(ruleSet.getResourceEffects().get("BOAT_RIGHT").getEffectType()).isEqualTo("DOCK_MARKER");
        assertThat(ruleSet.getWindow().getExtremeTie()).isEmpty();
        assertThat(ruleSet.getTasks().getMaxInstances()).isEqualTo(18);
        assertThat(ruleSet.getTasks().getMaxActive()).isEqualTo(10);
        assertThat(ruleSet.getTasks().getMaxTheoreticalArrivalDiffRound()).isEqualTo(30);
        assertThat(ruleSet.getTasks().getRefreshes())
                .extracting(refresh -> refresh.getRound() + ":" + refresh.getCount() + ":"
                        + refresh.getExpireRound())
                .containsExactly("1:3:220", "100:3:220", "200:3:220", "300:3:220",
                        "360:3:180", "400:3:200");
        assertThat(ruleSet.getTasks().getRefreshes())
                .allSatisfy(refresh -> assertThat(refresh.getRouteBuckets())
                        .containsExactly("ROAD", "WATER", "MOUNTAIN"));
        assertThat(ruleSet.getTasks().getRouteTaskBuckets())
                .containsEntry("ROAD", java.util.Arrays.asList("S03", "S07", "S09", "S11", "S13"))
                .containsEntry("WATER", java.util.Arrays.asList("S04", "S05", "S09", "S10", "S12", "S13"))
                .containsEntry("MOUNTAIN", java.util.Arrays.asList("S06", "S08", "S10", "S11", "S12"));
        assertThat(ruleSet.getTasks().getTemplates())
                .extracting(LycheeRuleSet.TaskTemplateRule::getTaskTemplateId)
                .containsExactly("T01", "T08", "T04", "T02", "T06", "T11", "T12", "T13", "T14")
                .doesNotContain("T03", "T05", "T07", "T09", "T10");
        assertThat(ruleSet.getTasks().getTemplates())
                .extracting(template -> template.getTaskTemplateId() + ":" + template.getProcessRound()
                        + ":" + template.getScore())
                .containsExactly("T01:3:30", "T08:4:30", "T04:6:30", "T02:4:30", "T06:3:30",
                        "T11:4:30", "T12:5:15", "T13:5:15", "T14:5:15");
        assertThat(ruleSet.getBounty().getRewards().keySet()).contains("NORMAL_BOUNTY", "KEY_BOUNTY");
        assertThat(ruleSet.getBounty().getRandomRewardPool()).isEmpty();
        assertThat(ruleSet.getBounty().getRewards().values())
                .allSatisfy(reward -> assertThat(reward.getResourcePool()).isEmpty());
        assertThat(ruleSet.getObstacles().getTypes())
                .contains("ROCKFALL", "FLOOD", "MUD", "DOCK_BLOCK", "PASS_CROWD", "BROKEN_BRIDGE", "LANDSLIDE");
        assertThat(ruleSet.getObstacles().getCandidateNodeIds()).containsExactly("S06", "S08", "S10", "S11");
        assertThat(ruleSet.getObstacles().getClearActions()).containsExactly("CLEAR", "SQUAD_CLEAR");
        assertThat(ruleSet.getObstacles().getMainClearRound()).isEqualTo(6);
        assertThat(ruleSet.getObstacles().getResidualPassTaxRound()).isEqualTo(6);
        assertThat(ruleSet.getObstacles().getResidualPassTaxDurationRound()).isEqualTo(30);
        assertThat(ruleSet.getTasks().getTemplates()).anySatisfy(template -> {
            assertThat(template.getTaskTemplateId()).isEqualTo("T04");
            assertThat(template.getCandidateNodeIds()).containsExactly("S06", "S08");
        });
        assertThat(ruleSet.getTasks().getTemplates()).anySatisfy(template -> {
            assertThat(template.getTaskTemplateId()).isEqualTo("T06");
            assertThat(template.getCandidateNodeIds()).containsExactly("S09", "S04", "S06");
        });
        assertThat(ruleSet.getTasks().getTemplates()).anySatisfy(template -> {
            assertThat(template.getTaskTemplateId()).isEqualTo("T08");
            assertThat(template.getCandidateNodeIds()).containsExactly("S04", "S05");
        });
        assertThat(ruleSet.getSafety().getSafeZoneNodeIds()).contains("S15");
        assertThat(ruleSet.getSafety().getSafeZoneForbiddenActions()).contains("PROCESS", "dock");
        assertThat(ruleSet.getPenalty().getPostDeliverPenaltyPerAction()).isEqualTo(5);
        assertThat(ruleSet.getPenalty().getPostDeliverPenaltyCap()).isEqualTo(30);
        assertThat(ruleSet.getPenalty().getIllegalFreeCount()).isEqualTo(5);
        assertThat(ruleSet.getRetirement().getRetireAfterMissingRounds()).isEqualTo(60);
        assertThat(ruleSet.getWeatherPolicy().getWindows()).hasSize(4);
    }

    @Test
    void defaultGameConfigUsesCompetitionRuntimeSettings() {
        GameConfig config = GameConfigurer.bindAndCreate("game", GameConfig.class);

        assertThat(config.getPlayer().getNumber()).isEqualTo(2);
        assertThat(config.getRuntimeSettings().getMaxTime()).isEqualTo(600);
        assertThat(config.getRuntimeSettings().getMaxGameRound()).isEqualTo(600);
        assertThat(config.getRuntimeSettings().getRoundMaxTimeout()).isEqualTo(500);
        assertThat(config.getRuntimeSettings().isResolveWhenAllActionsSubmitted()).isTrue();
        assertThat(config.getRuntimeSettings().getMaxRegisterTimeout()).isEqualTo(30000);
        assertThat(config.getRuntimeSettings().getMaxReadyTimeout()).isEqualTo(30000);
        assertThat(config.getSeed()).isZero();
        assertThat(config.getMap().getPath()).isEqualTo("classpath:maps/map_config.json");
        assertThat(config.getOutput().getReplayFilePath()).isEqualTo("./replay.txt");
        assertThat(config.getOutput().getDebugReplayFilePath()).isEqualTo("./debug_replay.txt");
    }

    @Test
    void initAcceptsDefaultRuleSetWithDefaultMap() {
        GameContext context = createContext(defaultConfig(), GameMapLoader.load("classpath:maps/map_config.json"));

        keeper.init(context);

        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        assertThat(matchState.getNodes()).containsKeys("S01", "S15");
        assertThat(matchState.getNodes().get("S03").getResourceStock()).containsEntry("ICE_BOX", 1);
        assertThat(matchState.getNodes().get("S14").getProcessType()).isEqualTo("VERIFY");
    }

    @Test
    void initAppliesMapGameplayBindingsWhenPresent() {
        GameStartMap map = gameplayMap();
        LycheeRuleSet ruleSet = ruleSetWithLegacyMapBindings();
        GameContext context = createContext(defaultConfig(), map);
        context.putBean(ruleSet);

        keeper.init(context);

        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        assertThat(matchState.getNodes().get("N02").getResourceStock()).containsEntry("ICE_BOX", 2);
        assertThat(matchState.getNodes().get("N03").getProcessType()).isEqualTo("VERIFY");
        assertThat(matchState.getNodes().get("N05").isHasObstacle()).isTrue();
        assertThat(ruleSet.getRush().getTrigger().getGateNodeId()).isEqualTo("N03");
        assertThat(ruleSet.getRush().getTrigger().getExcludedTriggerNodeIds()).containsExactly("N05");
        assertThat(ruleSet.getSafety().getSafeZoneNodeIds()).containsExactly("N04");
        assertThat(ruleSet.getSafety().getReverifyNodeId()).isEqualTo("N03");
        assertThat(ruleSet.getTasks().getTemplates()).anySatisfy(template -> {
            assertThat(template.getTaskTemplateId()).isEqualTo("T01");
            assertThat(template.getCandidateNodeIds()).containsExactly("N02");
        });
        assertThat(ruleSet.getTasks().getTemplates())
                .noneSatisfy(template -> assertThat(template.getTaskTemplateId()).isEqualTo("T09"));
    }

    @Test
    void initKeepsRuleSetBindingsWhenMapGameplayAbsent() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        LycheeRuleSet.ResourceStock resource = new LycheeRuleSet.ResourceStock();
        resource.setNodeId("S02");
        resource.setResourceType("ICE_BOX");
        resource.setCount(1);
        ruleSet.getResources().add(resource);
        context.putBean(ruleSet);

        keeper.init(context);

        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        assertThat(matchState.getNodes().get("S02").getResourceStock()).containsEntry("ICE_BOX", 1);
    }

    @Test
    void initUsesInitialValuesFromRuleSet() {
        GameContext context = createContext(defaultConfig(), simpleMap(2));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getInitial().setGoodFruit(88);
        ruleSet.getInitial().setFreshness(96.0D);
        ruleSet.getInitial().setSquadAvailable(5);
        ruleSet.getInitial().setGuardActionPoint(2);
        ruleSet.getFreshness().setThresholds(Arrays.asList(92, 80));
        context.putBean(ruleSet);

        keeper.init(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getGoodFruit()).isEqualTo(88);
        assertThat(red.getFreshness()).isEqualTo(96.0D);
        assertThat(red.getSquadAvailable()).isEqualTo(5);
        assertThat(red.getGuardActionPoint()).isEqualTo(2);
        assertThat(red.getNextFreshnessThreshold()).isEqualTo(92);
    }

    @Test
    void loadMapRejectsInvalidGridLength() {
        GameStartMap map = simpleMap(1);
        map.setData("5,0");

        assertThatThrownBy(() -> new GenericGameMap().loadMap(map))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("Map data length");
    }

    @Test
    void loadMapRejectsUnknownEdgeEndpoint() {
        GameStartMap map = simpleMap(1);
        map.getEdges().get(0).setToNode("S99");

        assertThatThrownBy(() -> new GenericGameMap().loadMap(map))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("unknown node");
    }

    @Test
    void initRejectsRuleSetResourceNodeMissingFromMap() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        LycheeRuleSet.ResourceStock resource = new LycheeRuleSet.ResourceStock();
        resource.setNodeId("S99");
        resource.setResourceType("ICE_BOX");
        resource.setCount(1);
        ruleSet.getResources().add(resource);
        context.putBean(ruleSet);

        assertThatThrownBy(() -> keeper.init(context))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("rule resource node");
    }

    @Test
    void initRejectsRuleSetProcessNodeMissingFromMap() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        LycheeRuleSet.ProcessNodeRule processNode = new LycheeRuleSet.ProcessNodeRule();
        processNode.setNodeId("S99");
        processNode.setProcessType("TRANSFER");
        processNode.setProcessRound(4);
        ruleSet.getProcessNodes().add(processNode);
        context.putBean(ruleSet);

        assertThatThrownBy(() -> keeper.init(context))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("rule process node");
    }

    @Test
    void initRejectsRuleSetTaskCandidateNodeMissingFromMap() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        LycheeRuleSet.TaskTemplateRule template = new LycheeRuleSet.TaskTemplateRule();
        template.setTaskTemplateId("T_BAD");
        template.setCandidateNodeIds(Collections.singletonList("S99"));
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);

        assertThatThrownBy(() -> keeper.init(context))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("rule task candidate node");
    }

    @Test
    void initRejectsRuleSetObstacleAndSafetyNodeMissingFromMap() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getObstacles().getCandidateNodeIds().add("S99");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S98");
        context.putBean(ruleSet);

        assertThatThrownBy(() -> keeper.init(context))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("rule obstacle candidate node");
    }

    @Test
    void moveConsumesOneTickProgressAndFreshnessWithoutRegistration() {
        GameContext context = createContext(defaultConfig(), simpleMap(2));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteFreshnessLoss().put("DEFAULT_MOVE", 0.5D);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getCurrentNodeId()).isEqualTo("S01");
        assertThat(red.getNextNodeId()).isEqualTo("S02");
        assertThat(red.getMoveProgress()).isEqualTo(0.5D);
        assertThat(red.getEdgeProgressMs()).isEqualTo(1000);
        assertThat(red.getEdgeTotalMs()).isEqualTo(2000);
        assertThat(red.getEdgeProgressPermille()).isEqualTo(500);
        assertThat(red.getFreshness()).isEqualTo(99.5D);
        assertThat(red.getGoodFruit()).isEqualTo(100);
    }

    @Test
    void weatherChangesOnlyCurrentTickProgressAndKeepsEdgeTotalMsStable() {
        GameContext context = createContext(defaultConfig(), waterMap(10));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteCost().put("WATER", 1.2D);
        LycheeRuleSet.WeatherRule rain = new LycheeRuleSet.WeatherRule();
        rain.setWeatherId("W_RAIN");
        rain.setType("HEAVY_RAIN");
        rain.setStartRound(1);
        rain.setDurationRound(60);
        rain.getRouteCostMultiplier().put("WATER", 1.35D);
        ruleSet.getWeatherEvents().add(rain);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendWait(context, 1, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getRouteEdgeId()).isEqualTo("E01");
        assertThat(red.getEdgeTotalMs()).isEqualTo(12000);
        assertThat(red.getEdgeProgressMs()).isEqualTo(740);
        assertThat(red.getEdgeProgressPermille()).isEqualTo(61);
    }

    @Test
    void freshnessCrossingThresholdTurnsGoodFruitToBadFruit() {
        GameContext context = createContext(defaultConfig(), simpleMap(2));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteFreshnessLoss().put("DEFAULT_MOVE", 11.0D);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getFreshness()).isEqualTo(89.0D);
        assertThat(red.getGoodFruit()).isEqualTo(99);
        assertThat(red.getBadFruit()).isEqualTo(1);
    }

    @Test
    void freshnessThresholdsComeFromRuleSetInOrder() {
        GameContext context = createContext(defaultConfig(), simpleMap(2));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getInitial().setGoodFruit(10);
        ruleSet.getInitial().setFreshness(100.0D);
        ruleSet.getFreshness().setThresholds(Arrays.asList(95, 90));
        ruleSet.getRouteFreshnessLoss().put("DEFAULT_MOVE", 11.0D);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getFreshness()).isEqualTo(89.0D);
        assertThat(red.getGoodFruit()).isEqualTo(8);
        assertThat(red.getBadFruit()).isEqualTo(2);
        assertThat(red.getNextFreshnessThreshold()).isEqualTo(0);
    }

    @Test
    void freshnessReachingZeroScrapsRemainingGoodFruit() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteFreshnessLoss().put("WAITING", 0.2D);
        context.putBean(ruleSet);
        keeper.init(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setFreshness(0.1D);
        red.setGoodFruit(12);
        red.setBadFruit(3);
        red.setFrozenGoodFruit(2);
        red.setCurrentProcessType("SET_GUARD");
        red.setProcessTargetNodeId("S01");
        red.setProcessRemainingRound(3);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        assertThat(red.getFreshness()).isZero();
        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isEqualTo(12);
        assertThat(red.getState()).isEqualTo("COST_BANKRUPT");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("GOOD_FRUIT_SCRAP");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("scrappedGoodFruit", 3)
                            .containsEntry("scrappedFrozenGoodFruit", 2);
                })
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("COST_BANKRUPT"));
    }

    @Test
    void costBankruptRecoveryAllowsCurrentActionAfterResetToIdle() {
        GameContext context = createContext(defaultConfig(), simpleMap(2));
        context.putBean(new LycheeRuleSet());
        keeper.init(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setState("COST_BANKRUPT");
        red.setCurrentProcessType(null);
        red.setProcessRemainingRound(0);

        appendMove(context, 1, 1001, "S02");
        appendWait(context, 1, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        assertThat(red.getState()).isEqualTo("MOVING");
        assertThat(red.getNextNodeId()).isEqualTo("S02");
        assertThat(red.getEdgeProgressMs()).isGreaterThan(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "COST_BANKRUPT_ACTION_FORBIDDEN");
                });
    }

    @Test
    void residualPassTaxIsFixedExtraTimeAndNotAcceleratedBySpeedBuff() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteCost().put("ROAD", 1.0D);
        ruleSet.getObstacles().setResidualPassTaxRound(6);
        ruleSet.getObstacles().setResidualPassTaxDurationRound(30);
        context.putBean(ruleSet);
        keeper.init(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.getBuffs().add(LycheeBuffState.moveBuff("FAST_HORSE", 10, 0.8D));
        LycheeNodeState terminal = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        terminal.setResidualPassTaxOwnerPlayerId(2002);
        terminal.setResidualPassTaxOwnerTeamId("BLUE");
        terminal.setResidualPassTaxUntilRound(30);
        terminal.setResidualPassTaxRound(6);

        for (int round = 1; round <= 6; round++) {
            appendMove(context, round, 1001, "S02");
            appendWait(context, round, 2002);
            keeper.beforeAction(context);
            keeper.action(context);
            context.getRequiredBean(GameRoundManager.class).nextRound();
        }

        assertThat(red.getCurrentNodeId()).isEqualTo("S01");
        assertThat(red.getNextNodeId()).isEqualTo("S02");
        assertThat(red.getEdgeTotalMs()).isEqualTo(7000);
        assertThat(red.getEdgeProgressMs()).isEqualTo(6000);

        appendMove(context, 7, 1001, "S02");
        appendWait(context, 7, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S02");
        assertThat(red.getState()).isEqualTo("IDLE");
    }

    @Test
    void deliverAtTerminalCalculatesBaseScore() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRouteFreshnessLoss().put("DEFAULT_MOVE", 0.5D);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);
        context.getRequiredBean(GameRoundManager.class).nextRound();

        context.getRequiredBean(LycheeTeamState.class, 1001).setVerified(true);
        context.getRequiredBean(LycheeTeamState.class, 2002).setVerified(true);
        appendDeliver(context, 2, 1001);
        appendDeliver(context, 2, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.isDelivered()).isTrue();
        assertThat(red.getScoreDetail().getDelivery()).isEqualTo(120);
        assertThat(red.getScoreDetail().getGoodFruit()).isEqualTo(180);
        assertThat(red.getScoreDetail().getFreshness()).isEqualTo(179);
        assertThat(red.getScoreDetail().getTime()).isZero();
        assertThat(red.getTotalScore()).isEqualTo(479);
    }

    @Test
    void deliverScoreUsesScoringRulesFromRuleSet() {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getInitial().setGoodFruit(100);
        ruleSet.getInitial().setFreshness(100.0D);
        ruleSet.getScoring().setDeliveryScore(100);
        ruleSet.getScoring().setDeliveryScoreFullTaskScore(0);
        ruleSet.getScoring().setGoodFruitScore(50);
        ruleSet.getScoring().setFreshnessScore(25);
        ruleSet.getScoring().setTimeScore(10);
        ruleSet.getScoring().setTimeScoreFullTaskScore(0);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMove(context, 1, 1001, "S02");
        appendMove(context, 1, 2002, "S02");
        keeper.beforeAction(context);
        keeper.action(context);
        context.getRequiredBean(GameRoundManager.class).nextRound();

        context.getRequiredBean(LycheeTeamState.class, 1001).setVerified(true);
        context.getRequiredBean(LycheeTeamState.class, 2002).setVerified(true);
        appendDeliver(context, 2, 1001);
        appendDeliver(context, 2, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getScoreDetail().getDelivery()).isEqualTo(100);
        assertThat(red.getScoreDetail().getGoodFruit()).isEqualTo(50);
        assertThat(red.getScoreDetail().getFreshness()).isEqualTo(25);
        assertThat(red.getScoreDetail().getTime()).isEqualTo(9);
        assertThat(red.getTotalScore()).isEqualTo(184);
    }

    @Test
    void deliverRequiresPositiveGoodFruitAndFreshness() {
        GameContext noGoodFruitContext = createContext(defaultConfig(), simpleMap(1));
        noGoodFruitContext.putBean(new LycheeRuleSet());
        keeper.init(noGoodFruitContext);
        LycheeTeamState noGoodFruit = noGoodFruitContext.getRequiredBean(LycheeTeamState.class, 1001);
        noGoodFruit.setCurrentNodeId("S02");
        noGoodFruit.setVerified(true);
        noGoodFruit.setGoodFruit(0);

        appendDeliver(noGoodFruitContext, 1, 1001);
        appendWait(noGoodFruitContext, 1, 2002);
        keeper.beforeAction(noGoodFruitContext);
        keeper.action(noGoodFruitContext);

        assertThat(noGoodFruit.isDelivered()).isFalse();
        assertThat(noGoodFruit.getIllegalActionCount()).isZero();
        assertThat(noGoodFruitContext.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "DELIVER_REQUIREMENT_NOT_MET");
                });

        GameContext noFreshnessContext = createContext(defaultConfig(), simpleMap(1));
        noFreshnessContext.putBean(new LycheeRuleSet());
        keeper.init(noFreshnessContext);
        LycheeTeamState noFreshness = noFreshnessContext.getRequiredBean(LycheeTeamState.class, 1001);
        noFreshness.setCurrentNodeId("S02");
        noFreshness.setVerified(true);
        noFreshness.setFreshness(0.0D);

        appendDeliver(noFreshnessContext, 1, 1001);
        appendWait(noFreshnessContext, 1, 2002);
        keeper.beforeAction(noFreshnessContext);
        keeper.action(noFreshnessContext);

        assertThat(noFreshness.isDelivered()).isFalse();
        assertThat(noFreshness.getIllegalActionCount()).isZero();
        assertThat(noFreshnessContext.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "DELIVER_REQUIREMENT_NOT_MET");
                });
    }

    @Test
    void deliveryTimeScoreIsDiscountedByTaskParticipation() {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getScoring().setDeliveryScore(0);
        ruleSet.getScoring().setGoodFruitScore(0);
        ruleSet.getScoring().setFreshnessScore(0);
        ruleSet.getScoring().setTimeScore(60);
        ruleSet.getScoring().setTaskScoreCap(220);
        ruleSet.getScoring().setTimeScoreFullTaskScore(90);

        assertThat(deliverAtTerminalWithScore(0, 0, ruleSet).getTime()).isZero();
        assertThat(deliverAtTerminalWithScore(30, 0, ruleSet).getTime()).isEqualTo(19);
        assertThat(deliverAtTerminalWithScore(60, 0, ruleSet).getTime()).isEqualTo(39);
        assertThat(deliverAtTerminalWithScore(90, 0, ruleSet).getTime()).isEqualTo(59);
    }

    @Test
    void deliveryBaseScoreIsDiscountedByTaskParticipation() {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getScoring().setDeliveryScore(240);
        ruleSet.getScoring().setGoodFruitScore(0);
        ruleSet.getScoring().setFreshnessScore(0);
        ruleSet.getScoring().setTimeScore(0);
        ruleSet.getScoring().setTaskScoreCap(220);
        ruleSet.getScoring().setDeliveryScoreFullTaskScore(180);
        ruleSet.getScoring().setDeliveryScoreMinFactor(0.5D);

        assertThat(deliverAtTerminalWithScore(0, 0, ruleSet).getDelivery()).isEqualTo(120);
        assertThat(deliverAtTerminalWithScore(20, 0, ruleSet).getDelivery()).isEqualTo(146);
        assertThat(deliverAtTerminalWithScore(60, 0, ruleSet).getDelivery()).isEqualTo(200);
        assertThat(deliverAtTerminalWithScore(90, 0, ruleSet).getDelivery()).isEqualTo(240);
    }

    @Test
    void deliveryAddsTaskAndBountyMilestoneBonuses() {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getScoring().setDeliveryScore(0);
        ruleSet.getScoring().setGoodFruitScore(0);
        ruleSet.getScoring().setFreshnessScore(0);
        ruleSet.getScoring().setTimeScore(0);
        ruleSet.getScoring().setTaskScoreCap(180);
        ruleSet.getScoring().setBountyScoreCap(80);
        Map<String, Integer> taskMilestoneBonuses = new LinkedHashMap<>();
        taskMilestoneBonuses.put("60", 15);
        taskMilestoneBonuses.put("90", 20);
        taskMilestoneBonuses.put("110", 15);
        ruleSet.getScoring().setTaskMilestoneBonuses(taskMilestoneBonuses);
        ruleSet.getScoring().setBountyCompletionBonus(20);

        LycheeScoreDetail scoreDetail = deliverAtTerminalWithScore(110, 10, ruleSet);

        assertThat(scoreDetail.getTasks()).isEqualTo(160);
        assertThat(scoreDetail.getBounty()).isEqualTo(30);
        assertThat(scoreDetail.getTotal()).isEqualTo(190);
        assertThat(deliverAtTerminalWithScore(180, 0, ruleSet).getTasks()).isEqualTo(180);
    }

    @Test
    void deliverRequiresGateVerificationBeforeTerminalDelivery() {
        GameConfig config = defaultConfig();
        GameContext context = createContext(config, gateMap());
        context.putBean(ruleSetWithGateVerifyRound(2));
        keeper.init(context);

        appendMove(context, 1, 1001, "S14");
        appendMove(context, 1, 2002, "S14");
        keeper.beforeAction(context);
        keeper.action(context);
        context.getRequiredBean(GameRoundManager.class).nextRound();

        appendMove(context, 2, 1001, "S15");
        appendWait(context, 2, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(red.getCurrentNodeId()).isEqualTo("S14");
        assertThat(red.isDelivered()).isFalse();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "VERIFY_REQUIRED");
                });
        context.getRequiredBean(GameRoundManager.class).nextRound();

        appendVerifyGate(context, 3, 1001);
        appendWait(context, 3, 2002);
        keeper.beforeAction(context);
        keeper.action(context);
        assertThat(red.isVerified()).isFalse();
        assertThat(red.getState()).isEqualTo("VERIFYING");
        context.getRequiredBean(GameRoundManager.class).nextRound();

        appendWait(context, 4, 1001);
        appendWait(context, 4, 2002);
        keeper.beforeAction(context);
        keeper.action(context);
        assertThat(red.isVerified()).isTrue();
        assertThat(red.getState()).isEqualTo("IDLE");
        context.getRequiredBean(GameRoundManager.class).nextRound();

        appendMove(context, 5, 1001, "S15");
        appendWait(context, 5, 2002);
        keeper.beforeAction(context);
        keeper.action(context);
        context.getRequiredBean(GameRoundManager.class).nextRound();

        appendDeliver(context, 6, 1001);
        appendWait(context, 6, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        assertThat(red.isDelivered()).isTrue();
    }

    private GameContext createContext(GameConfig config, GameStartMap map) {
        GenericGameContext context = new GenericGameContext();
        context.putBean(config);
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

    private GameConfig defaultConfig() {
        GameConfig config = new GameConfig();
        RuntimeSettings runtimeSettings = new RuntimeSettings();
        runtimeSettings.setMaxTime(600);
        config.setRuntimeSettings(runtimeSettings);
        LycheeRuleConfig lycheeRuleConfig = new LycheeRuleConfig();
        config.setLychee(lycheeRuleConfig);
        return config;
    }

    private GameStartMap simpleMap(int distance) {
        GameStartMap map = new GameStartMap();
        map.setMaxX(3);
        map.setMaxY(1);
        map.setData("5,0,6");

        GameMapNode start = new GameMapNode();
        start.setNodeId("S01");
        start.setName("start");
        start.setX(0);
        start.setY(0);
        start.setStart(true);

        GameMapNode terminal = new GameMapNode();
        terminal.setNodeId("S02");
        terminal.setName("terminal");
        terminal.setX(2);
        terminal.setY(0);
        terminal.setTerminal(true);
        map.setNodes(java.util.Arrays.asList(start, terminal));

        GameMapEdge edge = new GameMapEdge();
        edge.setEdgeId("E01");
        edge.setFromNode("S01");
        edge.setToNode("S02");
        edge.setRouteType("ROAD");
        edge.setDistance(distance);
        edge.setBidirectional(true);
        map.setEdges(Collections.singletonList(edge));
        return map;
    }

    private GameStartMap waterMap(int distance) {
        GameStartMap map = simpleMap(distance);
        map.getEdges().get(0).setRouteType("WATER");
        return map;
    }

    private GameStartMap gameplayMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(5);
        map.setMaxY(1);
        map.setData("5,0,0,6,0");

        GameMapNode start = gameplayNode("N01", 0, false);
        start.setStart(true);
        GameMapNode resource = gameplayNode("N02", 1, false);
        GameMapNode gate = gameplayNode("N03", 2, false);
        gate.setNodeType("GATE");
        GameMapNode terminal = gameplayNode("N04", 3, true);
        GameMapNode obstacle = gameplayNode("N05", 4, false);
        map.setNodes(Arrays.asList(start, resource, gate, terminal, obstacle));

        map.setEdges(Arrays.asList(
                gameplayEdge("GE01", "N01", "N02"),
                gameplayEdge("GE02", "N02", "N03"),
                gameplayEdge("GE03", "N03", "N04"),
                gameplayEdge("GE04", "N02", "N05")));

        GameStartMap.GameplayConfig gameplay = new GameStartMap.GameplayConfig();
        GameStartMap.GameplayRoles roles = new GameStartMap.GameplayRoles();
        roles.setStartNodeId("N01");
        roles.setTerminalNodeIds(Collections.singletonList("N04"));
        roles.setGateNodeId("N03");
        roles.setSafeZoneNodeIds(Collections.singletonList("N04"));
        roles.setReverifyNodeId("N03");
        roles.setRushExcludedNodeIds(Collections.singletonList("N05"));
        gameplay.setRoles(roles);

        LycheeRuleSet.ResourceStock resourceStock = new LycheeRuleSet.ResourceStock();
        resourceStock.setNodeId("N02");
        resourceStock.setResourceType("ICE_BOX");
        resourceStock.setCount(2);
        resourceStock.setClaimRound(4);
        gameplay.getResources().add(resourceStock);

        LycheeRuleSet.ProcessNodeRule processNode = new LycheeRuleSet.ProcessNodeRule();
        processNode.setNodeId("N03");
        processNode.setProcessType("VERIFY");
        processNode.setProcessRound(5);
        processNode.setCanWindow(true);
        gameplay.getProcessNodes().add(processNode);

        gameplay.getTaskCandidates().put("T01", Collections.singletonList("N02"));
        gameplay.setObstacleCandidateNodeIds(Collections.singletonList("N05"));
        map.setGameplay(gameplay);
        return map;
    }

    private GameMapNode gameplayNode(String nodeId, int x, boolean terminal) {
        GameMapNode node = new GameMapNode();
        node.setNodeId(nodeId);
        node.setName(nodeId);
        node.setX(x);
        node.setY(0);
        node.setTerminal(terminal);
        return node;
    }

    private GameMapEdge gameplayEdge(String edgeId, String fromNode, String toNode) {
        GameMapEdge edge = new GameMapEdge();
        edge.setEdgeId(edgeId);
        edge.setFromNode(fromNode);
        edge.setToNode(toNode);
        edge.setRouteType("ROAD");
        edge.setDistance(1);
        edge.setBidirectional(true);
        return edge;
    }

    private LycheeRuleSet ruleSetWithLegacyMapBindings() {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        LycheeRuleSet.ResourceStock resource = new LycheeRuleSet.ResourceStock();
        resource.setNodeId("S99");
        resource.setResourceType("ICE_BOX");
        resource.setCount(1);
        ruleSet.getResources().add(resource);

        LycheeRuleSet.ProcessNodeRule processNode = new LycheeRuleSet.ProcessNodeRule();
        processNode.setNodeId("S98");
        processNode.setProcessType("VERIFY");
        processNode.setProcessRound(6);
        ruleSet.getProcessNodes().add(processNode);

        LycheeRuleSet.TaskTemplateRule normalTask = new LycheeRuleSet.TaskTemplateRule();
        normalTask.setTaskTemplateId("T01");
        normalTask.setCandidateNodeIds(Collections.singletonList("S97"));
        ruleSet.getTasks().getTemplates().add(normalTask);

        ruleSet.getObstacles().getTypes().add("ROCKFALL");
        ruleSet.getObstacles().setCandidateNodeIds(Collections.singletonList("S95"));
        ruleSet.getSafety().setSafeZoneNodeIds(Collections.singletonList("S94"));
        ruleSet.getSafety().setReverifyNodeId("S93");
        ruleSet.getRush().getTrigger().setGateNodeId("S92");
        ruleSet.getRush().getTrigger().setExcludedTriggerNodeIds(Collections.singletonList("S91"));
        return ruleSet;
    }

    private LycheeScoreDetail deliverAtTerminalWithScore(int taskScore, int bountyScore, LycheeRuleSet ruleSet) {
        GameContext context = createContext(defaultConfig(), simpleMap(1));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        red.setVerified(true);
        red.setTaskScore(taskScore);
        red.setBountyScore(bountyScore);

        appendDeliver(context, 1, 1001);
        appendWait(context, 1, 2002);
        keeper.beforeAction(context);
        keeper.action(context);

        assertThat(red.isDelivered()).isTrue();
        return red.getScoreDetail();
    }

    private LycheeRuleSet ruleSetWithGateVerifyRound(int gateVerifyRound) {
        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getProcess().setVerifyGateRound(gateVerifyRound);
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getRouteFreshnessLoss().put("WAITING", 0.2D);
        return ruleSet;
    }

    private GameStartMap gateMap() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(3);
        map.setMaxY(1);
        map.setData("5,0,6");

        GameMapNode start = new GameMapNode();
        start.setNodeId("S01");
        start.setName("start");
        start.setX(0);
        start.setY(0);
        start.setStart(true);

        GameMapNode gate = new GameMapNode();
        gate.setNodeId("S14");
        gate.setName("gate");
        gate.setX(1);
        gate.setY(0);
        gate.setNodeType("GATE");

        GameMapNode terminal = new GameMapNode();
        terminal.setNodeId("S15");
        terminal.setName("terminal");
        terminal.setX(2);
        terminal.setY(0);
        terminal.setTerminal(true);
        terminal.setNodeType("PALACE");
        map.setNodes(java.util.Arrays.asList(start, gate, terminal));

        GameMapEdge startToGate = new GameMapEdge();
        startToGate.setEdgeId("E01");
        startToGate.setFromNode("S01");
        startToGate.setToNode("S14");
        startToGate.setRouteType("ROAD");
        startToGate.setDistance(1);
        startToGate.setBidirectional(true);

        GameMapEdge gateToTerminal = new GameMapEdge();
        gateToTerminal.setEdgeId("E02");
        gateToTerminal.setFromNode("S14");
        gateToTerminal.setToNode("S15");
        gateToTerminal.setRouteType("ROAD");
        gateToTerminal.setDistance(1);
        gateToTerminal.setBidirectional(true);
        map.setEdges(java.util.Arrays.asList(startToGate, gateToTerminal));
        return map;
    }

    private void appendMove(GameContext context, int round, int playerId, String targetNodeId) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId(targetNodeId)
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }

    private void appendDeliver(GameContext context, int round, int playerId) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder().action(ActionType.DELIVER).build());
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }

    private void appendVerifyGate(GameContext context, int round, int playerId) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }

    private void appendWait(GameContext context, int round, int playerId) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }

    private void assertXlsxEdge(GameStartMap map, String edgeId, String fromNode, String toNode,
                                String routeType, int distance) {
        assertThat(map.getEdges()).anySatisfy(edge -> {
            assertThat(edge.getEdgeId()).isEqualTo(edgeId);
            assertThat(edge.getFromNode()).isEqualTo(fromNode);
            assertThat(edge.getToNode()).isEqualTo(toNode);
            assertThat(edge.getRouteType()).isEqualTo(routeType);
            assertThat(edge.getDistance()).isEqualTo(distance);
        });
    }
}
