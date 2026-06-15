package com.huawei.game.config;

import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.utils.JsonUtils;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LycheeRouteBalanceConfigTest {
    @Test
    void mountainRouteAndFogUseFlattenedRiskConfig() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertThat(ruleSet.getRouteCost()).containsEntry("MOUNTAIN", 1.87D);
        assertThat(ruleSet.getRouteFreshnessLoss()).containsEntry("MOUNTAIN", 0.08D);
        assertThat(ruleSet.getSquad().getMountainFogScoutExtraRound()).isEqualTo(2);
        assertThat(ruleSet.getWeatherEvents())
                .filteredOn(weather -> "MOUNTAIN_FOG".equals(weather.getType()))
                .singleElement()
                .satisfies(weather -> {
                    assertThat(weather.getFreshnessMultiplier()).isEqualTo(1.0D);
                    assertThat(weather.getRouteCostMultiplier()).containsEntry("MOUNTAIN", 1.15D);
                });
    }

    @Test
    void heavyRainKeepsWaterRiskWhileE13PaysBranchConversionCost() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");

        assertThat(ruleSet.getRouteCost()).containsEntry("WATER", 1.2D)
                .containsEntry("BRANCH", 1.6D);
        assertThat(ruleSet.getRouteFreshnessLoss()).containsEntry("WATER", 0.04D);
        assertThat(ruleSet.getWeatherEvents())
                .filteredOn(weather -> "HEAVY_RAIN".equals(weather.getType()))
                .singleElement()
                .satisfies(weather -> {
                    assertThat(weather.getRouteCostMultiplier()).containsEntry("WATER", 1.35D);
                    assertThat(weather.getProcessRoundAdd()).containsEntry("BOARD", 4)
                            .containsEntry("WATER_TRANSFER", 4);
                });
        assertThat(map.getEdges()).filteredOn(edge -> "WATER".equals(edge.getRouteType())).hasSize(2);
        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(5);
        assertThat(map.getEdges())
                .filteredOn(edge -> "E13".equals(edge.getEdgeId()))
                .singleElement()
                .extracting(GameMapEdge::getRouteType)
                .isEqualTo("BRANCH");
    }
}
