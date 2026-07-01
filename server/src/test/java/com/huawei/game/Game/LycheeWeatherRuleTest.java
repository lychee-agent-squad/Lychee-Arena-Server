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

class LycheeWeatherRuleTest extends LycheeGameplayRuleTestSupport {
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
    void heavyRainProcessAddRequiresTargetNodeInsideWeatherRegionGrid() {
        GameStartMap map = phase3Map();
        map.getLayers().put("weatherData", "0,0,0,0,0,0");
        GameContext context = createContext(defaultConfig(), map);
        LycheeRuleSet ruleSet = testRuleSet("HEAVY_RAIN");
        ruleSet.getWeatherEvents().get(0).setRegion("WATER");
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
        assertThat(red.getProcessTotalRound()).isEqualTo(6);
        assertThat(red.getProcessRemainingRound()).isEqualTo(5);
    }

    @Test
    void mountainFogScoutDelayRequiresTargetNodeInsideWeatherRegionGrid() {
        GameStartMap map = phase3Map();
        map.getLayers().put("weatherData", "0,0,0,0,0,0");
        GameContext context = createContext(defaultConfig(), map);
        LycheeRuleSet ruleSet = testRuleSet("MOUNTAIN_FOG");
        ruleSet.getWeatherEvents().get(0).setRegion("MOUNTAIN");
        ruleSet.getSquad().setDelayMinRound(1);
        ruleSet.getSquad().setDelayDivisor(99);
        ruleSet.getSquad().setMountainFogScoutExtraRound(2);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S03")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders())
                .singleElement()
                .extracting(LycheeSquadOrder::getCompleteRound)
                .isEqualTo(2);
    }

    @Test
    void mountainFogScoutDelayAppliesWhenTargetNodeInsideWeatherRegionGrid() {
        GameStartMap map = phase3Map();
        map.getLayers().put("weatherData", "0,0,3,0,0,0");
        GameContext context = createContext(defaultConfig(), map);
        LycheeRuleSet ruleSet = testRuleSet("MOUNTAIN_FOG");
        ruleSet.getWeatherEvents().get(0).setRegion("MOUNTAIN");
        ruleSet.getSquad().setDelayMinRound(1);
        ruleSet.getSquad().setDelayDivisor(99);
        ruleSet.getSquad().setMountainFogScoutExtraRound(2);
        context.putBean(ruleSet);
        keeper.init(context);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.SQUAD_SCOUT)
                .targetNodeId("S03")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getSquadOrders())
                .singleElement()
                .extracting(LycheeSquadOrder::getCompleteRound)
                .isEqualTo(4);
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
    void weatherEffectEvaluationIsLoggedOnlyAndNotWrittenToReplayEvents() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("HEAVY_RAIN");
        ruleSet.getWeatherEvents().get(0).setRegion("WATER");
        context.putBean(ruleSet);
        keeper.init(context);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S02")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S04")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .extracting(LycheeReplayEvent::getType)
                .contains("FRESHNESS_DROP")
                .doesNotContain("WEATHER_EFFECT_EVAL");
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
        ruleSet.getWeatherPolicy().setAvoidConsecutiveSame(false);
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
    void weatherPolicyAvoidsAdjacentSameWeatherAfterSeededShuffle() {
        GameConfig config = defaultConfig();
        config.setSeed(3L);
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
        ruleSet.getWeatherPolicy().setAvoidConsecutiveSame(true);
        ruleSet.getWeatherPolicy().getWindows().clear();
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(1, 10, 10, 5));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(2, 20, 20, 5));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(3, 30, 30, 5));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(4, 40, 40, 5));
        context.putBean(ruleSet);

        keeper.init(context);

        List<String> types = context.getRequiredBean(LycheeMatchState.class).getWeatherEvents()
                .stream()
                .map(LycheeWeatherEvent::getType)
                .collect(Collectors.toList());
        assertThat(types).containsExactlyInAnyOrder("HOT", "HOT", "HEAVY_RAIN", "MOUNTAIN_FOG");
        for (int i = 1; i < types.size(); i++) {
            assertThat(types.get(i))
                    .as("weather type at index %s should differ from previous type in %s", i, types)
                    .isNotEqualTo(types.get(i - 1));
        }
    }

    @Test
    void weatherPolicyRejectsImpossibleAdjacentSameAvoidance() {
        GameConfig config = defaultConfig();
        config.setSeed(7L);
        GameContext context = createContext(config, phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWeatherEvents().clear();
        LycheeRuleSet.WeatherRule hotTemplate = new LycheeRuleSet.WeatherRule();
        hotTemplate.setWeatherId("HOT_TEMPLATE");
        hotTemplate.setType("HOT");
        ruleSet.getWeatherEvents().add(hotTemplate);
        ruleSet.getWeatherPolicy().getPool().clear();
        ruleSet.getWeatherPolicy().getPool().addAll(Arrays.asList("HOT", "HOT"));
        ruleSet.getWeatherPolicy().setAvoidConsecutiveSame(true);
        ruleSet.getWeatherPolicy().getWindows().clear();
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(1, 10, 10, 5));
        ruleSet.getWeatherPolicy().getWindows().add(weatherWindow(2, 20, 20, 5));
        context.putBean(ruleSet);

        assertThatThrownBy(() -> keeper.init(context))
                .isInstanceOf(GameException.class)
                .hasMessageContaining("Weather policy can't avoid consecutive same weather");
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
}
