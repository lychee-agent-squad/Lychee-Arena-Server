package com.huawei.game.Game;

import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 根据规则配置初始化回合态状态。
 */
class LycheeMatchInitializer {

    /**
     * 生成初始 MatchState：节点、资源、障碍、天气事件。
     */
    LycheeMatchState initMatchState(GameContext gameContext, GameStartMap map) {
        LycheeRuleSet ruleSet = LycheeGameRoleKeeper.ruleSet(gameContext);
        validateRuleReferences(ruleSet, map);
        LycheeMatchState matchState = new LycheeMatchState();
        for (GameMapNode node : map.getNodes()) {
            LycheeNodeState nodeState = LycheeNodeState.fromNode(node);
            matchState.getNodes().put(node.getNodeId(), nodeState);
        }
        seedProcessNodes(ruleSet, matchState);
        for (LycheeRuleSet.ResourceStock resource : ruleSet.getResources()) {
            seedResource(matchState, resource.getNodeId(), resource.getResourceType(), resource.getCount());
        }
        seedObstacles(gameContext, matchState);
        for (LycheeRuleSet.WeatherRule weatherRule : buildWeatherEvents(gameContext)) {
            LycheeWeatherEvent event = new LycheeWeatherEvent();
            event.setWeatherId(weatherRule.getWeatherId());
            event.setType(weatherRule.getType());
            event.setRegion(weatherRegion(weatherRule));
            event.setStartRound(weatherRule.getStartRound());
            event.setDurationRound(weatherRule.getDurationRound());
            event.setFreshnessMultiplier(weatherRule.getFreshnessMultiplier());
            event.setRouteCostMultiplier(weatherRule.getRouteCostMultiplier());
            event.setProcessRoundAdd(weatherRule.getProcessRoundAdd());
            matchState.getWeatherEvents().add(event);
        }
        return matchState;
    }

    /**
     * 校验规则配置引用的站点是否存在于当前地图。
     *
     * <p>资源、处理站、任务、安全区等配置由 lychee-rule-set.json 承载；这里在开局前统一校验，
     * 避免配置写错后被初始化逻辑静默跳过。</p>
     */
    private void validateRuleReferences(LycheeRuleSet ruleSet, GameStartMap map) {
        Set<String> nodeIds = map.getNodes().stream()
                .map(GameMapNode::getNodeId)
                .collect(Collectors.toSet());
        for (LycheeRuleSet.ResourceStock resource : ruleSet.getResources()) {
            validateNodeReference(nodeIds, resource.getNodeId(), "rule resource node");
        }
        for (LycheeRuleSet.ProcessNodeRule processNode : ruleSet.getProcessNodes()) {
            validateNodeReference(nodeIds, processNode.getNodeId(), "rule process node");
        }
        for (LycheeRuleSet.TaskTemplateRule taskTemplate : ruleSet.getTasks().getTemplates()) {
            for (String candidateNodeId : taskTemplate.getCandidateNodeIds()) {
                validateNodeReference(nodeIds, candidateNodeId, "rule task candidate node");
            }
        }
        for (String candidateNodeId : ruleSet.getObstacles().getCandidateNodeIds()) {
            validateNodeReference(nodeIds, candidateNodeId, "rule obstacle candidate node");
        }
        for (String safeZoneNodeId : ruleSet.getSafety().getSafeZoneNodeIds()) {
            validateNodeReference(nodeIds, safeZoneNodeId, "rule safe zone node");
        }
        if (!ruleSet.getSafety().getSafeZoneNodeIds().isEmpty()) {
            validateNodeReference(nodeIds, ruleSet.getSafety().getReverifyNodeId(), "rule safety reverify node");
        }
        if (map.getGameplay() != null) {
            validateNodeReference(nodeIds, ruleSet.getRush().getTrigger().getGateNodeId(), "rule rush gate node");
            for (String excludedNodeId : ruleSet.getRush().getTrigger().getExcludedTriggerNodeIds()) {
                validateNodeReference(nodeIds, excludedNodeId, "rule rush excluded node");
            }
        }
    }

    /**
     * 校验单个站点引用。
     */
    private void validateNodeReference(Set<String> nodeIds, String nodeId, String source) {
        if (nodeId == null || nodeId.trim().isEmpty()) {
            return;
        }
        if (!nodeIds.contains(nodeId)) {
            throw new GameException(source + " not found in map: " + nodeId);
        }
    }

    /**
     * 写入规则定义的加工节点信息（加工类型、基础时长、是否可窗口）。
     */
    private void seedProcessNodes(LycheeRuleSet ruleSet, LycheeMatchState matchState) {
        for (LycheeRuleSet.ProcessNodeRule processNodeRule : ruleSet.getProcessNodes()) {
            LycheeNodeState nodeState = matchState.getNodes().get(processNodeRule.getNodeId());
            if (nodeState == null) {
                continue;
            }
            nodeState.setProcessType(processNodeRule.getProcessType());
            nodeState.setProcessRound(processNodeRule.getProcessRound());
            nodeState.setCanWindow(processNodeRule.isCanWindow());
        }
    }

    /**
     * 生成天气事件序列：
     *
     * - 使用天气策略中的窗口进行轮数切片；
     * - 基于 seed 与窗口索引选择天气类型；
     * - 将模板参数拷贝到具体事件并按起始回合排序。
     */
    private List<LycheeRuleSet.WeatherRule> buildWeatherEvents(GameContext gameContext) {
        LycheeRuleSet ruleSet = LycheeGameRoleKeeper.ruleSet(gameContext);
        LycheeRuleSet.WeatherPolicy policy = ruleSet.getWeatherPolicy();
        if (policy.getPool().isEmpty() || policy.getWindows().isEmpty()) {
            validateNoOverlappingWeatherEvents(ruleSet.getWeatherEvents());
            return ruleSet.getWeatherEvents();
        }
        Map<String, LycheeRuleSet.WeatherRule> templatesByType = ruleSet.getWeatherEvents()
                .stream()
                .filter(template -> template.getType() != null)
                .collect(Collectors.toMap(
                        LycheeRuleSet.WeatherRule::getType,
                        template -> template,
                        (left, right) -> left,
                        LinkedHashMap::new));
        List<LycheeRuleSet.WeatherRule> generated = new ArrayList<>();
        String previousType = null;
        long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
        List<String> weatherSequence = weatherSequence(policy, seed, policy.getWindows().size());
        for (int i = 0; i < policy.getWindows().size(); i++) {
            LycheeRuleSet.WeatherWindow window = policy.getWindows().get(i);
            String weatherType = weatherSequence.get(i);
            previousType = weatherType;
            LycheeRuleSet.WeatherRule template = templatesByType.get(weatherType);
            LycheeRuleSet.WeatherRule generatedRule = new LycheeRuleSet.WeatherRule();
            int eventIndex = window.getEventIndex() > 0 ? window.getEventIndex() : i + 1;
            generatedRule.setWeatherId(String.format("W_POLICY_%02d", eventIndex));
            generatedRule.setType(weatherType);
            generatedRule.setRegion(template == null ? defaultWeatherRegion(weatherType) : weatherRegion(template));
            generatedRule.setStartRound(weatherStartRound(seed, eventIndex, window));
            generatedRule.setDurationRound(Math.max(1, window.getDurationRound()));
            if (template != null) {
                generatedRule.setFreshnessMultiplier(template.getFreshnessMultiplier());
                generatedRule.setRouteCostMultiplier(new LinkedHashMap<>(template.getRouteCostMultiplier()));
                generatedRule.setProcessRoundAdd(new LinkedHashMap<>(template.getProcessRoundAdd()));
            }
            generated.add(generatedRule);
        }
        List<LycheeRuleSet.WeatherRule> result = generated.stream()
                .sorted(Comparator.comparingInt(LycheeRuleSet.WeatherRule::getStartRound))
                .collect(Collectors.toList());
        validateNoOverlappingWeatherEvents(result);
        return result;
    }

    private void validateNoOverlappingWeatherEvents(List<LycheeRuleSet.WeatherRule> weatherEvents) {
        if (weatherEvents == null || weatherEvents.size() <= 1) {
            return;
        }
        List<LycheeRuleSet.WeatherRule> sorted = weatherEvents.stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(LycheeRuleSet.WeatherRule::getStartRound))
                .collect(Collectors.toList());
        for (int i = 1; i < sorted.size(); i++) {
            LycheeRuleSet.WeatherRule previous = sorted.get(i - 1);
            LycheeRuleSet.WeatherRule current = sorted.get(i);
            int previousEndRound = previous.getStartRound() + Math.max(1, previous.getDurationRound());
            if (current.getStartRound() < previousEndRound) {
                throw new GameException("Weather events overlap: " + previous.getWeatherId()
                        + " and " + current.getWeatherId());
            }
        }
    }

    /** 按池内容生成不放回天气序列；默认池即 HOT、HOT、HEAVY_RAIN、MOUNTAIN_FOG 的固定局内组成。 */
    private List<String> weatherSequence(LycheeRuleSet.WeatherPolicy policy, long seed, int count) {
        List<String> sequence = new ArrayList<>();
        int batch = 0;
        while (sequence.size() < count) {
            List<String> shuffled = new ArrayList<>(policy.getPool());
            Collections.shuffle(shuffled, new java.util.Random(Objects.hash(seed, batch, "weatherComposition")));
            for (String weatherType : shuffled) {
                sequence.add(weatherType);
                if (sequence.size() >= count) {
                    break;
                }
            }
            batch++;
        }
        if (policy.isAvoidConsecutiveSame()) {
            sequence = avoidConsecutiveSame(sequence, seed);
        }
        return sequence;
    }

    private List<String> avoidConsecutiveSame(List<String> sequence, long seed) {
        if (!hasAdjacentSame(sequence)) {
            return sequence;
        }
        Map<String, Integer> remaining = new LinkedHashMap<>();
        for (String weatherType : sequence) {
            remaining.put(weatherType, remaining.getOrDefault(weatherType, 0) + 1);
        }
        if (!canAvoidAdjacentSame(remaining, sequence.size())) {
            throw new GameException("Weather policy can't avoid consecutive same weather with pool: " + sequence);
        }
        List<String> reordered = new ArrayList<>();
        String previousType = null;
        while (reordered.size() < sequence.size()) {
            String selected = selectNextNonRepeatingWeather(remaining, previousType, seed, reordered.size());
            if (selected == null) {
                throw new GameException("Weather policy can't avoid consecutive same weather with pool: " + sequence);
            }
            reordered.add(selected);
            remaining.put(selected, remaining.get(selected) - 1);
            previousType = selected;
        }
        return reordered;
    }

    private boolean hasAdjacentSame(List<String> sequence) {
        for (int i = 1; i < sequence.size(); i++) {
            if (Objects.equals(sequence.get(i - 1), sequence.get(i))) {
                return true;
            }
        }
        return false;
    }

    private boolean canAvoidAdjacentSame(Map<String, Integer> remaining, int slots) {
        int maxCount = remaining.values().stream().mapToInt(Integer::intValue).max().orElse(0);
        return maxCount <= (slots + 1) / 2;
    }

    private String selectNextNonRepeatingWeather(Map<String, Integer> remaining, String previousType, long seed, int index) {
        return remaining.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .filter(entry -> !Objects.equals(entry.getKey(), previousType))
                .map(Map.Entry::getKey)
                .filter(candidate -> canStillFinishAfterSelecting(remaining, candidate))
                .sorted(Comparator
                        .<String>comparingInt(weatherType -> remaining.get(weatherType))
                        .reversed()
                        .thenComparingLong(weatherType -> stableWeatherTypeRank(seed, index, weatherType)))
                .findFirst()
                .orElse(null);
    }

    private boolean canStillFinishAfterSelecting(Map<String, Integer> remaining, String selected) {
        remaining.put(selected, remaining.get(selected) - 1);
        boolean possible = canAvoidAdjacentSame(remaining, remaining.values().stream().mapToInt(Integer::intValue).sum());
        remaining.put(selected, remaining.get(selected) + 1);
        return possible;
    }

    private long stableWeatherTypeRank(long seed, int index, String weatherType) {
        return Objects.hash(seed, index, weatherType, "weatherNoRepeat");
    }

    /**
     * 按窗口策略选择天气类型：
     *
     * 使用哈希打散后取模，若禁止连刷则向后找可替代类型。
     */
    private String selectWeatherType(LycheeRuleSet.WeatherPolicy policy, long seed, int index, String previousType) {
        List<String> pool = policy.getPool();
        int selected = Math.floorMod(Objects.hash(seed, index, "weatherType"), pool.size());
        String weatherType = pool.get(selected);
        if (!policy.isAvoidConsecutiveSame() || previousType == null || !Objects.equals(previousType, weatherType)) {
            return weatherType;
        }
        for (int offset = 1; offset < pool.size(); offset++) {
            String candidate = pool.get((selected + offset) % pool.size());
            if (!Objects.equals(previousType, candidate)) {
                return candidate;
            }
        }
        return weatherType;
    }

    private String weatherRegion(LycheeRuleSet.WeatherRule weatherRule) {
        String region = weatherRule.getRegion();
        if (region != null && !region.trim().isEmpty()
                && (!"ALL".equals(region) || "HOT".equals(weatherRule.getType()))) {
            return weatherRule.getRegion();
        }
        return defaultWeatherRegion(weatherRule.getType());
    }

    private String defaultWeatherRegion(String weatherType) {
        if ("HEAVY_RAIN".equals(weatherType)) {
            return "WATER";
        }
        if ("MOUNTAIN_FOG".equals(weatherType)) {
            return "MOUNTAIN";
        }
        return "ALL";
    }

    /**
     * 计算窗口起始回合，支持窗口[min,max]参数。
     */
    private int weatherStartRound(long seed, int eventIndex, LycheeRuleSet.WeatherWindow window) {
        int min = Math.min(window.getStartMin(), window.getStartMax());
        int max = Math.max(window.getStartMin(), window.getStartMax());
        if (max <= min) {
            return min;
        }
        return min + Math.floorMod(Objects.hash(seed, eventIndex, "weatherStart"), max - min + 1);
    }

    /**
     * 设定某节点初始资源库存。
     */
    private void seedResource(LycheeMatchState matchState, String nodeId, String resourceType, int count) {
        LycheeNodeState nodeState = matchState.getNodes().get(nodeId);
        if (nodeState != null) {
            nodeState.getResourceStock().put(resourceType, count);
        }
    }

    /**
     * 按配置在候选节点上生成障碍，并固定障碍类型。
     */
    private void seedObstacles(GameContext gameContext, LycheeMatchState matchState) {
        LycheeRuleSet.ObstacleRules obstacleRules = LycheeGameRoleKeeper.ruleSet(gameContext).getObstacles();
        List<String> types = obstacleRules.getTypes();
        for (String nodeId : obstacleRules.getCandidateNodeIds()) {
            LycheeNodeState nodeState = matchState.getNodes().get(nodeId);
            if (nodeState == null) {
                continue;
            }
            nodeState.setHasObstacle(true);
            if (!types.isEmpty()) {
                long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
                int index = Math.floorMod(Objects.hash(seed, nodeId), types.size());
                nodeState.setObstacleType(types.get(index));
            }
        }
    }
}
