package com.huawei.game.config;

import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.utils.JsonUtils;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class LycheeRouteBalanceConfigTest {
    @Test
    void mountainRouteAndFogUseFlattenedRiskConfig() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertThat(ruleSet.getRouteCost()).containsEntry("MOUNTAIN", 1.78D);
        assertThat(ruleSet.getRouteFreshnessLoss()).containsEntry("MOUNTAIN", 0.07D);
        assertThat(ruleSet.getSquad().getMountainFogScoutExtraRound()).isEqualTo(2);
        assertThat(ruleSet.getWeatherEvents())
                .filteredOn(weather -> "MOUNTAIN_FOG".equals(weather.getType()))
                .singleElement()
                .satisfies(weather -> {
                    assertThat(weather.getRegion()).isEqualTo("MOUNTAIN");
                    assertThat(weather.getFreshnessMultiplier()).isEqualTo(1.0D);
                    assertThat(weather.getRouteCostMultiplier()).containsEntry("MOUNTAIN", 1.10D);
                });
    }

    @Test
    void heavyRainKeepsWaterRiskWhileE13PaysBranchConversionCost() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");

        assertThat(ruleSet.getRouteCost()).containsEntry("ROAD", 1.38D)
                .containsEntry("OFFICIAL_ROAD", 1.38D)
                .containsEntry("WATER", 1.25D)
                .containsEntry("MOUNTAIN", 1.78D)
                .containsEntry("BRANCH", 1.55D)
                .containsEntry("PALACE_ROAD", 1.38D);
        assertThat(ruleSet.getRouteFreshnessLoss()).containsEntry("ROAD", 0.055D)
                .containsEntry("WATER", 0.045D)
                .containsEntry("MOUNTAIN", 0.07D)
                .containsEntry("BRANCH", 0.065D);
        assertThat(ruleSet.getWeatherEvents())
                .filteredOn(weather -> "HEAVY_RAIN".equals(weather.getType()))
                .singleElement()
                .satisfies(weather -> {
                    assertThat(weather.getRegion()).isEqualTo("WATER");
                    assertThat(weather.getRouteCostMultiplier()).containsEntry("WATER", 1.35D);
                    assertThat(weather.getProcessRoundAdd()).containsEntry("BOARD", 4)
                            .containsEntry("WATER_TRANSFER", 4);
        });
        assertThat(map.getEdges()).filteredOn(edge -> "WATER".equals(edge.getRouteType())).hasSize(2);
        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(10);
        assertThat(map.getEdges())
                .filteredOn(edge -> "E13".equals(edge.getEdgeId()))
                .singleElement()
                .extracting(GameMapEdge::getRouteType)
                .isEqualTo("BRANCH");
    }

    @Test
    void defaultTaskSupplyKeepsStableRouteTasksAtSeventyFiveAndNinetyAsAdvancedPlan() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertRouteForwardTaskPlan(ruleSet, "ROAD", Arrays.asList("S03", "S07", "S11"), 75);
        assertRouteForwardTaskPlan(ruleSet, "WATER", Arrays.asList("S04", "S09", "S13"), 75);
        assertRouteForwardTaskPlan(ruleSet, "MOUNTAIN", Arrays.asList("S06", "S08", "S11"), 75);

        assertAdvancedRouteTaskPlan(ruleSet, "ROAD", Arrays.asList("S03", "S07", "S11", "S13"));
        assertAdvancedRouteTaskPlan(ruleSet, "WATER", Arrays.asList("S04", "S09", "S13", "S10"));
        assertAdvancedRouteTaskPlan(ruleSet, "MOUNTAIN", Arrays.asList("S06", "S08", "S11", "S13"));
    }

    @Test
    void defaultRouteTaskStagesDoNotCompeteForSameRefreshNode() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertDistinctStageNodes(ruleSet, Arrays.asList("T01", "T08", "T04"),
                Arrays.asList("S03", "S04", "S06"));
        assertDistinctStageNodes(ruleSet, Arrays.asList("T02", "T06", "T11"),
                Arrays.asList("S07", "S09", "S08"));
        assertDistinctStageNodes(ruleSet, Arrays.asList("T12", "T13", "T14"),
                Arrays.asList("S11", "S13", "S10"));
    }

    @Test
    void windowCardBeatGraphMustNotDependOnRedBlueEvaluationOrder() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);
        Map<String, List<String>> beats = ruleSet.getWindow().getBeats();
        List<String> bidirectionalEdges = new ArrayList<>();

        beats.forEach((card, beatenCards) -> beatenCards.forEach(beatenCard -> {
            if (beats.getOrDefault(beatenCard, Collections.emptyList()).contains(card)) {
                bidirectionalEdges.add(card + "<->" + beatenCard);
            }
        }));

        assertThat(bidirectionalEdges)
                .describedAs("window card rules must be antisymmetric so red/blue check order cannot decide a round")
                .isEmpty();
    }

    private void assertDistinctStageNodes(LycheeRuleSet ruleSet, List<String> templateIds, List<String> expectedNodes) {
        List<String> firstCandidateNodes = templateIds.stream()
                .map(templateId -> firstCandidateNode(ruleSet, templateId))
                .collect(java.util.stream.Collectors.toList());
        assertThat(firstCandidateNodes).containsExactlyElementsOf(expectedNodes);
        assertThat(new HashSet<>(firstCandidateNodes))
                .describedAs("route task templates in the same refresh stage should not target the same node")
                .hasSameSizeAs(firstCandidateNodes);
    }

    private String firstCandidateNode(LycheeRuleSet ruleSet, String templateId) {
        LycheeRuleSet.TaskTemplateRule template = ruleSet.getTasks().getTemplates()
                .stream()
                .filter(candidate -> templateId.equals(candidate.getTaskTemplateId()))
                .findFirst()
                .orElse(null);
        assertThat(template).describedAs("task template %s should exist", templateId).isNotNull();
        assertThat(template.getCandidateNodeIds()).describedAs("task template %s should have candidates", templateId)
                .isNotEmpty();
        return template.getCandidateNodeIds().get(0);
    }

    private void assertRouteForwardTaskPlan(LycheeRuleSet ruleSet, String routeBucket, List<String> forwardNodeIds,
                                            int expectedScore) {
        int totalScore = sumBestDistinctTaskScore(ruleSet, routeBucket, forwardNodeIds, true);
        assertThat(totalScore)
                .describedAs("%s route should expose stable raw task score without making 90 a default answer",
                        routeBucket)
                .isEqualTo(expectedScore);
    }

    private void assertAdvancedRouteTaskPlan(LycheeRuleSet ruleSet, String routeBucket, List<String> forwardNodeIds) {
        int totalScore = sumBestDistinctTaskScore(ruleSet, routeBucket, forwardNodeIds, false);
        assertThat(totalScore)
                .describedAs("%s route should still have an advanced 90+ raw task plan", routeBucket)
                .isGreaterThanOrEqualTo(90);
    }

    private int sumBestDistinctTaskScore(LycheeRuleSet ruleSet, String routeBucket, List<String> forwardNodeIds,
                                         boolean requireRouteBucketAnchors) {
        if (requireRouteBucketAnchors) {
            assertThat(ruleSet.getTasks().getRouteTaskBuckets())
                    .describedAs("%s route task bucket should exist", routeBucket)
                    .containsKey(routeBucket);
            assertThat(ruleSet.getTasks().getRouteTaskBuckets().get(routeBucket))
                    .describedAs("%s route should expose configured forward task anchors", routeBucket)
                    .containsAll(forwardNodeIds);
        }

        Set<String> usedTemplateIds = new HashSet<>();
        int totalScore = 0;
        for (String nodeId : forwardNodeIds) {
            LycheeRuleSet.TaskTemplateRule template = ruleSet.getTasks().getTemplates()
                    .stream()
                    .filter(candidate -> candidate.getCandidateNodeIds().contains(nodeId))
                    .filter(candidate -> !usedTemplateIds.contains(candidate.getTaskTemplateId()))
                    .max(Comparator.comparingInt(LycheeRuleSet.TaskTemplateRule::getScore))
                    .orElse(null);
            assertThat(template)
                    .describedAs("%s route should have a distinct task template for node %s", routeBucket, nodeId)
                    .isNotNull();
            usedTemplateIds.add(template.getTaskTemplateId());
            totalScore += template.getScore();
        }
        return totalScore;
    }
}
