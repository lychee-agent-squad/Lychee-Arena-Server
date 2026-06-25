package com.huawei.game.config;

import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.utils.JsonUtils;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
                .containsEntry("WATER", 1.25D)
                .containsEntry("MOUNTAIN", 1.78D)
                .containsEntry("BRANCH", 1.55D)
                .doesNotContainKeys("OFFICIAL_ROAD", "PALACE_ROAD");
        assertThat(ruleSet.getRouteFreshnessLoss()).containsEntry("ROAD", 0.055D)
                .containsEntry("WATER", 0.045D)
                .containsEntry("MOUNTAIN", 0.07D)
                .containsEntry("BRANCH", 0.065D)
                .doesNotContainKeys("OFFICIAL_ROAD", "PALACE_ROAD");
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
        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType())).hasSize(5)
                .extracting(GameMapEdge::getEdgeId)
                .containsExactly("E13", "E17", "E18", "E21", "E22");
        assertThat(map.getEdges())
                .filteredOn(edge -> "E13".equals(edge.getEdgeId()))
                .singleElement()
                .extracting(GameMapEdge::getRouteType)
                .isEqualTo("BRANCH");
    }

    @Test
    void defaultRuleSetGameplayBindingsMirrorMapConfigGameplay() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");
        GameStartMap.GameplayConfig gameplay = map.getGameplay();
        GameStartMap.GameplayRoles roles = gameplay.getRoles();

        assertThat(gameplay).isNotNull();
        assertThat(resourceSignatures(ruleSet.getResources()))
                .containsExactlyElementsOf(resourceSignatures(gameplay.getResources()));
        assertThat(processNodeSignatures(ruleSet.getProcessNodes()))
                .containsExactlyElementsOf(processNodeSignatures(gameplay.getProcessNodes()));
        assertThat(taskCandidates(ruleSet)).isEqualTo(gameplay.getTaskCandidates());
        assertThat(ruleSet.getTasks().getRouteTaskBuckets()).isEqualTo(gameplay.getRouteTaskBuckets());
        assertThat(ruleSet.getObstacles().getCandidateNodeIds())
                .containsExactlyElementsOf(gameplay.getObstacleCandidateNodeIds());
        assertThat(ruleSet.getRush().getTrigger().getGateNodeId()).isEqualTo(roles.getGateNodeId());
        assertThat(ruleSet.getRush().getTrigger().getExcludedTriggerNodeIds())
                .containsExactlyElementsOf(roles.getRushExcludedNodeIds());
        assertThat(ruleSet.getSafety().getSafeZoneNodeIds()).containsExactlyElementsOf(roles.getSafeZoneNodeIds());
        assertThat(ruleSet.getSafety().getReverifyNodeId()).isEqualTo(roles.getReverifyNodeId());
    }

    @Test
    void trimmedBranchRoutesDoNotReuseMainRouteEdges() {
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");
        Set<String> mainRouteNodePairs = map.getEdges().stream()
                .filter(edge -> !"BRANCH".equals(edge.getRouteType()))
                .map(this::nodePairKey)
                .collect(java.util.stream.Collectors.toSet());

        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType()))
                .extracting(GameMapEdge::getEdgeId)
                .containsExactly("E13", "E17", "E18", "E21", "E22");
        assertThat(map.getEdges()).filteredOn(edge -> "BRANCH".equals(edge.getRouteType()))
                .allSatisfy(edge -> assertThat(mainRouteNodePairs).doesNotContain(nodePairKey(edge)));
    }

    @Test
    void trimmedBranchRoutePathsDoNotOverlapMainRoutes() {
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");
        Map<String, List<RoutePoint>> routePaths = routePathsByEdgeId(map);
        List<String> unexpectedOverlaps = new ArrayList<>();
        List<GameMapEdge> mainEdges = map.getEdges().stream()
                .filter(edge -> !"BRANCH".equals(edge.getRouteType()))
                .collect(java.util.stream.Collectors.toList());

        map.getEdges().stream()
                .filter(edge -> "BRANCH".equals(edge.getRouteType()))
                .forEach(branch -> mainEdges.forEach(mainEdge ->
                        collectUnexpectedRoutePathOverlaps(branch, mainEdge, routePaths, unexpectedOverlaps)));

        assertThat(unexpectedOverlaps)
                .describedAs("branch routePaths must not reuse ROAD/WATER/MOUNTAIN routePath segments")
                .isEmpty();
    }

    @Test
    void trimmedBranchRoutePathsDoNotCrossExistingRoutesOutsideOwnEndpoints() {
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");
        Map<String, List<RoutePoint>> routePaths = routePathsByEdgeId(map);
        List<String> unexpectedCrossings = new ArrayList<>();

        map.getEdges().stream()
                .filter(edge -> "BRANCH".equals(edge.getRouteType()))
                .forEach(branch -> map.getEdges().stream()
                        .filter(edge -> !edge.getEdgeId().equals(branch.getEdgeId()))
                        .forEach(edge -> collectUnexpectedRoutePathCrossings(
                                branch, edge, routePaths, unexpectedCrossings)));

        assertThat(unexpectedCrossings)
                .describedAs("branch routePaths should not cross existing routePaths except at their own endpoints")
                .isEmpty();
    }

    @Test
    void trimmedBranchRoutePathsStayInsidePlayableNodeCorridor() {
        GameStartMap map = GameMapLoader.load("classpath:maps/map_config.json");
        Map<String, List<RoutePoint>> routePaths = routePathsByEdgeId(map);
        double minNodeX = map.getNodes().stream().mapToDouble(GameMapNode::getX).min().orElseThrow(AssertionError::new);
        double maxNodeX = map.getNodes().stream().mapToDouble(GameMapNode::getX).max().orElseThrow(AssertionError::new);
        double minNodeY = map.getNodes().stream().mapToDouble(GameMapNode::getY).min().orElseThrow(AssertionError::new);
        double maxNodeY = map.getNodes().stream().mapToDouble(GameMapNode::getY).max().orElseThrow(AssertionError::new);
        List<String> outOfCorridorPoints = new ArrayList<>();

        map.getEdges().stream()
                .filter(edge -> "BRANCH".equals(edge.getRouteType()))
                .forEach(edge -> routePaths.get(edge.getEdgeId()).stream()
                        .filter(point -> point.x < minNodeX || point.x > maxNodeX
                                || point.y < minNodeY || point.y > maxNodeY)
                        .forEach(point -> outOfCorridorPoints.add(edge.getEdgeId() + " " + point)));

        assertThat(outOfCorridorPoints)
                .describedAs("branch routePaths should stay in the playable node corridor, not detour around map edges")
                .isEmpty();
    }

    @Test
    void defaultTaskSupplyMatchesCurrentMapGameplayRoutePlan() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertRouteForwardTaskPlan(ruleSet, "ROAD", Arrays.asList("S03", "S07", "S09"), 90);
        assertRouteForwardTaskPlan(ruleSet, "WATER", Arrays.asList("S04", "S09", "S10"), 90);
        assertRouteForwardTaskPlan(ruleSet, "MOUNTAIN", Arrays.asList("S06", "S08", "S10"), 90);

        assertAdvancedRouteTaskPlan(ruleSet, "ROAD", Arrays.asList("S03", "S07", "S09", "S13"));
        assertAdvancedRouteTaskPlan(ruleSet, "WATER", Arrays.asList("S04", "S09", "S10", "S13"));
        assertAdvancedRouteTaskPlan(ruleSet, "MOUNTAIN", Arrays.asList("S06", "S08", "S10", "S11"));
    }

    @Test
    void defaultTaskRefreshScheduleIncludesLateSupplementBeforeRush() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);

        assertThat(ruleSet.getTasks().getMaxInstances()).isEqualTo(18);
        assertThat(ruleSet.getTasks().getMaxActive()).isEqualTo(10);
        assertThat(ruleSet.getTasks().getSupplementCheckIntervalRound()).isEqualTo(30);
        assertThat(ruleSet.getTasks().getSupplementMinActiveTasks()).isEqualTo(6);
        assertThat(ruleSet.getTasks().getMaxSupplementTasksPerCheck()).isEqualTo(1);
        assertThat(ruleSet.getTasks().getMaxSupplementTasks()).isEqualTo(6);
        assertThat(ruleSet.getTasks().getSupplementExpireRound()).isEqualTo(180);
        assertThat(ruleSet.getTasks().getSupplementBeforeRushRoundBuffer()).isEqualTo(60);
        assertThat(ruleSet.getTasks().getCatchUpTaskScoreBands()).containsExactly(60, 90, 110);
        assertThat(ruleSet.getTasks().getRefreshes())
                .extracting(refresh -> refresh.getRound() + ":" + refresh.getCount() + ":"
                        + refresh.getExpireRound() + ":" + String.join("|", refresh.getRouteBuckets()))
                .contains("360:3:180:ROAD|WATER|MOUNTAIN");
    }

    @Test
    void routeTaskBucketsKeepLateNodesDifferentiatedAcrossRoutes() {
        LycheeRuleSet ruleSet = JsonUtils.readObject("classpath:lychee-rule-set.json", LycheeRuleSet.class);
        Map<String, List<String>> buckets = ruleSet.getTasks().getRouteTaskBuckets();
        Set<String> allNodes = new HashSet<>();
        buckets.values().forEach(allNodes::addAll);

        for (String nodeId : allNodes) {
            long ownerCount = buckets.values().stream()
                    .filter(nodes -> nodes.contains(nodeId))
                    .count();
            assertThat(ownerCount)
                    .describedAs("task node %s should not belong to all three route buckets", nodeId)
                    .isLessThan(3);
        }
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

    private List<String> resourceSignatures(List<LycheeRuleSet.ResourceStock> resources) {
        return resources.stream()
                .map(resource -> resource.getNodeId() + ":" + resource.getResourceType()
                        + ":" + resource.getCount() + ":" + resource.getClaimRound())
                .collect(java.util.stream.Collectors.toList());
    }

    private List<String> processNodeSignatures(List<LycheeRuleSet.ProcessNodeRule> processNodes) {
        return processNodes.stream()
                .map(processNode -> processNode.getNodeId() + ":" + processNode.getProcessType()
                        + ":" + processNode.getProcessRound() + ":" + processNode.isCanWindow())
                .collect(java.util.stream.Collectors.toList());
    }

    private Map<String, List<String>> taskCandidates(LycheeRuleSet ruleSet) {
        Map<String, List<String>> candidates = new HashMap<>();
        ruleSet.getTasks().getTemplates().forEach(template ->
                candidates.put(template.getTaskTemplateId(), template.getCandidateNodeIds()));
        return candidates;
    }

    private String nodePairKey(GameMapEdge edge) {
        List<String> endpoints = Arrays.asList(edge.getFromNodeId(), edge.getToNodeId());
        endpoints.sort(String::compareTo);
        return endpoints.get(0) + "-" + endpoints.get(1);
    }

    private Map<String, List<RoutePoint>> routePathsByEdgeId(GameStartMap map) {
        Map<String, List<RoutePoint>> pathsByEdgeId = new HashMap<>();
        for (Object rawPath : map.getRoutePaths()) {
            JSONObject path = (JSONObject) rawPath;
            JSONArray rawPoints = path.getJSONArray("points");
            List<RoutePoint> points = new ArrayList<>();
            for (int i = 0; i < rawPoints.size(); i++) {
                Object rawPoint = rawPoints.get(i);
                if (rawPoint instanceof JSONArray) {
                    JSONArray point = (JSONArray) rawPoint;
                    points.add(new RoutePoint(point.getDoubleValue(0), point.getDoubleValue(1)));
                } else {
                    JSONObject point = (JSONObject) rawPoint;
                    points.add(new RoutePoint(point.getDoubleValue("x"), point.getDoubleValue("y")));
                }
            }
            pathsByEdgeId.put(path.getString("edgeId"), points);
        }
        return pathsByEdgeId;
    }

    private void collectUnexpectedRoutePathOverlaps(GameMapEdge branch, GameMapEdge mainEdge,
                                                    Map<String, List<RoutePoint>> routePaths,
                                                    List<String> unexpectedOverlaps) {
        List<RoutePoint> branchPath = routePaths.get(branch.getEdgeId());
        List<RoutePoint> mainPath = routePaths.get(mainEdge.getEdgeId());
        for (int i = 0; i < branchPath.size() - 1; i++) {
            for (int j = 0; j < mainPath.size() - 1; j++) {
                RouteSegment branchSegment = new RouteSegment(branchPath.get(i), branchPath.get(i + 1));
                RouteSegment mainSegment = new RouteSegment(mainPath.get(j), mainPath.get(j + 1));
                if (segmentsOverlap(branchSegment, mainSegment)) {
                    unexpectedOverlaps.add(branch.getEdgeId() + " overlaps " + mainEdge.getEdgeId()
                            + " at segments " + i + "/" + j);
                }
            }
        }
    }

    private void collectUnexpectedRoutePathCrossings(GameMapEdge branch, GameMapEdge edge,
                                                     Map<String, List<RoutePoint>> routePaths,
                                                     List<String> unexpectedCrossings) {
        List<RoutePoint> branchPath = routePaths.get(branch.getEdgeId());
        List<RoutePoint> otherPath = routePaths.get(edge.getEdgeId());
        Set<RoutePoint> allowedTouchPoints = new HashSet<>();
        allowedTouchPoints.add(branchPath.get(0));
        allowedTouchPoints.add(branchPath.get(branchPath.size() - 1));
        for (int i = 0; i < branchPath.size() - 1; i++) {
            for (int j = 0; j < otherPath.size() - 1; j++) {
                RouteSegment branchSegment = new RouteSegment(branchPath.get(i), branchPath.get(i + 1));
                RouteSegment otherSegment = new RouteSegment(otherPath.get(j), otherPath.get(j + 1));
                if (segmentsIntersect(branchSegment, otherSegment)
                        && !isAllowedEndpointTouch(branchSegment, otherSegment, allowedTouchPoints)) {
                    unexpectedCrossings.add(branch.getEdgeId() + " crosses " + edge.getEdgeId()
                            + " at segments " + i + "/" + j);
                }
            }
        }
    }

    private boolean isAllowedEndpointTouch(RouteSegment branchSegment, RouteSegment otherSegment,
                                           Set<RoutePoint> allowedTouchPoints) {
        Set<RoutePoint> sharedEndpoints = new HashSet<>(Arrays.asList(branchSegment.from, branchSegment.to));
        sharedEndpoints.retainAll(Arrays.asList(otherSegment.from, otherSegment.to));
        return sharedEndpoints.size() == 1 && allowedTouchPoints.contains(sharedEndpoints.iterator().next());
    }

    private boolean segmentsOverlap(RouteSegment first, RouteSegment second) {
        if (!isZero(orientation(first.from, first.to, second.from))
                || !isZero(orientation(first.from, first.to, second.to))) {
            return false;
        }
        if (Math.abs(first.from.x - first.to.x) >= Math.abs(first.from.y - first.to.y)) {
            return projectionOverlap(first.from.x, first.to.x, second.from.x, second.to.x);
        }
        return projectionOverlap(first.from.y, first.to.y, second.from.y, second.to.y);
    }

    private boolean projectionOverlap(double firstStart, double firstEnd, double secondStart, double secondEnd) {
        double firstMin = Math.min(firstStart, firstEnd);
        double firstMax = Math.max(firstStart, firstEnd);
        double secondMin = Math.min(secondStart, secondEnd);
        double secondMax = Math.max(secondStart, secondEnd);
        return Math.min(firstMax, secondMax) - Math.max(firstMin, secondMin) > 0.000001D;
    }

    private boolean segmentsIntersect(RouteSegment first, RouteSegment second) {
        double firstTurnA = orientation(first.from, first.to, second.from);
        double firstTurnB = orientation(first.from, first.to, second.to);
        double secondTurnA = orientation(second.from, second.to, first.from);
        double secondTurnB = orientation(second.from, second.to, first.to);
        if (isZero(firstTurnA) && onSegment(first.from, first.to, second.from)) {
            return true;
        }
        if (isZero(firstTurnB) && onSegment(first.from, first.to, second.to)) {
            return true;
        }
        if (isZero(secondTurnA) && onSegment(second.from, second.to, first.from)) {
            return true;
        }
        if (isZero(secondTurnB) && onSegment(second.from, second.to, first.to)) {
            return true;
        }
        return (firstTurnA > 0) != (firstTurnB > 0) && (secondTurnA > 0) != (secondTurnB > 0);
    }

    private double orientation(RoutePoint first, RoutePoint second, RoutePoint third) {
        return (second.x - first.x) * (third.y - first.y) - (second.y - first.y) * (third.x - first.x);
    }

    private boolean onSegment(RoutePoint first, RoutePoint second, RoutePoint target) {
        return target.x >= Math.min(first.x, second.x) && target.x <= Math.max(first.x, second.x)
                && target.y >= Math.min(first.y, second.y) && target.y <= Math.max(first.y, second.y);
    }

    private boolean isZero(double value) {
        return Math.abs(value) < 0.000001D;
    }

    private static final class RouteSegment {
        private final RoutePoint from;
        private final RoutePoint to;

        private RouteSegment(RoutePoint from, RoutePoint to) {
            this.from = from;
            this.to = to;
        }
    }

    private static final class RoutePoint {
        private final double x;
        private final double y;

        private RoutePoint(double x, double y) {
            this.x = x;
            this.y = y;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof RoutePoint)) {
                return false;
            }
            RoutePoint that = (RoutePoint) other;
            return Double.compare(x, that.x) == 0 && Double.compare(y, that.y) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(x, y);
        }

        @Override
        public String toString() {
            return "(" + x + "," + y + ")";
        }
    }

    private void assertRouteForwardTaskPlan(LycheeRuleSet ruleSet, String routeBucket, List<String> forwardNodeIds,
                                            int expectedScore) {
        int totalScore = sumBestDistinctTaskScore(ruleSet, routeBucket, forwardNodeIds, true);
        assertThat(totalScore)
                .describedAs("%s route should expose the current configured raw task score", routeBucket)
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
