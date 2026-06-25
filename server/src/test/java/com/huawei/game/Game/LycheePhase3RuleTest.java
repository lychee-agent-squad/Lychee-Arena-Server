package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;
import org.junit.jupiter.api.Test;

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

class LycheePhase3RuleTest {
    private final LycheeGameRoleKeeper keeper = new LycheeGameRoleKeeper();

    @Test
    void mainActionResolveOrderUsesPolicyInsteadOfFixedPlayerIdFirstMover() {
        GameConfig config = defaultConfig();
        config.setSeed(0L);
        GameContext context = createContext(config, phase3Map());
        keeper.init(context);
        ResolveOrderPolicy policy = LycheeGameRoleKeeper.resolveOrderPolicy(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        List<Integer> roundOneOrder = context.getRequiredBean(LycheeRoundEvents.class).getEvents()
                .stream()
                .filter(event -> "WAIT".equals(event.getType()))
                .map(event -> ((Number) event.getPayload().get("playerId")).intValue())
                .collect(Collectors.toList());

        nextRound(context);
        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        List<Integer> roundTwoOrder = context.getRequiredBean(LycheeRoundEvents.class).getEvents()
                .stream()
                .filter(event -> "WAIT".equals(event.getType()))
                .map(event -> ((Number) event.getPayload().get("playerId")).intValue())
                .collect(Collectors.toList());

        assertThat(roundOneOrder).containsExactlyElementsOf(
                policy.playerIdsInResolveOrder(context, Arrays.asList(1001, 2002),
                        ResolvePhase.MAIN_ACTION, 1));
        assertThat(roundTwoOrder).containsExactlyElementsOf(
                policy.playerIdsInResolveOrder(context, Arrays.asList(1001, 2002),
                        ResolvePhase.MAIN_ACTION, 2));
    }

    @Test
    void neutralSameRoundScanOrderIgnoresInputOrderAndPlayerIdMagnitude() {
        GameConfig config = defaultConfig();
        config.setSeed(0L);
        GameContext context = createContext(config, phase3Map());
        Map<Integer, GameActions> actionMap = new LinkedHashMap<>();
        actionMap.put(1001, orderedWaitAction(1001, 1));
        actionMap.put(2002, orderedWaitAction(2002, 1));

        ResolveOrderPolicy policy = LycheeGameRoleKeeper.resolveOrderPolicy(context);
        List<Integer> inputOrder = policy.playerIdsInResolveOrder(
                context, actionMap.keySet(), ResolvePhase.OBJECT_LOCK, 1, "OBJECT_LOCK");
        List<Integer> reversedInputOrder = policy.playerIdsInResolveOrder(
                context, Arrays.asList(2002, 1001), ResolvePhase.OBJECT_LOCK, 1, "OBJECT_LOCK");

        assertThat(inputOrder).containsExactlyInAnyOrder(1001, 2002);
        assertThat(inputOrder).containsExactlyElementsOf(reversedInputOrder);
    }

    @Test
    void claimResourceCompletesAfterReadBarAndIceBoxRestoresFreshness() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S03");
        red.setFreshness(80.0D);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S03")
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getResources()).doesNotContainKey("ICE_BOX");
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 3, 1001);
        appendWait(context, 3, 2002);
        playRound(context);
        assertThat(red.getResources()).containsEntry("ICE_BOX", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S03").getResourceStock())
                .containsEntry("ICE_BOX", 0);
        nextRound(context);

        appendMain(context, 4, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 4, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("ICE_BOX", 0);
        assertThat(red.getFreshness()).isGreaterThan(87.0D);
    }

    @Test
    void intelResourceConsumesInventoryAndRevealsTargetNode() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.ResourceEffect intel = new LycheeRuleSet.ResourceEffect();
        intel.setEffectType("REVEAL_NODE");
        ruleSet.getResourceEffects().put("INTEL", intel);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.getResources().put("INTEL", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("INTEL")
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("INTEL", 0);
        assertThat(red.getScoutedNodeIds()).contains("S10");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("RESOURCE_USE");
                    assertThat(event.getPayload()).containsEntry("effect", "REVEAL_NODE")
                            .containsEntry("targetNodeId", "S10");
                });
    }

    @Test
    void intelResourceRejectsRouteDistanceBeyondLimitWithoutConsumption() {
        GameStartMap map = phase3Map();
        map.getEdges().stream()
                .filter(edge -> "E06".equals(edge.getEdgeId()))
                .findFirst()
                .ifPresent(edge -> edge.setDistance(20));
        GameContext context = createContext(defaultConfig(), map);
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.ResourceEffect intel = new LycheeRuleSet.ResourceEffect();
        intel.setEffectType("REVEAL_NODE");
        ruleSet.getResourceEffects().put("INTEL", intel);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.getResources().put("INTEL", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("INTEL")
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("INTEL", 1);
        assertThat(red.getScoutedNodeIds()).doesNotContain("S10");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }

    @Test
    void scoutedNodeMarkerReducesEligibleProcessTimeAndConsumesAfterSuccess() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.ResourceEffect intel = new LycheeRuleSet.ResourceEffect();
        intel.setEffectType("REVEAL_NODE");
        ruleSet.getResourceEffects().put("INTEL", intel);
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 6, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S04");
        red.getResources().put("INTEL", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("INTEL")
                .targetNodeId("S04")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(red.getScoutedNodeIds()).contains("S04");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("SCOUT_MARKER_APPLY");
                    assertThat(event.getPayload()).containsEntry("targetNodeId", "S04")
                            .containsEntry("beforeRound", 6)
                            .containsEntry("afterRound", 3);
                });

        for (int round = 3; round <= 4; round++) {
            nextRound(context);
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
        }

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getScoutedNodeIds()).doesNotContain("S04");
        assertThat(red.getScoutMarkers()).doesNotContainKey("S04");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("SCOUT_MARKER_CONSUME");
                    assertThat(event.getPayload()).containsEntry("targetNodeId", "S04");
                });
    }

    @Test
    void arrivalFreshnessUsesCompletedEdgeRouteTypeInsteadOfDefaultMoveFallback() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRouteFreshnessLoss().put("DEFAULT_MOVE", 0.5D);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S03")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S03");
        assertThat(red.getRouteType()).isNull();
        assertThat(red.getFreshness()).isEqualTo(99.94D);
    }

    @Test
    void boatRightActiveUseIsRejectedAndDoesNotConsumeMarkerResource() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.ResourceEffect boatRight = new LycheeRuleSet.ResourceEffect();
        boatRight.setEffectType("DOCK_MARKER");
        ruleSet.getResourceEffects().put("BOAT_RIGHT", boatRight);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.getResources().put("BOAT_RIGHT", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("BOAT_RIGHT")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("BOAT_RIGHT", 1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "RESOURCE_NOT_USABLE");
                });
    }

    @Test
    void oneTickResourceClaimUsesConfiguredProcessPayloadBeforeCompletion() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getResources().stream()
                .filter(resource -> "S03".equals(resource.getNodeId()))
                .filter(resource -> "ICE_BOX".equals(resource.getResourceType()))
                .findFirst()
                .ifPresent(resource -> resource.setClaimRound(1));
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

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getResources()).containsEntry("ICE_BOX", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S03").getResourceStock())
                .containsEntry("ICE_BOX", 0);
    }

    @Test
    void horseResourceOverwritesAndRefreshesExistingHorseBuff() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.getResources().put("FAST_HORSE", 2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("FAST_HORSE")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getBuffs()).hasSize(1);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("FAST_HORSE")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("FAST_HORSE", 0);
        assertThat(red.getBuffs()).hasSize(1);
        assertThat(red.getBuffs().get(0).getType()).isEqualTo("FAST_HORSE");
        assertThat(red.getBuffs().get(0).getRemainingRound()).isEqualTo(12);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "HORSE_BUFF_CONFLICT"));
    }

    @Test
    void publicResourceProbeUsesSpecificNotEnoughError() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S03");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S03")
                .resourceType("SHORT_HORSE")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "RESOURCE_NOT_ENOUGH");
                });
    }

    @Test
    void heavyRainSlowsCurrentWaterTickAndHotWeatherIncreasesFreshnessLoss() {
        GameContext rainContext = createContext(defaultConfig(), phase3Map());
        rainContext.putBean(testRuleSet("HEAVY_RAIN"));
        keeper.init(rainContext);

        appendMain(rainContext, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S04")
                .build());
        appendWait(rainContext, 1, 2002);
        playRound(rainContext);
        LycheeTeamState rainRed = rainContext.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(rainRed.getCurrentEdgeCost()).isEqualTo(12);
        assertThat(rainRed.getEdgeProgressMs()).isEqualTo(740);

        GameContext hotContext = createContext(defaultConfig(), phase3Map());
        hotContext.putBean(testRuleSet("HOT"));
        keeper.init(hotContext);

        appendMain(hotContext, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        appendWait(hotContext, 1, 2002);
        playRound(hotContext);
        LycheeTeamState hotRed = hotContext.getRequiredBean(LycheeTeamState.class, 1001);
        assertThat(hotRed.getFreshness()).isEqualTo(99.91D);
    }

    @Test
    void weatherFreshnessMultiplierOnlyAppliesInsideWeatherRegion() {
        GameContext rainRoadContext = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet rainRuleSet = testRuleSet("HEAVY_RAIN");
        rainRuleSet.getWeatherEvents().get(0).setRegion("WATER");
        rainRoadContext.putBean(rainRuleSet);
        keeper.init(rainRoadContext);

        appendMain(rainRoadContext, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        appendWait(rainRoadContext, 1, 2002);
        playRound(rainRoadContext);

        assertThat(rainRoadContext.getRequiredBean(LycheeTeamState.class, 1001).getFreshness())
                .isEqualTo(99.94D);

        GameContext rainWaterContext = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet rainWaterRuleSet = testRuleSet("HEAVY_RAIN");
        rainWaterRuleSet.getWeatherEvents().get(0).setRegion("WATER");
        rainWaterContext.putBean(rainWaterRuleSet);
        keeper.init(rainWaterContext);

        appendMain(rainWaterContext, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S04")
                .build());
        appendWait(rainWaterContext, 1, 2002);
        playRound(rainWaterContext);

        assertThat(rainWaterContext.getRequiredBean(LycheeTeamState.class, 1001).getFreshness())
                .isEqualTo(99.95D);
    }

    @Test
    void weatherPolicyGeneratesSeededScheduleFromWindowsAndTemplates() {
        GameConfig config = defaultConfig();
        config.setSeed(7L);
        GameContext context = createContext(config, phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWeatherEvents().clear();
        LycheeRuleSet.WeatherRule hotTemplate = new LycheeRuleSet.WeatherRule();
        hotTemplate.setWeatherId("HOT_TEMPLATE");
        hotTemplate.setType("HOT");
        hotTemplate.setFreshnessMultiplier(1.5D);
        LycheeRuleSet.WeatherRule rainTemplate = new LycheeRuleSet.WeatherRule();
        rainTemplate.setWeatherId("RAIN_TEMPLATE");
        rainTemplate.setType("HEAVY_RAIN");
        rainTemplate.setFreshnessMultiplier(1.3D);
        rainTemplate.getRouteCostMultiplier().put("WATER", 1.35D);
        ruleSet.getWeatherEvents().add(hotTemplate);
        ruleSet.getWeatherEvents().add(rainTemplate);
        ruleSet.getWeatherPolicy().getPool().clear();
        ruleSet.getWeatherPolicy().getPool().add("HOT");
        ruleSet.getWeatherPolicy().getPool().add("HOT");
        ruleSet.getWeatherPolicy().getPool().add("HEAVY_RAIN");
        ruleSet.getWeatherPolicy().setAvoidConsecutiveSame(true);
        ruleSet.getWeatherPolicy().getWindows().clear();
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(1, 10, 10, 5));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(2, 20, 20, 5));
        context.putBean(ruleSet);

        keeper.init(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getWeatherEvents())
                .extracting(LycheeWeatherEvent::getStartRound)
                .containsExactly(10, 20);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getWeatherEvents())
                .extracting(LycheeWeatherEvent::getType)
                .containsExactly("HOT", "HOT");
    }

    @Test
    void weatherPolicyUsesFixedMatchCompositionForFourWindows() {
        for (long seed = 1L; seed <= 5L; seed++) {
            GameConfig config = defaultConfig();
            config.setSeed(seed);
            GameContext context = createContext(config, phase3Map());
            LycheeRuleSet ruleSet = testRuleSet("CLEAR");
            ruleSet.getWeatherEvents().clear();
            LycheeRuleSet.WeatherRule hotTemplate = new LycheeRuleSet.WeatherRule();
            hotTemplate.setWeatherId("HOT_TEMPLATE");
            hotTemplate.setType("HOT");
            LycheeRuleSet.WeatherRule rainTemplate = new LycheeRuleSet.WeatherRule();
            rainTemplate.setWeatherId("RAIN_TEMPLATE");
            rainTemplate.setType("HEAVY_RAIN");
            LycheeRuleSet.WeatherRule fogTemplate = new LycheeRuleSet.WeatherRule();
            fogTemplate.setWeatherId("FOG_TEMPLATE");
            fogTemplate.setType("MOUNTAIN_FOG");
            ruleSet.getWeatherEvents().addAll(Arrays.asList(hotTemplate, rainTemplate, fogTemplate));
            ruleSet.getWeatherPolicy().getPool().clear();
            ruleSet.getWeatherPolicy().getPool().addAll(Arrays.asList("HOT", "HOT", "HEAVY_RAIN", "MOUNTAIN_FOG"));
            ruleSet.getWeatherPolicy().getWindows().clear();
            ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(1, 10, 10, 5));
            ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(2, 20, 20, 5));
            ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(3, 30, 30, 5));
            ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(4, 40, 40, 5));
            context.putBean(ruleSet);

            keeper.init(context);

            assertThat(context.getRequiredBean(LycheeMatchState.class).getWeatherEvents())
                    .extracting(LycheeWeatherEvent::getType)
                    .containsExactlyInAnyOrder("HOT", "HOT", "HEAVY_RAIN", "MOUNTAIN_FOG");
        }
    }

    @Test
    void weatherPolicyRejectsOverlappingGeneratedEvents() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWeatherEvents().clear();
        LycheeRuleSet.WeatherRule hotTemplate = new LycheeRuleSet.WeatherRule();
        hotTemplate.setWeatherId("HOT_TEMPLATE");
        hotTemplate.setType("HOT");
        LycheeRuleSet.WeatherRule rainTemplate = new LycheeRuleSet.WeatherRule();
        rainTemplate.setWeatherId("RAIN_TEMPLATE");
        rainTemplate.setType("HEAVY_RAIN");
        ruleSet.getWeatherEvents().addAll(Arrays.asList(hotTemplate, rainTemplate));
        ruleSet.getWeatherPolicy().getPool().clear();
        ruleSet.getWeatherPolicy().getPool().addAll(Arrays.asList("HOT", "HEAVY_RAIN"));
        ruleSet.getWeatherPolicy().getWindows().clear();
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(1, 10, 10, 10));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(2, 15, 15, 10));
        context.putBean(ruleSet);

        assertThatThrownBy(() -> keeper.init(context))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("Weather events overlap");
    }

    @Test
    void sameSeedAndActionsProduceSameRuleSnapshot() {
        Map<String, Object> first = playDeterministicScenario(20260609L);
        Map<String, Object> second = playDeterministicScenario(20260609L);

        assertThat(second).isEqualTo(first);
    }

    @Test
    void guardBlocksEnemyMoveUntilBreakGuardClearsDefense() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S10");
        blue.setCurrentNodeId("S09");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S10")
                .extraGoodFruit(1)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);
        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }
        LycheeGuardState guard = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10").getGuard();
        assertThat(guard.getOwnerTeamId()).isEqualTo("RED");
        assertThat(guard.getDefense()).isEqualTo(4);

        appendWait(context, 5, 1001);
        appendMain(context, 5, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        playRound(context);
        assertThat(blue.getCurrentNodeId()).isEqualTo("S09");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVE_BLOCKED_BY_GUARD"));
        nextRound(context);

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        playRound(context);
        assertThat(guard.getDefense()).isEqualTo(0);
    }

    @Test
    void breakGuardRejectsRemoteTargetAndKeepsGuardUnchanged() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S01");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        playRound(context);

        assertThat(pass.getGuard().getDefense()).isEqualTo(4);
        assertThat(blue.getGoodFruit()).isEqualTo(100);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }

    @Test
    void breakGuardRejectsMissingEnemyGuardWithoutNoOpBreakEvent() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(blue.getGoodFruit()).isEqualTo(100);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_FOUND"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("GUARD_BREAK"));
    }

    @Test
    void badFruitBreakGuardUsesThreeAttackPerFruit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        blue.setBadFruit(2);
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 7, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .badFruit(2)
                .build());
        playRound(context);

        assertThat(pass.getGuard().getDefense()).isEqualTo(1);
        assertThat(blue.getBadFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("GUARD_BREAK");
                    assertThat(event.getPayload()).containsEntry("attackValue", 6)
                            .containsEntry("result", "PARTIAL");
                });
    }

    @Test
    void oneTickSetGuardFreezesCostAndDefenseBeforeCompletion() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        LycheeGuardState guard = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02").getGuard();
        assertThat(guard).isNotNull();
        assertThat(guard.getDefense()).isEqualTo(4);
        assertThat(red.getGoodFruit()).isEqualTo(99);
        assertThat(red.getFrozenGoodFruit()).isZero();
    }

    @Test
    void obstacleNodeSetGuardUsesObstacleCapAndZeroBaseCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setHasObstacle(true);
        node.setObstacleType("ROCKFALL");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(2)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        LycheeGuardState guard = node.getGuard();
        assertThat(guard).isNotNull();
        assertThat(guard.getDefense()).isEqualTo(5);
        assertThat(guard.getMaxDefense()).isEqualTo(5);
        assertThat(red.getGoodFruit()).isEqualTo(98);
    }

    @Test
    void setGuardRejectsExistingEffectiveGuardInsteadOfOverwriting() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S02");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 4, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S02")
                .extraGoodFruit(1)
                .build());
        playRound(context);

        assertThat(node.getGuard().getOwnerTeamId()).isEqualTo("RED");
        assertThat(node.getGuard().getDefense()).isEqualTo(4);
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "GUARD:S02"));
    }

    @Test
    void guardCompletedThisTickDoesNotBlockEnemyEnteringSameTick() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S01");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").getGuard()).isNotNull();
        assertThat(blue.getCurrentNodeId()).isEqualTo("S14");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVE_BLOCKED_BY_GUARD"));
    }

    @Test
    void freshnessThresholdCanBankruptFrozenSetGuardCost() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcess().setSetGuardRound(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");
        red.setGoodFruit(1);
        red.setFreshness(90.01D);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("COST_BANKRUPT");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").getGuard()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("COST_BANKRUPT");
                    assertThat(event.getPayload()).containsEntry("processType", "SET_GUARD");
                });
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").getGuard()).isNull();
    }

    @Test
    void blockedMovesCreateNormalBountyAndSuccessfulBreakClaimsReward() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(2);
        ruleSet.getBounty().setCooldownRound(5);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setTaskScore(20);
        red.setTotalScore(20);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S02");
        node.setGuard(LycheeGuardState.of("RED", 4, 6, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        assertThat(node.getGuardBlockCount()).isZero();
        nextRound(context);

        appendWait(context, 3, 1001);
        appendMain(context, 3, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S02")
                .goodFruit(2)
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        assertThat(blue.getBountyScore()).isZero();
        assertThat(blue.getResources()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM"));
    }

    @Test
    void repeatedKeyPassCombatCreatesKeyBountyAndClaimsScoreOnly() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setKeyPassCombatTriggerCount(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setTaskScore(20);
        red.setTotalScore(20);
        blue.setCurrentNodeId("S09");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 6, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        nextRound(context);

        for (int round = 2; round <= 5; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);
        LycheeBountyState bounty = context.getRequiredBean(LycheeMatchState.class).getBounties().get(0);
        assertThat(bounty.getBountyType()).isEqualTo("KEY_BOUNTY");
        assertThat(bounty.getTriggerReason()).isEqualTo("KEY_PASS_COMBAT");
        assertThat(bounty.getRewardResourceType()).isNull();
        nextRound(context);

        blue.setGoodFruit(100);
        for (int round = 7; round <= 10; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendWait(context, 11, 1001);
        appendMain(context, 11, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        playRound(context);

        assertThat(bounty.isCompleted()).isTrue();
        assertThat(blue.getBountyScore()).isEqualTo(18);
        assertThat(blue.getResources()).isEmpty();
    }

    @Test
    void bountyScoreOnlyAppliesWhenBreakerTrailsDefender() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.setTaskScore(5);
        red.setTotalScore(5);
        blue.setTaskScore(20);
        blue.setTotalScore(20);
        blue.setGoodFruit(100);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_TEST");
        bounty.setBountyType("KEY_BOUNTY");
        bounty.setNodeId("S10");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(15);
        bounty.setRewardResourceType("ICE_BOX");
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(bounty.isCompleted()).isTrue();
        assertThat(blue.getBountyScore()).isZero();
        assertThat(blue.getResources()).doesNotContainEntry("ICE_BOX", 1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM");
                    assertThat(event.getPayload()).containsEntry("scoreGranted", false);
                });
    }

    @Test
    void bountyTrailingCheckUsesUnfinishedComparableScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.setTotalScore(10);
        blue.setTaskScore(50);
        blue.setTotalScore(0);
        blue.setGoodFruit(100);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_PREVIEW_SCORE");
        bounty.setBountyType("KEY_BOUNTY");
        bounty.setNodeId("S10");
        bounty.setOwnerTeamId("RED");
        bounty.setRewardScore(15);
        context.getRequiredBean(LycheeMatchState.class).getBounties().add(bounty);

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .build());
        playRound(context);

        assertThat(bounty.isCompleted()).isTrue();
        assertThat(blue.getBountyScore()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BOUNTY_CLAIM");
                    assertThat(event.getPayload()).containsEntry("scoreGranted", false);
                });
    }

    @Test
    void activeGuardDefenseWeathersByConfiguredInterval() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getGuard().setWeatheringIntervalRound(2);
        ruleSet.getGuard().setWeatheringDefenseLoss(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 3, 7, 1));

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(node.getGuard().getDefense()).isEqualTo(3);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(node.getGuard().getDefense()).isEqualTo(3);
        nextRound(context);

        appendWait(context, 3, 1001);
        appendWait(context, 3, 2002);
        playRound(context);
        assertThat(node.getGuard().getDefense()).isEqualTo(2);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("GUARD_WEATHERING"));
    }

    @Test
    void keyPassHighDefenseDelaysOnlyFirstWeatheringToFortyFiveRounds() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getGuard().setWeatheringIntervalRound(30);
        ruleSet.getGuard().setWeatheringDefenseLoss(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 0));

        playWaitRounds(context, 1, 30);
        assertThat(node.getGuard().getDefense()).isEqualTo(4);

        playWaitRounds(context, 31, 45);
        assertThat(node.getGuard().getDefense()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("GUARD_WEATHERING"));
    }

    @Test
    void nonFullActiveGuardCreatesThirtySecondHoldBounty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getGuard().setWeatheringIntervalRound(30);
        ruleSet.getGuard().setWeatheringDefenseLoss(1);
        ruleSet.getBounty().setFullDefenseHoldRound(30);
        ruleSet.getBounty().setSameOwnerHoldRound(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 3, 7, 0));

        playWaitRounds(context, 1, 30);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("FULL_DEFENSE_HOLD"));
    }

    @Test
    void safeZoneRejectsForbiddenActionsFromRuleSet() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneForbiddenActions().add("SET_GUARD");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S15")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }

    @Test
    void safeZoneAllowedActionsRejectActionsOutsideWhitelist() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneAllowedActions().clear();
        ruleSet.getSafety().getSafeZoneAllowedActions().add("WAIT");
        ruleSet.getSafety().getSafeZoneAllowedActions().add("MOVE");
        ruleSet.getSafety().getSafeZoneForbiddenActions().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.getResources().put("ICE_BOX", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("ICE_BOX", 1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }

    @Test
    void safeZoneMoveMustTargetConfiguredReverifyNode() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        ruleSet.getSafety().getSafeZoneAllowedActions().clear();
        ruleSet.getSafety().getSafeZoneAllowedActions().add("DELIVER");
        ruleSet.getSafety().getSafeZoneAllowedActions().add("WAIT");
        ruleSet.getSafety().getSafeZoneAllowedActions().add("MOVE");
        ruleSet.getSafety().setReverifyNodeId("S10");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S15");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "SAFE_ZONE_FORBIDDEN"));
    }

    @Test
    void illegalActionsAfterFreeCountApplyConfiguredPenaltyToDeliveryScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setIllegalFreeCount(1);
        ruleSet.getPenalty().setIllegalPenaltyPerAction(3);
        ruleSet.getPenalty().setIllegalPenaltyCap(5);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        for (int round = 1; round <= 4; round++) {
            appendMain(context, round, 1001, RoleAction.builder()
                    .action(ActionType.MOVE)
                    .build());
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(red.getIllegalActionCount()).isEqualTo(4);
        assertThat(red.getPenaltyScore()).isEqualTo(5);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 5, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 5, 2002);
        playRound(context);

        assertThat(red.getScoreDetail().getPenalty()).isEqualTo(5);
        assertThat(red.getTotalScore()).isEqualTo(red.getScoreDetail().getTotal());
    }

    @Test
    void postDeliverForbiddenActionAppliesPenaltyAndUpdateScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        int deliveredScore = red.getTotalScore();
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SET_GUARD)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getPenaltyScore()).isEqualTo(7);
        assertThat(red.getScoreDetail().getPenalty()).isEqualTo(7);
        assertThat(red.getTotalScore()).isEqualTo(deliveredScore - 7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }

    @Test
    void roleKeeperDoesNotSetBattlefieldOverWhenBothTeamsDelivered() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        GameBattlefield battlefield = context.getRequiredBean(GameBattlefield.class);
        battlefield.setStatus(GameStatus.RUNNING);
        context.getRequiredBean(LycheeTeamState.class, 1001).setDelivered(true);
        context.getRequiredBean(LycheeTeamState.class, 2002).setDelivered(true);

        keeper.afterAction(context);

        assertThat(battlefield.getStatus()).isEqualTo(GameStatus.RUNNING);
    }

    @Test
    void postDeliverMoveActionAppliesPenaltyAndDoesNotMove() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        int deliveredScore = red.getTotalScore();
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S09")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(red.getPenaltyScore()).isEqualTo(7);
        assertThat(red.getScoreDetail().getPenalty()).isEqualTo(7);
        assertThat(red.getTotalScore()).isEqualTo(deliveredScore - 7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }

    @Test
    void postDeliverSquadActionAppliesPenaltyAndDoesNotDispatch() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getPenalty().setPostDeliverPenaltyPerAction(7);
        ruleSet.getPenalty().setPostDeliverPenaltyCap(10);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        red.setVerified(true);
        int squadBefore = red.getSquadAvailable();

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.DELIVER).build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S03")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getSquadAvailable()).isEqualTo(squadBefore);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).isEmpty();
        assertThat(red.getPenaltyScore()).isEqualTo(7);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("SQUAD_DISPATCH"));
    }

    @Test
    void missingActionsWarnAndRetireByConfiguredRounds() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRetirement().setWarningAfterMissingRounds(2);
        ruleSet.getRetirement().setRetireAfterMissingRounds(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        matchState.getNodes().get("S10").setGuard(LycheeGuardState.of("RED", 4, 7, 1));
        LycheeSquadOrder squadOrder = new LycheeSquadOrder();
        squadOrder.setOrderId("SQ_RETIRE");
        squadOrder.setPlayerId(1001);
        squadOrder.setTeamId("RED");
        squadOrder.setActionType(ActionType.SQUAD_SCOUT.name());
        squadOrder.setTargetNodeId("S10");
        squadOrder.setCompleteRound(99);
        matchState.getSquadOrders().add(squadOrder);
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId("C_RETIRE");
        contest.setContestType("PASS");
        contest.setTargetNodeId("S10");
        contest.setRedPlayerId(1001);
        contest.setBluePlayerId(2002);
        contest.setDeadlineRound(99);
        matchState.getActiveContests().add(contest);

        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(1);
        nextRound(context);

        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(2);
        assertThat(red.isRetired()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("DISCONNECT_WARNING"));
        nextRound(context);

        appendWait(context, 3, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(3);
        assertThat(red.isRetired()).isTrue();
        assertThat(red.isOnline()).isFalse();
        assertThat(red.getState()).isEqualTo("RETIRED");
        assertThat(matchState.getSquadOrders()).isEmpty();
        assertThat(matchState.getNodes().get("S10").getGuard().getDefense()).isZero();
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("PLAYER_RETIRED"));
    }

    @Test
    void retirementDuringResourceContestAwardsWindowRightToRemainingTeam() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRetirement().setWarningAfterMissingRounds(1);
        ruleSet.getRetirement().setRetireAfterMissingRounds(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        matchState.getNodes().get("S07").getResourceStock().put("FAST_HORSE", 1);

        LycheeContestState contest = new LycheeContestState();
        contest.setContestId("C_RESOURCE_RETIRE");
        contest.setContestType("RESOURCE");
        contest.setTargetNodeId("S07");
        contest.setResourceType("FAST_HORSE");
        contest.setRedPlayerId(1001);
        contest.setBluePlayerId(2002);
        contest.setDeadlineRound(99);
        matchState.getActiveContests().add(contest);

        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isRetired()).isTrue();
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(blue.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(blue.getProcessTargetNodeId()).isEqualTo("S07");
        assertThat(blue.getProcessResourceType()).isEqualTo("FAST_HORSE");
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(matchState.getNodes().get("S07").getResourceStock()).containsEntry("FAST_HORSE", 1);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(blue.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(matchState.getNodes().get("S07").getResourceStock()).containsEntry("FAST_HORSE", 0);
    }

    @Test
    void serverGeneratedWaitCountsAsMissingActionButClientWaitDoesNot() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRetirement().setWarningAfterMissingRounds(2);
        ruleSet.getRetirement().setRetireAfterMissingRounds(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        GameActions serverWait = new GameActions();
        serverWait.setRound(1);
        serverWait.setPlayerId(1001);
        serverWait.setServerGeneratedMissingAction(true);
        serverWait.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        context.getRequiredBean(GameRoundManager.class).appendActions(serverWait);
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isEqualTo(1);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getMissingActionRounds()).isZero();
        assertThat(red.isRetired()).isFalse();
    }

    @Test
    void rushSpeedConsumesGoodFruitAndPreventsSecondRushTactic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_SPEED)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isEqualTo(98);
        assertThat(red.getBuffs()).anySatisfy(buff -> {
            assertThat(buff.getType()).isEqualTo("RUSH_SPEED");
            assertThat(buff.getRemainingRound()).isEqualTo(15);
            assertThat(buff.getMoveMultiplier()).isEqualTo(0.7D);
            assertThat(buff.getFreshnessMultiplier()).isEqualTo(1.25D);
        });
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }

    @Test
    void rushPhasePersistsAfterTriggerWithoutTaskRefreshCompatibility() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(100);
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(0);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getTemplates().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .isEmpty();
        nextRound(context);

        red.setCurrentNodeId("S01");
        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("RUSH_TACTIC_USE"));
    }

    @Test
    void rushPhaseTriggersByTheoreticalRemainingDeliveryRound() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(100);
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(0);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("RUSH_START"));
    }

    @Test
    void rushGateRangeUsesRouteDistanceInsteadOfNodeCoordinateDistance() {
        GameContext context = createContext(defaultConfig(), nearCoordinateLongRouteGateMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(10);
        ruleSet.getRush().getTrigger().setForceRound(50);
        ruleSet.getRush().getTrigger().setGateNodeId("S14");
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(1);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(0);
        ruleSet.getResources().clear();
        context.putBean(ruleSet);
        keeper.init(context);

        assertThat(LycheeGameRoleKeeper.isRushPhase(context, 10)).isFalse();
    }

    @Test
    void taskRefreshUsesRouteBucketsSoThreeMainRoutesAllReceiveTasks() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(9);
        ruleSet.getTasks().setMaxInstances(9);
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        ruleSet.getTasks().getRouteTaskBuckets().put("WATER", Arrays.asList("S04", "S05"));
        ruleSet.getTasks().getRouteTaskBuckets().put("MOUNTAIN", Arrays.asList("S06", "S08"));
        LycheeRuleSet.TaskRefreshRule refresh = taskRefresh(1, 3, 240);
        refresh.getRouteBuckets().addAll(Arrays.asList("ROAD", "WATER", "MOUNTAIN"));
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().add(taskTemplate("TR", "PASS_NODE",
                Arrays.asList("S03", "S07"), 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TW", "CLAIM_TASK",
                Arrays.asList("S04", "S05"), 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TM", "PASS_NODE",
                Arrays.asList("S06", "S08"), 6, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        List<LycheeTaskState> tasks = context.getRequiredBean(LycheeMatchState.class).getTasks();
        assertThat(tasks).hasSize(3);
        assertThat(tasks).extracting(LycheeTaskState::getRouteBucket)
                .containsExactly("ROAD", "WATER", "MOUNTAIN");
        assertThat(tasks).extracting(LycheeTaskState::getNodeId)
                .contains("S03", "S04", "S06");
    }

    @Test
    void rushRemainingDeliveryTriggerStillWaitsForMinRound() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(390);
        ruleSet.getRush().getTrigger().setForceRound(450);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(100);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }

    @Test
    void squadActionsRemainAllowedAfterMinRoundUntilRushStarts() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(2);
        ruleSet.getRush().getTrigger().setForceRound(100);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(0);
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).hasSize(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }

    @Test
    void normalTaskRefreshUsesCurrentDefaultTaskTemplates() {
        GameContext context = createContext(defaultConfig(), taskScheduleMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(10);
        ruleSet.getTasks().setMaxInstances(10);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule normalRefresh = new LycheeRuleSet.TaskRefreshRule();
        normalRefresh.setRound(1);
        normalRefresh.setCount(6);
        normalRefresh.setExpireRound(60);
        ruleSet.getTasks().getRefreshes().add(normalRefresh);
        ruleSet.getTasks().getTemplates().clear();
        addDefaultTaskScheduleTemplates(ruleSet);
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .extracting(LycheeTaskState::getTaskTemplateId)
                .doesNotContain("T09");
    }

    @Test
    void taskRefreshRunsAfterActionsSoNewTaskCannotBeClaimedInSameRound() {
        GameContext context = createContext(defaultConfig(), taskScheduleMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getRefreshes().add(taskRefresh(1, 1, 60));
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T02", "STATION_PROCESS", "S09", 3, 20));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S03");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId("T_001")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .extracting(LycheeTaskState::getTaskId)
                .containsExactly("T_001");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TASK_NOT_FOUND"));
        nextRound(context);
        red.setCurrentNodeId("S09");

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId("T_001")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(red.getProcessTaskId()).isEqualTo("T_001");
    }

    @Test
    void taskExpiresAtExpireRoundBeforeCurrentRoundActions() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 1, 20);
        ruleSet.getTasks().getTemplates().add(template);
        ruleSet.getTasks().getRefreshes().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_EXPIRE_BOUNDARY", "S07", 1, 2);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(task.isActive()).isFalse();
        assertThat(task.isFailed()).isFalse();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_EXPIRE");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("reason", "EXPIRED");
                });
    }

    @Test
    void taskRefreshActiveCapIgnoresContestProtectionAndDrawCooldownTasks() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(10);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getRefreshes().add(taskRefresh(1, 1, 60));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S09", 1, 20);
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTaskState contestTask = addTask(context, template, "TASK_CONTESTING", "S07", 1, 50);
        LycheeTaskState protectedTask = addTask(context, template, "TASK_PROTECTED_SLOT", "S07", 1, 50);
        LycheeTaskState cooldownTask = addTask(context, template, "TASK_COOLDOWN_SLOT", "S07", 1, 50);
        protectedTask.setProtectionPlayerId(1001);
        LycheeContestState contest = activeContest("C_TASK", "TASK", "S07");
        contest.setTaskId(contestTask.getTaskId());
        contest.setDeadlineRound(10);
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(contest);
        context.getRequiredBean(LycheeMatchState.class).getWindowDrawSuppressUntilRound()
                .put("TASK:S07:null:" + cooldownTask.getTaskId() + ":RED=1001:BLUE=2002", 10);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .extracting(LycheeTaskState::getTaskId)
                .contains("T_001");
    }

    @Test
    void taskRefreshFairnessUsesInEdgePhysicalPosition() {
        GameContext context = createContext(defaultConfig(), edgeFairnessTaskMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().setMinTheoreticalArrivalRound(10);
        ruleSet.getTasks().setMaxTheoreticalArrivalDiffRound(0);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getRefreshes().add(taskRefresh(1, 1, 60));
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_STATION", "STATION_PROCESS", "S02", 1, 20));
        ruleSet.getResources().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S01");
        red.setNextNodeId("S02");
        red.setRouteEdgeId("E01");
        red.setEdgeTotalMs(20000);
        red.setEdgeProgressMs(15000);
        red.setState("WAITING");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).isEmpty();
    }

    @Test
    void t04RefreshRequiresExistingObstacleAndChecksAdjacentStartPositions() {
        GameContext context = createContext(defaultConfig(), taskScheduleMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getRefreshes().add(taskRefresh(1, 1, 60));
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T04", "CLEAR_OBSTACLE", "S04", 1, 20));
        ruleSet.getObstacles().getCandidateNodeIds().clear();
        ruleSet.getObstacles().getCandidateNodeIds().add("S04");
        ruleSet.getObstacles().getTypes().add("ROCKFALL");
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S03");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).isEmpty();

        nextRound(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S01");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S01");
        context.getRequiredBean(LycheeMatchState.class).getNodes().get("S04").setHasObstacle(false);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getRefreshes().add(taskRefresh(2, 1, 60));

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).isEmpty();
    }

    @Test
    void rushMaxTacticsPerTeamAllowsConfiguredSecondTactic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getRush().setMaxTacticsPerTeam(2);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.RUSH_PROTECT)
                .build());
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getRushTacticUsedCount()).isEqualTo(2);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_TYPE"));
    }

    @Test
    void breakOrderReducesNextVerifyGateRoundFromRuleSet() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");
        red.setBadFruit(2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getBadFruit()).isZero();
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND");
                    assertThat(event.getPayload()).containsEntry("costType", "BAD_FRUIT");
                });
    }

    @Test
    void breakOrderUsesBadFruitFallbackWhenGoodFruitIsNotEnough() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        red.setGoodFruit(0);
        red.setBadFruit(2);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 3, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isZero();
        assertThat(target.getGuard().getDefense()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND");
                    assertThat(event.getPayload()).containsEntry("costType", "BAD_FRUIT");
                });
    }

    @Test
    void breakOrderBoundOnVerifyGateConsumesTacticImmediately() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(red.getGoodFruit()).isEqualTo(99);
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND");
                    assertThat(event.getPayload()).containsEntry("bindAction", "VERIFY_GATE")
                            .containsEntry("costType", "GOOD_FRUIT");
                });
    }

    @Test
    void breakOrderAddsConfiguredAttackBonusToNextBreakGuard() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 5, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(1)
                .rushTactic("BREAK_ORDER")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(target.getGuard().getDefense()).isEqualTo(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("breakOrderAttackBonus", 3));
    }

    @Test
    void breakOrderCannotBindWindowCard() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contest.getContestId())
                .card("BING_ZHENG")
                .rushTactic("BREAK_ORDER")
                .build());
        appendWindow(context, 2, 2002, contest.getContestId(), "QIANG_XING");
        playRound(context);

        assertThat(red.isBreakOrderReady()).isFalse();
        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(contest.getRedPoint()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND"))
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RUSH_TACTIC_INVALID_BINDING"));
    }

    @Test
    void configuredTaskRefreshCanBeClaimedForTaskScore() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(1);
        refresh.setCount(1);
        refresh.setExpireRound(10);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        LycheeRuleSet.TaskTemplateRule template = new LycheeRuleSet.TaskTemplateRule();
        template.setTaskTemplateId("T_TEST");
        template.setName("抵驿催运");
        template.getCandidateNodeIds().add("S07");
        template.setProcessType("STATION_PROCESS");
        template.setProcessRound(2);
        template.setScore(15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        LycheeTaskState task = context.getRequiredBean(LycheeMatchState.class).getTasks().get(0);
        assertThat(task.isActive()).isTrue();
        assertThat(task.getNodeId()).isEqualTo("S07");
        red.setCurrentNodeId("S07");
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        nextRound(context);

        appendWait(context, 3, 1001);
        appendWait(context, 3, 2002);
        playRound(context);

        assertThat(task.isActive()).isFalse();
        assertThat(task.isCompleted()).isTrue();
        assertThat(task.getOwnerPlayerId()).isEqualTo(1001);
        assertThat(red.getTaskScore()).isEqualTo(15);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("TASK_COMPLETE"));
    }

    @Test
    void taskRefreshSkipsNodesOccupiedByEitherTeam() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(1);
        refresh.setCount(1);
        refresh.setExpireRound(10);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_FAIR", "STATION_PROCESS", "S07", 2, 15);
        template.getCandidateNodeIds().add("S09");
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S07");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S07");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).hasSize(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks().get(0).getNodeId()).isEqualTo("S09");
    }

    @Test
    void taskRefreshAvoidsDuplicateTargetWithinSameBatch() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(2);
        ruleSet.getTasks().setMaxInstances(2);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(1);
        refresh.setCount(2);
        refresh.setExpireRound(10);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_FAIR_1", "STATION_PROCESS", "S07", 2, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_FAIR_2", "STATION_PROCESS", "S07", 2, 15));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).hasSize(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks().get(0).getNodeId()).isEqualTo("S07");
    }

    @Test
    void taskRefreshSkipsTargetsTooCloseByConfiguredTheoreticalArrivalTime() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().setMinTheoreticalArrivalRound(3);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(1);
        refresh.setCount(1);
        refresh.setExpireRound(10);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DISTANCE", "STATION_PROCESS", "S02", 2, 15);
        template.getCandidateNodeIds().add("S07");
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).hasSize(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks().get(0).getNodeId()).isEqualTo("S07");
    }

    @Test
    void taskRefreshSkipsTargetsWithConfiguredArrivalTimeDiff() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().setMaxTheoreticalArrivalDiffRound(2);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(1);
        refresh.setCount(1);
        refresh.setExpireRound(10);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DIFF", "STATION_PROCESS", "S09", 2, 15);
        template.getCandidateNodeIds().add("S03");
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S07");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).hasSize(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks().get(0).getNodeId()).isEqualTo("S03");
    }

    @Test
    void taskRefreshSkipsTargetsThatCannotFinishBeforeExpire() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().setMinTheoreticalArrivalRound(0);
        ruleSet.getTasks().setMaxTheoreticalArrivalDiffRound(0);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(1);
        refresh.setCount(1);
        refresh.setExpireRound(5);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_EXPIRE", "STATION_PROCESS", "S07", 4, 15));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).isEmpty();
    }

    @Test
    void freshnessCheckTaskRequiresConfiguredFreshness() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_FRESH", "FRESHNESS_CHECK", "S07", 2, 15);
        template.setRequiredFreshness(90.0D);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S07");
        red.setFreshness(80.0D);
        LycheeTaskState task = addTask(context, template, "TASK_FRESH", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(task.isActive()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TASK_REQUIREMENT_NOT_MET"));
    }

    @Test
    void permitProcessTaskConsumesConfiguredPermitResource() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_PERMIT", "PERMIT_PROCESS", "S07", 2, 15);
        template.getRequiredResourceTypes().add("OFFICIAL_PERMIT");
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S07");
        red.getResources().put("OFFICIAL_PERMIT", 1);
        LycheeTaskState task = addTask(context, template, "TASK_PERMIT", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("OFFICIAL_PERMIT", 0);
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(task.isCompleted()).isTrue();
        assertThat(red.getTaskScore()).isEqualTo(15);
    }

    @Test
    void clearObstacleTaskClearsObstacleWhenCompleted() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_CLEAR", "CLEAR_OBSTACLE", "S10", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S10");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");
        LycheeTaskState task = addTask(context, template, "TASK_CLEAR", "S10", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isTrue();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(task.isCompleted()).isTrue();
        assertThat(target.isHasObstacle()).isFalse();
        assertThat(target.getObstacleType()).isNull();
    }

    @Test
    void clearObstacleTaskFailsWhenObstacleIsClearedOutsideTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(1);
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_CLEAR", "CLEAR_OBSTACLE", "S10", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S10");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");
        LycheeTaskState task = addTask(context, template, "TASK_CLEAR", "S10", 1, 20);

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(task.isActive()).isFalse();
        assertThat(task.isFailed()).isTrue();
        assertThat(task.isCompleted()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_TARGET_LOST");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("reason", "OBSTACLE_CLEARED");
                });
    }

    @Test
    void breakOrderBoundGateWindowDrawDoesNotConsumeTacticOrFruit() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        red.setBadFruit(2);
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getRushTacticUsedCount()).isZero();
        assertThat(red.getGoodFruit()).isEqualTo(100);
        assertThat(red.getBadFruit()).isEqualTo(2);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("BREAK_ORDER_BIND"));
    }

    @Test
    void breakOrderBoundGateWindowWinConsumesAndReducesVerifyRound() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        red.setBadFruit(2);
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .rushTactic("BREAK_ORDER")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getRushTacticUsedCount()).isEqualTo(1);
        assertThat(red.getBadFruit()).isZero();
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("bindAction", "VERIFY_GATE")
                        .containsEntry("costType", "BAD_FRUIT"));
    }

    @Test
    void rushTriggerDoesNotChangeDeliveredTeamScoreDetail() {
        GameContext context = createContext(defaultConfig(), taskScheduleMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(2);
        ruleSet.getRush().getTrigger().setForceRound(2);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(0);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getTemplates().clear();
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.setVerified(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.DELIVER)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        int totalBeforeRush = red.getTotalScore();
        assertThat(red.getScoreDetail().getTasks()).isZero();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getTaskScore()).isZero();
        assertThat(red.getScoreDetail().getTasks()).isZero();
        assertThat(red.getTotalScore()).isEqualTo(totalBeforeRush);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("POST_DELIVER_PENALTY"));
    }

    @Test
    void deliveryFreshnessTaskCompletesDuringDeliverWhenFreshnessMeetsRequirement() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DELIVER_FRESH", "DELIVER_FRESHNESS_CHECK", "S15", 0, 20);
        template.setRequiredFreshness(80.0D);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.setVerified(true);
        red.setFreshness(85.0D);
        LycheeTaskState task = addTask(context, template, "TASK_DELIVER_FRESH", "S15", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.DELIVER)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isDelivered()).isTrue();
        assertThat(task.isCompleted()).isTrue();
        assertThat(red.getTaskScore()).isEqualTo(20);
        assertThat(red.getScoreDetail().getTasks()).isEqualTo(20);
    }

    @Test
    void deliveryScoreCapsTaskAndBountySeparately() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getScoring().setTaskScoreCap(80);
        ruleSet.getScoring().setBountyScoreCap(40);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.setVerified(true);
        red.setTaskScore(120);
        red.setBountyScore(70);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.DELIVER)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.isDelivered()).isTrue();
        assertThat(red.getScoreDetail().getTasks()).isEqualTo(80);
        assertThat(red.getScoreDetail().getBounty()).isEqualTo(60);
    }

    @Test
    void squadReinforceLandsAfterDelayAndDoesNotBlockMainAction() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSquad().setDelayMinRound(3);
        ruleSet.getSquad().setDelayDivisor(3);
        ruleSet.getSquad().setDelayMaxRound(15);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 2, 7, 1));

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.SQUAD_REINFORCE)
                .targetNodeId("S10")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);
        assertThat(red.getSquadAvailable()).isEqualTo(6);
        assertThat(red.getSquadInFlight()).isEqualTo(2);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(target.getGuard().getDefense()).isEqualTo(2);
        nextRound(context);

        for (int round = 2; round <= 3; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            assertThat(target.getGuard().getDefense()).isEqualTo(2);
            nextRound(context);
        }

        appendWait(context, 4, 1001);
        appendWait(context, 4, 2002);
        playRound(context);

        assertThat(target.getGuard().getDefense()).isEqualTo(4);
        assertThat(red.getSquadInFlight()).isEqualTo(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("SQUAD_REINFORCE"));
    }

    @Test
    void multipleMainActionsConflictAndFallBackToWait() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S01")
                .resourceType("ICE_BOX")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S01");
        assertThat(red.getState()).isEqualTo("WAITING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_CONFLICT"));
    }

    @Test
    void multipleSquadActionsConflictAndDoNotSpendManpower() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.SQUAD_REINFORCE)
                .targetNodeId("S10")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.SQUAD_WEAKEN)
                .targetNodeId("S10")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);

        assertThat(red.getSquadAvailable()).isEqualTo(8);
        assertThat(red.getSquadInFlight()).isEqualTo(0);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_CONFLICT"));
    }

    @Test
    void obstacleBlocksMoveUntilSquadClearLands() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSquad().setDelayMinRound(3);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S09");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isTrue();
        assertThat(red.getSquadAvailable()).isEqualTo(6);
        nextRound(context);

        for (int round = 3; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            assertThat(target.isHasObstacle()).isTrue();
            nextRound(context);
        }

        appendWait(context, 5, 1001);
        appendWait(context, 5, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isFalse();
        nextRound(context);

        appendMain(context, 6, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 6, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
    }

    @Test
    void mainClearUsesConfiguredFrozenCostAndReadBar() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        red.setGoodFruit(3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(red.getCurrentProcessType()).isEqualTo("CLEAR_OBSTACLE");
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isEqualTo(1);
        assertThat(red.getGoodFruit()).isEqualTo(3);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(red.getGoodFruit()).isEqualTo(2);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("OBSTACLE_CLEAR");
                    assertThat(event.getPayload()).containsEntry("action", ActionType.CLEAR.name());
                });
    }

    @Test
    void mainClearCanBankruptWhenFreshnessConsumesFrozenCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        red.setGoodFruit(1);
        red.setFreshness(90.01D);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("COST_BANKRUPT");
        assertThat(red.getGoodFruit()).isZero();
        assertThat(red.getBadFruit()).isEqualTo(1);
        assertThat(red.getFrozenGoodFruit()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("COST_BANKRUPT");
                    assertThat(event.getPayload()).containsEntry("processType", "CLEAR_OBSTACLE");
                });
    }

    @Test
    void squadActionUsesConfiguredEffectTypeInsteadOfActionName() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSquad().setDelayMinRound(1);
        ruleSet.getSquad().setDelayDivisor(99);
        ruleSet.getSquad().getTactics().get("SQUAD_CLEAR").setEffectType("SCOUT");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(context.getRequiredBean(LycheeTeamState.class, 1001).getScoutedNodeIds()).contains("S10");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("SQUAD_SCOUT"));
    }

    @Test
    void mainClearActionUsesObstacleClearActionsFromRuleSet() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("OBSTACLE_CLEAR"));
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
    }

    @Test
    void obstacleContestWinnerClearsObstacleWithoutSubmitOrderBias() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(3);
        ruleSet.getObstacles().setMainClearGoodFruitCost(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S09");
        blue.setCurrentNodeId("S09");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("OBSTACLE");
        assertThat(target.isHasObstacle()).isTrue();
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("CLEAR_OBSTACLE");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S10");
        assertThat(target.isHasObstacle()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("OBSTACLE_CONTEST_WIN"));
        playWaitRounds(context, 5, 7);
        assertThat(target.isHasObstacle()).isFalse();
    }

    @Test
    void initSeedsConfiguredObstacleCandidatesWithDeterministicTypes() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getCandidateNodeIds().add("S10");
        ruleSet.getObstacles().getTypes().add("ROCKFALL");
        context.putBean(ruleSet);

        keeper.init(context);

        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        assertThat(node.isHasObstacle()).isTrue();
        assertThat(node.getObstacleType()).isEqualTo("ROCKFALL");
    }

    @Test
    void nonCleanerPaysResidualTaxWhenUsingRecentlyClearedObstacleNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(0);
        ruleSet.getObstacles().setResidualPassTaxRound(6);
        ruleSet.getObstacles().setResidualPassTaxDurationRound(30);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S09");
        blue.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(target.isHasObstacle()).isFalse();
        assertThat(target.getResidualPassTaxOwnerPlayerId()).isEqualTo(1001);
        assertThat(target.getResidualPassTaxUntilRound()).isEqualTo(32);
        nextRound(context);

        appendWait(context, 3, 1001);
        appendMain(context, 3, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(blue.getNextNodeId()).isEqualTo("S10");
        assertThat(blue.getEdgeTotalMs()).isEqualTo(7000);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("OBSTACLE_RESIDUAL_TAX");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("clearedByPlayerId", 1001)
                            .containsEntry("extraRound", 6);
                });
    }

    @Test
    void cleanerDoesNotPayResidualTaxForOwnClearedObstacleNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        ruleSet.getObstacles().setMainClearRound(2);
        ruleSet.getObstacles().setMainClearGoodFruitCost(0);
        ruleSet.getObstacles().setResidualPassTaxRound(6);
        ruleSet.getObstacles().setResidualPassTaxDurationRound(30);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(target.isHasObstacle()).isFalse();
        nextRound(context);

        appendMain(context, 3, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        appendWait(context, 3, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("playerId", 1001)
                        .containsEntry("extraRound", 6));
    }

    @Test
    void forcedPassContestWinnerStartsTaxAndGetsOneMoveThroughGuard() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.getResources().put("FAST_HORSE", 3);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("PASS");
        assertThat(blue.getState()).isEqualTo("CONTESTING");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "QIANG_XING");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(blue.getState()).isEqualTo("FORCED_PASSING");
        blue.setProcessRemainingRound(1);

        appendWait(context, 5, 1001);
        appendWait(context, 5, 2002);
        playRound(context);
        assertThat(blue.getCurrentNodeId()).isEqualTo("S10");
        assertThat(blue.getForcedPassReadyNodeId()).isNull();
        nextRound(context);

        appendWait(context, 6, 1001);
        appendMain(context, 6, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "FORCED_PASS_REPEAT"));
    }

    @Test
    void forcedPassContestTaxUsesHigherObstacleTaxWhenGuardAlsoPresent() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(28, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        red.getResources().put("FAST_HORSE", 3);
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("RED", 1, 7, 1));
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "QIANG_XING");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("BLUE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("PASS_CONTEST_WIN");
                    assertThat(event.getPayload()).containsEntry("timeTax", 28)
                            .containsEntry("blockType", "OBSTACLE");
                });
    }

    @Test
    void forcedPassRejectsAnySecondForcedPassBeforeLeavingNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S10");
        blue.setLastForcedPassNodeId("S10");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S09");
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S09")
                .build());
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "FORCED_PASS_REPEAT"));
    }

    @Test
    void forcedPassAgainstObstaclePaysTaxWithoutClearingObstacle() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getForcedPass().getTaxByNodeType().put("OBSTACLE", tax(8, 28));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("PASS_CROWD");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("FORCED_PASS");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S10");
        assertThat(red.getProcessTotalRound()).isGreaterThan(8);
        assertThat(red.getProcessRemainingRound()).isEqualTo(red.getProcessTotalRound() - 1);
        assertThat(target.isHasObstacle()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("FORCED_PASS_START");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("targetNodeId", "S10")
                            .containsEntry("timeTax", 8);
                })
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("OBSTACLE_CLEAR"));
        red.setProcessRemainingRound(1);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);
        assertThat(red.getCurrentNodeId()).isEqualTo("S10");
        assertThat(red.getForcedPassReadyNodeId()).isNull();
        assertThat(target.isHasObstacle()).isTrue();
    }

    @Test
    void breakGuardRejectsDistantTargetInCurrentRules() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S01");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setGuard(LycheeGuardState.of("BLUE", 3, 7, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.BREAK_GUARD)
                .targetNodeId("S10")
                .goodFruit(2)
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(target.getGuard().getDefense()).isEqualTo(3);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TARGET_NOT_REACHABLE"));
    }

    @Test
    void passWindowDrawGrantsNoPassRightAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getForcedPassReadyNodeId()).isNull();
        assertThat(blue.getForcedPassReadyNodeId()).isNull();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }

    @Test
    void gateContestWinnerStartsVerifyGateProcessAfterThreeWindowCards() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");
        blue.getResources().put("FAST_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("GATE");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("VERIFY_GATE");
        assertThat(red.getState()).isEqualTo("VERIFYING");
        assertThat(blue.getCurrentProcessType()).isNull();
    }

    @Test
    void processNodesOverrideRejectsSameRoundGateReadBarConflict() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getProcess().setVerifyGateRound(6);
        ruleSet.getProcessNodes().add(processNode("S14", "VERIFY", 2, false));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14").isCanWindow()).isFalse();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        List<LycheeTeamState> verifying = Arrays.asList(red, blue)
                .stream()
                .filter(state -> "VERIFY_GATE".equals(state.getCurrentProcessType()))
                .collect(Collectors.toList());
        List<LycheeTeamState> idle = Arrays.asList(red, blue)
                .stream()
                .filter(state -> state.getCurrentProcessType() == null)
                .collect(Collectors.toList());
        assertThat(verifying).hasSize(1);
        assertThat(verifying.get(0).getProcessTotalRound()).isEqualTo(2);
        assertThat(idle).hasSize(1);
        assertThat(idle.get(0).getProcessTotalRound()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "GATE:S14")
                        .containsEntry("ownerPlayerId", verifying.get(0).getPlayerId())
                        .containsEntry("ownerProcessType", "VERIFY_GATE"));
    }

    @Test
    void gateWindowDrawCancelsVerifyAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.isVerified()).isFalse();
        assertThat(blue.isVerified()).isFalse();
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }

    @Test
    void gateDrawRetrySuppressionUsesShortCooldownAndAllowsRetryAfterSixRounds() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getWindow().setDrawRepeatSuppressRound(18);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        blue.setCurrentNodeId("S14");

        appendMain(context, 1, 1001, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        appendMain(context, 1, 2002, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        playRound(context);
        LycheeContestState firstContest = lastContest(context);
        nextRound(context);
        playDrawWindowCards(context, 1, firstContest);
        playWaitRounds(context, 5, 10);

        appendMain(context, 11, 1001, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        appendMain(context, 11, 2002, RoleAction.builder().action(ActionType.VERIFY_GATE).targetNodeId("S14").build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .hasSize(1)
                .allSatisfy(contest -> assertThat(contest.getContestType()).isEqualTo("GATE"));
    }

    @Test
    void processActionStartsConfiguredNodeProcess() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 2, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S04");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(red.getProcessTotalRound()).isEqualTo(2);
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("IDLE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("PROCESS_COMPLETE"));
    }

    @Test
    void configuredProcessCompletionCompletesMatchingTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S07", "STATION_PROCESS", 2, true));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION_PROCESS", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_PROCESS", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S07")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(task.isCompleted()).isFalse();
        assertThat(red.getTaskScore()).isEqualTo(0);
    }

    @Test
    void processNodeRequiresProcessBeforeLeaving() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S02", "TRANSFER", 2, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S03")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S02");
        assertThat(red.getNextNodeId()).isNull();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "PROCESS_REQUIRED");
                });
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void heavyRainAddsConfiguredRoundToDockProcessing() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("HEAVY_RAIN");
        ruleSet.getWeatherEvents().get(0).getProcessRoundAdd().put("BOARD", 3);
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 6, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S04");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(red.getProcessTotalRound()).isEqualTo(9);
        assertThat(red.getProcessRemainingRound()).isEqualTo(8);
    }

    @Test
    void dockContestWinnerStartsBoardWithoutCompletingDockTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 2, true));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DOCK", "WIN_DOCK_WINDOW", "S04", 6, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S04");
        blue.setCurrentNodeId("S04");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_DOCK", "S04", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("DOCK");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(task.isCompleted()).isFalse();
        assertThat(red.getTaskScore()).isZero();
    }

    @Test
    void boatRightDoesNotAffectDockContestPointOrConsumeResource() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 2, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S04");
        blue.setCurrentNodeId("S04");
        red.getResources().put("BOAT_RIGHT", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(contest.getRedPoint()).isZero();
        assertThat(contest.getBluePoint()).isZero();
        assertThat(red.getResources()).containsEntry("BOAT_RIGHT", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("DOCK_RIGHT_USE"));
    }

    @Test
    void dockContestUsesConfiguredWaterTransferProcessType() {
        GameContext context = createContext(defaultConfig(), phase3MapWithS05());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().getDockProcessTypes().add("WATER_TRANSFER");
        ruleSet.getProcessNodes().add(processNode("S05", "WATER_TRANSFER", 2, true));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DOCK_S05", "WIN_DOCK_WINDOW", "S05", 6, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S05");
        blue.setCurrentNodeId("S05");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_DOCK_S05", "S05", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S05")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S05")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("DOCK");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("WATER_TRANSFER");
        assertThat(task.isCompleted()).isFalse();
    }

    @Test
    void taskContestWinnerStartsTaskProcessWithoutSubmitOrderBias() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_STATION", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("TASK");
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(red.getProcessTaskId()).isEqualTo(task.getTaskId());
        assertThat(red.getProcessRemainingRound()).isEqualTo(template.getProcessRound());
        assertThat(task.isCompleted()).isFalse();
    }

    @Test
    void taskWindowDrawLeavesTaskAvailableAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_TIE", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }

    @Test
    void taskWindowFreezesExpiryAndProtectsWinnerProcessingAfterExpire() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 3, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_PROTECTED", "S07", 1, 2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        playRedWinsWindowCards(context, 2, contest);

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(task.isActive()).isTrue();
        assertThat(task.getProtectionPlayerId()).isEqualTo(1001);
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(red.getProcessRemainingRound()).isEqualTo(template.getProcessRound());
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_PROTECTION_START");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("playerId", 1001);
                });
        nextRound(context);

        appendWait(context, 5, 1001);
        appendMain(context, 5, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(task.isActive()).isTrue();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TASK_PROTECTED"));
        nextRound(context);

        appendWait(context, 6, 1001);
        appendWait(context, 6, 2002);
        playRound(context);
        assertThat(task.isActive()).isTrue();
        nextRound(context);

        appendWait(context, 7, 1001);
        appendWait(context, 7, 2002);
        playRound(context);

        assertThat(task.isCompleted()).isTrue();
        assertThat(task.isActive()).isFalse();
        assertThat(task.getProtectionPlayerId()).isZero();
        assertThat(red.getTaskScore()).isEqualTo(15);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("TASK_COMPLETE"));
    }

    @Test
    void taskClaimWhileOpponentProcessingSameTaskIsRejectedAsObjectBusyWithoutIllegalPenalty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_BUSY_TASK", "STATION_PROCESS", "S07", 4, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_BUSY", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "TASK:" + task.getTaskId())
                        .containsEntry("ownerPlayerId", 1001));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void simultaneousNonWindowTaskClaimRejectsBothPlayersWithoutFirstMoverBias() {
        GameConfig config = defaultConfig();
        config.setSeed(0L);
        GameContext context = createContext(config, phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_NO_WINDOW", "STATION_PROCESS", "S07", 4, 15);
        ruleSet.getProcessNodes().add(processNode("S07", "STATION_PROCESS", 4, false));
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_NO_WINDOW", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        List<LycheeTeamState> processing = Arrays.asList(red, blue)
                .stream()
                .filter(state -> "CLAIM_TASK".equals(state.getCurrentProcessType()))
                .collect(Collectors.toList());
        assertThat(processing).hasSize(1);
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "TASK:" + task.getTaskId())
                        .containsEntry("ownerPlayerId", processing.get(0).getPlayerId())
                        .containsEntry("ownerProcessType", "CLAIM_TASK"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void taskWindowDrawFreezesExpiryUntilRestingEnds() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S07");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_DRAW_EXPIRED", "S07", 1, 2);

        LycheeContestState contest = playTaskDrawContest(context, 1, task.getTaskId());

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "TASK_EXPIRE".equals(event.getType()))
                .isEmpty();

        playWaitRounds(context, 5, 7);
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();

        appendWait(context, 8, 1001);
        appendWait(context, 8, 2002);
        playRound(context);

        assertThat(task.isActive()).isFalse();
        assertThat(task.isFailed()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_EXPIRE");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("reason", "EXPIRED");
                });
    }

    @Test
    void taskWindowDrawDoesNotSuppressRepeatBeforeConfiguredDrawLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(12);
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_COOLDOWN_DRAW", "S07", 1, 40);

        LycheeContestState firstContest = playTaskDrawContest(context, 1, task.getTaskId());
        playWaitRounds(context, 5, 7);

        appendMain(context, 8, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 8, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .hasSize(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CONTEST_REPEAT_SUPPRESSED".equals(event.getType()))
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
    }

    @Test
    void repeatedTaskWindowDrawsStopCreatingNewContestsAfterRetryLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(0);
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_REPEAT_DRAW", "S07", 1, 40);

        LycheeContestState firstContest = playTaskDrawContest(context, 1, task.getTaskId());
        playWaitRounds(context, 5, 7);
        LycheeContestState secondContest = playTaskDrawContest(context, 8, task.getTaskId());
        playWaitRounds(context, 12, 14);

        appendMain(context, 15, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 15, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(secondContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
        assertThat(task.isActive()).isTrue();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "WINDOW_DRAW_RETRY_LIMIT"));
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
    }

    @Test
    void resourceContestResolvesAfterThreeWindowCards() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("RESOURCE");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S07");
        assertThat(red.getProcessResourceType()).isEqualTo("FAST_HORSE");
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        for (int round = 5; round <= 7; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }
        assertThat(red.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 0);
    }

    @Test
    void resourceClaimWhileOpponentProcessingSameResourceCreatesLateContest() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendMain(context, 2, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("CONTESTING");
        assertThat(blue.getState()).isEqualTo("CONTESTING");
        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .singleElement()
                .satisfies(contest -> {
                    assertThat(contest.getContestType()).isEqualTo("RESOURCE");
                    assertThat(contest.getTargetNodeId()).isEqualTo("S07");
                    assertThat(contest.getResourceType()).isEqualTo("FAST_HORSE");
                    assertThat(contest.getRedPlayerId()).isEqualTo(1001);
                    assertThat(contest.getBluePlayerId()).isEqualTo(2002);
                });
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void equalWindowPointsDrawEvenWhenBlueHasBetterState() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.setFreshness(70.0D);
        red.setGoodFruit(80);
        blue.setFreshness(95.0D);
        blue.setGoodFruit(100);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }

        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07");
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getRedPoint()).isEqualTo(contest.getBluePoint());
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(node.getResourceStock()).containsEntry("FAST_HORSE", 1);
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }

    @Test
    void repeatedResourceWindowDrawsStopCreatingNewContestsAfterRetryLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        LycheeContestState firstContest = playResourceDrawContest(context, 1, "S07", "FAST_HORSE");
        playWaitRounds(context, 5, 7);
        LycheeContestState secondContest = playResourceDrawContest(context, 8, "S07", "FAST_HORSE");
        playWaitRounds(context, 12, 14);

        appendMain(context, 15, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 15, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(secondContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "WINDOW_DRAW_RETRY_LIMIT"));
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
    }

    @Test
    void resourceWindowDrawSuppressesRepeatOnlyAfterConfiguredDrawLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(12);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        LycheeContestState firstContest = playResourceDrawContest(context, 1, "S07", "FAST_HORSE");
        playWaitRounds(context, 5, 7);

        appendMain(context, 8, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 8, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState secondContest = lastContest(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(secondContest).isNotSameAs(firstContest);
        assertThat(secondContest.isResolved()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CONTEST_REPEAT_SUPPRESSED".equals(event.getType()))
                .isEmpty();
        nextRound(context);

        playDrawWindowCards(context, 8, secondContest);
        playWaitRounds(context, 12, 14);

        appendMain(context, 15, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 15, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(secondContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CONTEST_REPEAT_SUPPRESSED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("contestType", "RESOURCE")
                        .containsEntry("targetNodeId", "S07")
                        .containsEntry("resourceType", "FAST_HORSE"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "WINDOW_DRAW_RETRY_LIMIT"));
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();

        nextRound(context);
        playWaitRounds(context, 16, 27);

        appendMain(context, 28, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 28, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(3);
        assertThat(lastContest(context).isResolved()).isFalse();
        assertThat(lastContest(context).getContestType()).isEqualTo("RESOURCE");
        assertThat(lastContest(context).getTargetNodeId()).isEqualTo("S07");
        assertThat(lastContest(context).getResourceType()).isEqualTo("FAST_HORSE");
    }

    @Test
    void multipleWindowCardsConflictAndAbstainForThatBeat() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        GameActions redCards = new GameActions();
        redCards.setRound(2);
        redCards.setPlayerId(1001);
        redCards.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contest.getContestId())
                .card("BING_ZHENG")
                .build());
        redCards.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contest.getContestId())
                .card("QIANG_XING")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redCards);
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(red.getGuardActionPoint()).isEqualTo(4);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "INVALID_ACTION_CONFLICT"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "ABSTAIN");
                });
    }

    @Test
    void multipleWindowCardsForDifferentContestsConflictAndAbstainAllWindows() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeContestState resourceContest = activeContest("C_RESOURCE", "RESOURCE", "S07");
        resourceContest.setResourceType("FAST_HORSE");
        LycheeContestState passContest = activeContest("C_PASS", "PASS", "S10");
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(resourceContest);
        context.getRequiredBean(LycheeMatchState.class).getActiveContests().add(passContest);

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(resourceContest.getContestId())
                .card("BING_ZHENG")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(passContest.getContestId())
                .card("XIAN_GONG")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendWait(context, 1, 2002);

        playRound(context);

        assertThat(resourceContest.getRedPoint()).isZero();
        assertThat(passContest.getRedPoint()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("INVALID_ACTION");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 1001)
                            .containsEntry("errorCode", "INVALID_ACTION_CONFLICT");
                });
    }

    @Test
    void verifyGateBusyRejectsOpponentStartingSameGateReadBar() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S14");
        red.setCurrentProcessType("VERIFY_GATE");
        red.setProcessTargetNodeId("S14");
        red.setProcessRemainingRound(3);
        red.setProcessTotalRound(6);
        blue.setCurrentNodeId("S14");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.VERIFY_GATE)
                .targetNodeId("S14")
                .build());
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("errorCode", "OBJECT_BUSY");
                });
    }

    @Test
    void processNodeBusyRejectsOpponentStartingSameDockReadBar() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 3, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S04");
        red.setCurrentProcessType("BOARD");
        red.setProcessTargetNodeId("S04");
        red.setProcessRemainingRound(3);
        red.setProcessTotalRound(3);
        blue.setCurrentNodeId("S04");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.dock)
                .targetNodeId("S04")
                .build());
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("errorCode", "OBJECT_BUSY");
                });
    }

    @Test
    void windowCardCostNotEnoughReportsResourceErrorAndAbstains() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "YAN_DIE");
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("playerId", 1001)
                            .containsEntry("errorCode", "RESOURCE_NOT_ENOUGH");
                })
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "ABSTAIN");
                });
    }

    @Test
    void qiangXingIsFreeWhenHorseBuffIsActiveInCurrentLogic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.getResources().put("FAST_HORSE", 1);
        LycheeBuffState horseBuff = new LycheeBuffState();
        horseBuff.setType("FAST_HORSE");
        horseBuff.setRemainingRound(5);
        red.getBuffs().add(horseBuff);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "QIANG_XING");
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(red.getResources()).containsEntry("FAST_HORSE", 1);
        assertThat(contest.getRedCostCount()).isEqualTo(0);
    }

    @Test
    void qiangXingIsFreeWhenRushSpeedBuffIsActive() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeBuffState rushSpeed = new LycheeBuffState();
        rushSpeed.setType("RUSH_SPEED");
        rushSpeed.setRemainingRound(5);
        red.getBuffs().add(rushSpeed);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "QIANG_XING");
        appendWindow(context, 2, 2002, contest.getContestId(), "ABSTAIN");
        playRound(context);

        assertThat(contest.getRedCostCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("INVALID_ACTION"))
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CARD_REVEAL");
                    assertThat(event.getPayload()).containsEntry("redCard", "QIANG_XING");
                });
    }

    @Test
    void multiMainActionCreatesWindowContestFromFirstActionInCurrentLogic() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        GameActions redActions = new GameActions();
        redActions.setRound(1);
        redActions.setPlayerId(1001);
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        redActions.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S09")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(redActions);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());

        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(1);
    }

    @Test
    void effectivePassWindowOnKeyPassCountsCombatAndCanCreateBounty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getBounty().setBlockTriggerCount(99);
        ruleSet.getBounty().setKeyPassCombatTriggerCount(1);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S10");
        blue.setCurrentNodeId("S09");
        blue.getResources().put("FAST_HORSE", 3);
        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        node.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            if (round < 4) {
                nextRound(context);
            }
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(node.getEffectiveCombatCount()).isEqualTo(1);
        assertThat(node.getKeyPassCombatCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> {
                    assertThat(bounty.getBountyType()).isEqualTo("KEY_BOUNTY");
                    assertThat(bounty.getTriggerReason()).isEqualTo("KEY_PASS_COMBAT");
                });
    }

    @Test
    void resourceContestOnlyStartsForValidSameNodeClaims() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        keeper.init(context);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "NOT_AT_TARGET_NODE"));
    }

    @Test
    void resourceWindowWinnerDoesNotCompleteHorseTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_HORSE_WINDOW", "WIN_HORSE_WINDOW", "S07", 4, 15);
        template.getRequiredResourceTypes().add("FAST_HORSE");
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_HORSE_WINDOW", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(task.isCompleted()).isFalse();
        assertThat(red.getTaskScore()).isZero();
    }

    @Test
    void resourceWindowDrawLeavesResourceAvailableAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        LycheeNodeState node = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07");
        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(node.getResourceStock()).containsEntry("FAST_HORSE", 1);
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("WINDOW_CONTEST_DRAW");
                    assertThat(event.getPayload()).containsEntry("contestId", contest.getContestId())
                            .containsEntry("resourceType", "FAST_HORSE")
                            .containsEntry("restRound", 3);
                })
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("WINDOW_EXTREME_TIE"));
    }

    @Test
    void windowDrawRestPreventsImmediateRepeatedContestDeadlock() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState firstContest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendMain(context, 5, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 5, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(red.getState()).isEqualTo("RESTING");
        assertThat(blue.getState()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
    }

    @Test
    void equalWindowPointsDrawEvenWhenOneSidePaidMoreWindowCost() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.setGuardActionPoint(3);
        blue.setGuardActionPoint(1);
        LycheeBuffState blueRushSpeed = new LycheeBuffState();
        blueRushSpeed.setType("RUSH_SPEED");
        blueRushSpeed.setRemainingRound(5);
        blue.getBuffs().add(blueRushSpeed);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        appendWindow(context, 2, 1001, contest.getContestId(), "BING_ZHENG");
        appendWindow(context, 2, 2002, contest.getContestId(), "QIANG_XING");
        playRound(context);
        nextRound(context);

        appendWindow(context, 3, 1001, contest.getContestId(), "BING_ZHENG");
        appendWindow(context, 3, 2002, contest.getContestId(), "BING_ZHENG");
        playRound(context);
        nextRound(context);

        appendWindow(context, 4, 1001, contest.getContestId(), "XIAN_GONG");
        appendWindow(context, 4, 2002, contest.getContestId(), "QIANG_XING");
        playRound(context);
        nextRound(context);

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(contest.getRedCostCount()).isEqualTo(3);
        assertThat(contest.getBlueCostCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getNodes().get("S07").getResourceStock())
                .containsEntry("FAST_HORSE", 1);
        assertThat(red.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(blue.getResources()).doesNotContainEntry("FAST_HORSE", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("WINDOW_EXTREME_TIE"));
    }

    @Test
    void windowCardCostUsesConfiguredWindowCostResourceEffect() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.ResourceEffect customCost = new LycheeRuleSet.ResourceEffect();
        customCost.setEffectType("WINDOW_COST");
        ruleSet.getResourceEffects().put("CUSTOM_PERMIT", customCost);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        red.getResources().put("CUSTOM_PERMIT", 3);
        blue.getResources().put("SHORT_HORSE", 3);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_RESOURCE)
                .targetNodeId("S07")
                .resourceType("FAST_HORSE")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "YAN_DIE");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getResources()).containsEntry("CUSTOM_PERMIT", 0);
        assertThat(contest.getRedCostCount()).isEqualTo(3);
    }

    private GameContext createContext(GameConfig config, GameStartMap map) {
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

    private Map<String, Object> playDeterministicScenario(long seed) {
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

    private Map<String, Object> deterministicSnapshot(GameContext context) {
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

    @Test
    void publicBusinessRejectionsDoNotIncreaseIllegalPenalty() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RESOURCE_NOT_ENOUGH"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void iceBoxCannotRestoreFreshnessAfterItFallsToZero() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setFreshness(0.0D);
        red.getResources().put("ICE_BOX", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("ICE_BOX")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getFreshness()).isZero();
        assertThat(red.getResources()).containsEntry("ICE_BOX", 1);
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RESOURCE_NOT_USABLE"));
    }

    @Test
    void restingRejectsNonWaitAndSquadActionsButStillCountsDown() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentProcessType("RESTING");
        red.setProcessTargetNodeId(red.getCurrentNodeId());
        red.setProcessTotalRound(2);
        red.setProcessRemainingRound(2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S10")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders()).isEmpty();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "RESTING_ACTION_FORBIDDEN"));
    }

    @Test
    void safeZoneReturnToGateIgnoresGateGuardAndObstacle() {
        GameContext context = createContext(defaultConfig(), gateContestMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getSafety().getSafeZoneNodeIds().add("S15");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S15");
        red.setVerified(true);
        LycheeNodeState gate = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S14");
        gate.setHasObstacle(true);
        gate.setObstacleType("PASS_CROWD");
        gate.setGuard(LycheeGuardState.of("BLUE", 4, 4, 1));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S14")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentNodeId()).isEqualTo("S14");
        assertThat(gate.isHasObstacle()).isTrue();
        assertThat(gate.getGuard()).isNotNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType())
                        || "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void clearObstacleTaskCanStartFromAdjacentNode() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_CLEAR", "CLEAR_OBSTACLE", "S10", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S09");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");
        LycheeTaskState task = addTask(context, template, "TASK_CLEAR_ADJACENT", "S10", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(red.getProcessTargetNodeId()).isEqualTo("S10");
        assertThat(task.isActive()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType())
                        || "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void t04ClaimAndClearSameObstacleArbitratesWithoutClearingTarget() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getObstacles().getClearActions().add("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_CLEAR", "CLEAR_OBSTACLE", "S10", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S09");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S10");
        LycheeNodeState target = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        target.setHasObstacle(true);
        target.setObstacleType("ROCKFALL");
        LycheeTaskState task = addTask(context, template, "TASK_CLEAR_LOCK", "S10", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLEAR)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(target.isHasObstacle()).isTrue();
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .singleElement()
                .satisfies(contest -> {
                    assertThat(contest.getContestType()).isEqualTo("OBSTACLE");
                    assertThat(contest.getTargetNodeId()).isEqualTo("S10");
                    assertThat(contest.getSourceActionTypes()).containsEntry(1001, ActionType.CLAIM_TASK.name())
                            .containsEntry(2002, ActionType.CLEAR.name());
                });
        assertThat(context.getRequiredBean(LycheeTeamState.class, 1001).getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeTeamState.class, 2002).getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
    }

    @Test
    void passContestDoesNotInterruptDefenderExistingProcess() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S03");
        red.setCurrentProcessType("CLAIM_RESOURCE");
        red.setProcessTargetNodeId("S03");
        red.setProcessResourceType("ICE_BOX");
        red.setProcessTotalRound(3);
        red.setProcessRemainingRound(2);
        blue.setCurrentNodeId("S09");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.FORCED_PASS)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .anySatisfy(contest -> assertThat(contest.getContestType()).isEqualTo("PASS"));
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_RESOURCE");
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(red.getState()).isEqualTo("PROCESSING");
    }

    @Test
    void moveBlockedByGuardIsBusinessRejectAndDoesNotCreateBountyPressure() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        context.putBean(testRuleSet("CLEAR"));
        keeper.init(context);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        blue.setCurrentNodeId("S09");
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 4, 7, 1));

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S10")
                .build());
        playRound(context);

        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(pass.getGuardBlockCount()).isZero();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVE_BLOCKED_BY_GUARD"));
    }

    @Test
    void bountyMatureFrameUsesPreWeatheringSnapshotAndRequiresPostWeatherDefense() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getGuard().setWeatheringIntervalRound(30);
        ruleSet.getGuard().setWeatheringDefenseLoss(1);
        ruleSet.getBounty().setFullDefenseHoldRound(30);
        ruleSet.getBounty().setSameOwnerHoldRound(0);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeNodeState pass = context.getRequiredBean(LycheeMatchState.class).getNodes().get("S10");
        pass.setGuard(LycheeGuardState.of("RED", 2, 2, 0));
        playWaitRounds(context, 1, 30);

        assertThat(pass.getGuard().getDefense()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getBounties())
                .anySatisfy(bounty -> assertThat(bounty.getTriggerReason()).isEqualTo("FULL_DEFENSE_HOLD"));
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

    private LycheeRuleSet testRuleSet(String weatherType) {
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

    private void addResource(LycheeRuleSet ruleSet, String nodeId, String resourceType, int count) {
        LycheeRuleSet.ResourceStock resource = new LycheeRuleSet.ResourceStock();
        resource.setNodeId(nodeId);
        resource.setResourceType(resourceType);
        resource.setCount(count);
        resource.setClaimRound(3);
        ruleSet.getResources().add(resource);
    }

    private LycheeRuleSet.TaxRule tax(int baseTax, int cap) {
        LycheeRuleSet.TaxRule taxRule = new LycheeRuleSet.TaxRule();
        taxRule.setBaseTax(baseTax);
        taxRule.setCap(cap);
        return taxRule;
    }

    private LycheeRuleSet.WeatherWindow weatherWindow(int eventIndex, int startMin, int startMax, int durationRound) {
        LycheeRuleSet.WeatherWindow window = new LycheeRuleSet.WeatherWindow();
        window.setEventIndex(eventIndex);
        window.setStartMin(startMin);
        window.setStartMax(startMax);
        window.setDurationRound(durationRound);
        return window;
    }

    private LycheeRuleSet.ProcessNodeRule processNode(String nodeId, String processType,
                                                      int processRound, boolean canWindow) {
        LycheeRuleSet.ProcessNodeRule processNode = new LycheeRuleSet.ProcessNodeRule();
        processNode.setNodeId(nodeId);
        processNode.setProcessType(processType);
        processNode.setProcessRound(processRound);
        processNode.setCanWindow(canWindow);
        return processNode;
    }

    private GameStartMap phase3Map() {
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

    private GameStartMap phase3MapWithS05() {
        GameStartMap map = phase3Map();
        List<GameMapNode> nodes = new java.util.ArrayList<>(map.getNodes());
        nodes.add(node("S05", "water transfer", 4, false, false, "DOCK"));
        map.setNodes(nodes);
        List<GameMapEdge> edges = new java.util.ArrayList<>(map.getEdges());
        edges.add(edge("E07", "S04", "S05", 1, "WATER"));
        map.setEdges(edges);
        return map;
    }

    private GameStartMap balancedRouteMap() {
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

    private GameStartMap gateContestMap() {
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

    private GameStartMap taskScheduleMap() {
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

    private GameStartMap nearCoordinateLongRouteGateMap() {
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

    private GameStartMap edgeFairnessTaskMap() {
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

    private GameMapNode node(String id, String name, int x, boolean start, boolean terminal, String type) {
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

    private GameMapEdge edge(String id, String from, String to, int distance, String routeType) {
        GameMapEdge edge = new GameMapEdge();
        edge.setEdgeId(id);
        edge.setFromNode(from);
        edge.setToNode(to);
        edge.setDistance(distance);
        edge.setRouteType(routeType);
        edge.setBidirectional(true);
        return edge;
    }

    private LycheeRuleSet.TaskTemplateRule taskTemplate(String templateId, String processType,
                                                        String nodeId, int processRound, int score) {
        return taskTemplate(templateId, processType, java.util.Collections.singletonList(nodeId), processRound, score);
    }

    private LycheeRuleSet.TaskTemplateRule taskTemplate(String templateId, String processType,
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

    private LycheeRuleSet.TaskRefreshRule taskRefresh(int round, int count, int expireRound) {
        LycheeRuleSet.TaskRefreshRule refresh = new LycheeRuleSet.TaskRefreshRule();
        refresh.setRound(round);
        refresh.setCount(count);
        refresh.setExpireRound(expireRound);
        return refresh;
    }

    private void addDefaultTaskScheduleTemplates(LycheeRuleSet ruleSet) {
        ruleSet.getTasks().getTemplates().add(taskTemplate("T01", "PASS_NODE", "S02", 3, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T02", "STATION_PROCESS", "S03", 4, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T04", "CLEAR_OBSTACLE", "S04", 8, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T06", "CLAIM_TASK", "S07", 4, 15));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T08", "CLAIM_TASK", "S09", 6, 15));
    }

    private LycheeTaskState addTask(GameContext context, LycheeRuleSet.TaskTemplateRule template, String taskId,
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

    private void playRound(GameContext context) {
        keeper.beforeAction(context);
        keeper.action(context);
        keeper.afterAction(context);
    }

    private LycheeContestState playTaskDrawContest(GameContext context, int startRound, String taskId) {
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

    private LycheeContestState playResourceDrawContest(GameContext context, int startRound,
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

    private void playDrawWindowCards(GameContext context, int startRound, LycheeContestState contest) {
        for (int round = startRound + 1; round <= startRound + 3; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }
    }

    private void playRedWinsWindowCards(GameContext context, int firstCardRound, LycheeContestState contest) {
        for (int round = firstCardRound; round < firstCardRound + 3; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "XIAN_GONG");
            appendWindow(context, round, 2002, contest.getContestId(), "BING_ZHENG");
            playRound(context);
            if (round < firstCardRound + 2) {
                nextRound(context);
            }
        }
    }

    private void playWaitRounds(GameContext context, int startRound, int endRound) {
        for (int round = startRound; round <= endRound; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }
    }

    private LycheeContestState lastContest(GameContext context) {
        List<LycheeContestState> contests = context.getRequiredBean(LycheeMatchState.class).getActiveContests();
        return contests.get(contests.size() - 1);
    }

    private LycheeContestState activeContest(String contestId, String contestType, String targetNodeId) {
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId(contestId);
        contest.setContestType(contestType);
        contest.setTargetNodeId(targetNodeId);
        contest.setRedPlayerId(1001);
        contest.setBluePlayerId(2002);
        contest.setDeadlineRound(1);
        return contest;
    }

    private void nextRound(GameContext context) {
        context.getRequiredBean(GameRoundManager.class).nextRound();
    }

    private void appendWait(GameContext context, int round, int playerId) {
        appendMain(context, round, playerId, RoleAction.builder().action(ActionType.WAIT).build());
    }

    private GameActions orderedWaitAction(int playerId, int round) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        return actions;
    }

    private void appendMain(GameContext context, int round, int playerId, RoleAction action) {
        GameActions actions = new GameActions();
        actions.setRound(round);
        actions.setPlayerId(playerId);
        actions.getActions().add(action);
        context.getRequiredBean(GameRoundManager.class).appendActions(actions);
    }

    private void appendWindow(GameContext context, int round, int playerId, String contestId, String card) {
        appendMain(context, round, playerId, RoleAction.builder()
                .action(ActionType.WINDOW_CARD)
                .contestId(contestId)
                .card(card)
                .build());
    }
}
