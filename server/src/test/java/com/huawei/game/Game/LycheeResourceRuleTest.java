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

class LycheeResourceRuleTest extends LycheeGameplayRuleTestSupport {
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
    void multipleScoutMarkersOnSameNodeAreConsumedOneAtATime() {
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
        red.getResources().put("INTEL", 2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("INTEL")
                .targetNodeId("S04")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 2, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("INTEL")
                .targetNodeId("S04")
                .build());
        appendWait(context, 2, 2002);
        playRound(context);
        nextRound(context);

        appendMain(context, 3, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 3, 2002);
        playRound(context);
        assertThat(red.getProcessTotalRound()).isEqualTo(3);
        nextRound(context);

        for (int round = 4; round <= 5; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        appendMain(context, 6, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 6, 2002);
        playRound(context);

        assertThat(red.getProcessTotalRound()).isEqualTo(3);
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
    void horseResourceUsedWhileMovingAppliesToThisRoundProgress() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S01");
        red.setNextNodeId("S02");
        red.setRouteEdgeId("E01");
        red.setRouteType("ROAD");
        red.setEdgeTotalMs(2000);
        red.setState("MOVING");
        red.getResources().put("FAST_HORSE", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.USE_RESOURCE)
                .resourceType("FAST_HORSE")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getResources()).containsEntry("FAST_HORSE", 0);
        assertThat(red.getEdgeProgressMs()).isEqualTo(1200);
        assertThat(red.getBuffs()).anySatisfy(buff -> assertThat(buff.getType()).isEqualTo("FAST_HORSE"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("MOVE_PROGRESS");
                    assertThat(event.getPayload()).containsEntry("edgeProgressMs", 1200);
                })
                .noneSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "MOVING_ACTION_FORBIDDEN"));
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
}
