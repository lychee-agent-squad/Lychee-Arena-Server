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

class LycheeTaskCompletionRuleTest extends LycheeGameplayRuleTestSupport {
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
        assertThat(target.getResidualPassTaxRound()).isZero();
        assertThat(target.getObstacleResidue()).isNull();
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
}
