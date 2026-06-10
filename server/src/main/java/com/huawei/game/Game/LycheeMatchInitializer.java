package com.huawei.game.Game;

import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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
        for (int i = 0; i < policy.getWindows().size(); i++) {
            LycheeRuleSet.WeatherWindow window = policy.getWindows().get(i);
            String weatherType = selectWeatherType(policy, seed, i, previousType);
            previousType = weatherType;
            LycheeRuleSet.WeatherRule template = templatesByType.get(weatherType);
            LycheeRuleSet.WeatherRule generatedRule = new LycheeRuleSet.WeatherRule();
            int eventIndex = window.getEventIndex() > 0 ? window.getEventIndex() : i + 1;
            generatedRule.setWeatherId(String.format("W_POLICY_%02d", eventIndex));
            generatedRule.setType(weatherType);
            generatedRule.setStartRound(weatherStartRound(seed, eventIndex, window));
            generatedRule.setDurationRound(Math.max(1, window.getDurationRound()));
            if (template != null) {
                generatedRule.setFreshnessMultiplier(template.getFreshnessMultiplier());
                generatedRule.setRouteCostMultiplier(new LinkedHashMap<>(template.getRouteCostMultiplier()));
                generatedRule.setProcessRoundAdd(new LinkedHashMap<>(template.getProcessRoundAdd()));
            }
            generated.add(generatedRule);
        }
        return generated.stream()
                .sorted(Comparator.comparingInt(LycheeRuleSet.WeatherRule::getStartRound))
                .collect(Collectors.toList());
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
