package com.huawei.game.Game;

import com.huawei.game.config.LycheeRuleSet;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Applies optional map_config.json gameplay bindings to the runtime rule set.
 */
final class LycheeMapGameplayApplier {
    private static final String RUSH_TASK_TEMPLATE_ID = "T09";
    private static final String VERIFY_PROCESS_TYPE = "VERIFY";

    private LycheeMapGameplayApplier() {
    }

    static void apply(GameStartMap map, LycheeRuleSet ruleSet) {
        if (map == null || ruleSet == null || map.getGameplay() == null) {
            return;
        }
        GameStartMap.GameplayConfig gameplay = map.getGameplay();
        GameStartMap.GameplayRoles roles = gameplay.getRoles();
        applyRolesToMap(map, roles);
        applyRoleBindings(ruleSet, roles);

        List<LycheeRuleSet.ResourceStock> resources = safeList(gameplay.getResources());
        if (!resources.isEmpty()) {
            ruleSet.setResources(new ArrayList<>(resources));
        }

        List<LycheeRuleSet.ProcessNodeRule> processNodes = safeList(gameplay.getProcessNodes());
        if (!processNodes.isEmpty()) {
            ruleSet.setProcessNodes(new ArrayList<>(processNodes));
        } else {
            applyGateProcessFallback(ruleSet, roles);
        }

        Set<String> overriddenTaskTemplateIds = applyTaskCandidates(ruleSet, gameplay.getTaskCandidates());
        applyRushTaskFallback(ruleSet, roles, overriddenTaskTemplateIds);

        List<String> obstacleCandidateNodeIds = safeList(gameplay.getObstacleCandidateNodeIds());
        if (!obstacleCandidateNodeIds.isEmpty()) {
            ruleSet.getObstacles().setCandidateNodeIds(new ArrayList<>(obstacleCandidateNodeIds));
        }
    }

    private static void applyRolesToMap(GameStartMap map, GameStartMap.GameplayRoles roles) {
        if (roles == null || map.getNodes() == null) {
            return;
        }
        String startNodeId = roles.getStartNodeId();
        Set<String> terminalNodeIds = new HashSet<>(safeList(roles.getTerminalNodeIds()));
        for (GameMapNode node : map.getNodes()) {
            if (hasText(startNodeId)) {
                node.setStart(Objects.equals(startNodeId, node.getNodeId()));
            }
            if (!terminalNodeIds.isEmpty()) {
                node.setTerminal(terminalNodeIds.contains(node.getNodeId()));
            }
        }
    }

    private static void applyRoleBindings(LycheeRuleSet ruleSet, GameStartMap.GameplayRoles roles) {
        if (roles == null) {
            return;
        }
        String gateNodeId = roles.getGateNodeId();
        if (hasText(gateNodeId)) {
            ruleSet.getRush().getTrigger().setGateNodeId(gateNodeId);
        }
        List<String> rushExcludedNodeIds = safeList(roles.getRushExcludedNodeIds());
        if (!rushExcludedNodeIds.isEmpty()) {
            ruleSet.getRush().getTrigger().setExcludedTriggerNodeIds(new ArrayList<>(rushExcludedNodeIds));
        }

        List<String> safeZoneNodeIds = safeList(roles.getSafeZoneNodeIds());
        if (safeZoneNodeIds.isEmpty()) {
            safeZoneNodeIds = safeList(roles.getTerminalNodeIds());
        }
        if (!safeZoneNodeIds.isEmpty()) {
            ruleSet.getSafety().setSafeZoneNodeIds(new ArrayList<>(safeZoneNodeIds));
        }

        String reverifyNodeId = hasText(roles.getReverifyNodeId()) ? roles.getReverifyNodeId() : gateNodeId;
        if (hasText(reverifyNodeId)) {
            ruleSet.getSafety().setReverifyNodeId(reverifyNodeId);
        }
    }

    private static void applyGateProcessFallback(LycheeRuleSet ruleSet, GameStartMap.GameplayRoles roles) {
        if (roles == null || !hasText(roles.getGateNodeId())) {
            return;
        }
        for (LycheeRuleSet.ProcessNodeRule processNode : ruleSet.getProcessNodes()) {
            if (processNode != null && VERIFY_PROCESS_TYPE.equals(processNode.getProcessType())) {
                processNode.setNodeId(roles.getGateNodeId());
            }
        }
    }

    private static Set<String> applyTaskCandidates(LycheeRuleSet ruleSet, Map<String, List<String>> taskCandidates) {
        if (taskCandidates == null || taskCandidates.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> overriddenTaskTemplateIds = new HashSet<>();
        for (Map.Entry<String, List<String>> entry : taskCandidates.entrySet()) {
            if (!hasText(entry.getKey()) || safeList(entry.getValue()).isEmpty()) {
                continue;
            }
            updateTaskCandidate(ruleSet, entry.getKey(), entry.getValue());
            overriddenTaskTemplateIds.add(entry.getKey());
        }
        return overriddenTaskTemplateIds;
    }

    private static void applyRushTaskFallback(LycheeRuleSet ruleSet, GameStartMap.GameplayRoles roles,
                                              Set<String> overriddenTaskTemplateIds) {
        if (roles == null || !hasText(roles.getGateNodeId())
                || overriddenTaskTemplateIds.contains(RUSH_TASK_TEMPLATE_ID)) {
            return;
        }
        updateTaskCandidate(ruleSet, RUSH_TASK_TEMPLATE_ID, Collections.singletonList(roles.getGateNodeId()));
    }

    private static void updateTaskCandidate(LycheeRuleSet ruleSet, String taskTemplateId, List<String> nodeIds) {
        for (LycheeRuleSet.TaskTemplateRule template : ruleSet.getTasks().getTemplates()) {
            if (template != null && Objects.equals(taskTemplateId, template.getTaskTemplateId())) {
                template.setCandidateNodeIds(new ArrayList<>(safeList(nodeIds)));
            }
        }
    }

    private static <T> List<T> safeList(List<T> values) {
        return values == null ? Collections.emptyList() : values;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
