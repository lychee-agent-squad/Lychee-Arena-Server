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

class LycheeTaskRefreshRuleTest extends LycheeGameplayRuleTestSupport {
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
    void taskRefreshRetriesOtherTemplatesInsideSameRouteBucketWhenFirstTemplateCannotSpawn() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        ruleSet.getTasks().getRefreshes().add(taskRefresh(1, 1, 240));
        ruleSet.getTasks().getRefreshes().get(0).getRouteBuckets().add("ROAD");
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_BLOCKED", "CLEAR_OBSTACLE",
                "S03", 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_FALLBACK", "PASS_NODE",
                "S07", 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .singleElement()
                .satisfies(task -> {
                    assertThat(task.getTaskId()).isEqualTo("T_001");
                    assertThat(task.getTaskTemplateId()).isEqualTo("T_FALLBACK");
                    assertThat(task.getNodeId()).isEqualTo("S07");
                    assertThat(task.getRouteBucket()).isEqualTo("ROAD");
                });
    }

    @Test
    void failedRouteBucketRefreshDoesNotConsumeTaskSequenceForLaterBuckets() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Collections.singletonList("S03"));
        ruleSet.getTasks().getRouteTaskBuckets().put("WATER", Collections.singletonList("S04"));
        LycheeRuleSet.TaskRefreshRule refresh = taskRefresh(1, 2, 240);
        refresh.getRouteBuckets().addAll(Arrays.asList("ROAD", "WATER"));
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_BLOCKED", "CLEAR_OBSTACLE",
                "S03", 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_WATER", "CLAIM_TASK",
                "S04", 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .singleElement()
                .satisfies(task -> {
                    assertThat(task.getTaskId()).isEqualTo("T_001");
                    assertThat(task.getTaskTemplateId()).isEqualTo("T_WATER");
                    assertThat(task.getRouteBucket()).isEqualTo("WATER");
                });
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTaskSequence()).isEqualTo(1);
    }

    @Test
    void failedRouteBucketRefreshIsCarriedToNextScheduledRefresh() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(4);
        ruleSet.getTasks().setMaxInstances(4);
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Collections.singletonList("S07"));
        ruleSet.getTasks().getRouteTaskBuckets().put("WATER", Collections.singletonList("S04"));
        LycheeRuleSet.TaskRefreshRule firstRefresh = taskRefresh(1, 1, 240);
        firstRefresh.getRouteBuckets().add("ROAD");
        LycheeRuleSet.TaskRefreshRule secondRefresh = taskRefresh(2, 1, 240);
        secondRefresh.getRouteBuckets().add("WATER");
        ruleSet.getTasks().getRefreshes().add(firstRefresh);
        ruleSet.getTasks().getRefreshes().add(secondRefresh);
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_ROAD_BLOCKED", "CLEAR_OBSTACLE",
                "S07", 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_WATER", "CLAIM_TASK",
                "S04", 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        LycheeMatchState matchState = context.getRequiredBean(LycheeMatchState.class);
        assertThat(matchState.getTasks()).isEmpty();
        assertThat(matchState.getTaskRefreshDebtByBucket()).containsEntry("ROAD", 1);

        nextRound(context);
        matchState.getNodes().get("S07").setHasObstacle(true);
        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(matchState.getTaskRefreshDebtByBucket()).isEmpty();
        assertThat(matchState.getTasks())
                .extracting(LycheeTaskState::getRouteBucket)
                .containsExactly("ROAD", "WATER");
        assertThat(matchState.getTasks())
                .extracting(LycheeTaskState::getTaskId)
                .containsExactly("T_001", "T_002");
    }

    @Test
    void taskRefreshRotatesCandidateNodesAcrossBatchesInsideRouteBucket() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        LycheeRuleSet.TaskRefreshRule firstRefresh = taskRefresh(1, 1, 240);
        firstRefresh.getRouteBuckets().add("ROAD");
        LycheeRuleSet.TaskRefreshRule secondRefresh = taskRefresh(2, 1, 240);
        secondRefresh.getRouteBuckets().add("ROAD");
        ruleSet.getTasks().getRefreshes().add(firstRefresh);
        ruleSet.getTasks().getRefreshes().add(secondRefresh);
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_ROAD", "PASS_NODE",
                Arrays.asList("S03", "S07"), 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);
        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .extracting(LycheeTaskState::getNodeId)
                .containsExactly("S03", "S07");
    }

    @Test
    void supplementalRefreshCreatesOneTaskWhenSupplyLowAndPlayersNeedTaskScore() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(6);
        ruleSet.getTasks().setMaxInstances(6);
        ruleSet.getTasks().setSupplementCheckIntervalRound(30);
        ruleSet.getTasks().setSupplementMinActiveTasks(6);
        ruleSet.getTasks().setMaxSupplementTasksPerCheck(1);
        ruleSet.getTasks().setMaxSupplementTasks(2);
        ruleSet.getTasks().setSupplementExpireRound(120);
        ruleSet.getTasks().getCatchUpTaskScoreBands().addAll(Arrays.asList(60, 90, 110));
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        ruleSet.getTasks().getRouteTaskBuckets().put("WATER", Arrays.asList("S04", "S05"));
        ruleSet.getTasks().getRouteTaskBuckets().put("MOUNTAIN", Arrays.asList("S06", "S08"));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TR", "PASS_NODE",
                Arrays.asList("S03", "S07"), 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TW", "CLAIM_TASK",
                Arrays.asList("S04", "S05"), 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TM", "PASS_NODE",
                Arrays.asList("S06", "S08"), 6, 30));
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setTaskScore(75);
        context.getRequiredBean(LycheeTeamState.class, 2002).setTaskScore(120);

        playWaitRounds(context, 1, 29);
        appendWait(context, 30, 1001);
        appendWait(context, 30, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .hasSize(1);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTaskSupplementRefreshCount()).isEqualTo(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_REFRESH");
                    assertThat(event.getPayload()).containsEntry("supplement", true);
                });
    }

    @Test
    void supplementalRefreshIgnoresUnavailableTasksWhenChoosingRouteBucket() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(6);
        ruleSet.getTasks().setMaxInstances(6);
        ruleSet.getTasks().setSupplementCheckIntervalRound(30);
        ruleSet.getTasks().setSupplementMinActiveTasks(6);
        ruleSet.getTasks().setMaxSupplementTasksPerCheck(1);
        ruleSet.getTasks().setMaxSupplementTasks(2);
        ruleSet.getTasks().setSupplementExpireRound(120);
        ruleSet.getTasks().getCatchUpTaskScoreBands().addAll(Arrays.asList(60, 90, 110));
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        ruleSet.getTasks().getRouteTaskBuckets().put("WATER", Arrays.asList("S04", "S05"));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TR", "PASS_NODE",
                Arrays.asList("S03", "S07"), 3, 30));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TW", "CLAIM_TASK",
                Arrays.asList("S04", "S05"), 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTaskState protectedRoadTask = addTask(context, ruleSet.getTasks().getTemplates().get(0),
                "TASK_PROTECTED_ROAD", "S03", 1, 120);
        protectedRoadTask.setRouteBucket("ROAD");
        protectedRoadTask.setProtectionPlayerId(1001);
        context.getRequiredBean(LycheeTeamState.class, 1001).setTaskScore(75);
        context.getRequiredBean(LycheeTeamState.class, 2002).setTaskScore(120);

        playWaitRounds(context, 1, 29);
        appendWait(context, 30, 1001);
        appendWait(context, 30, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .filteredOn(task -> task.getTaskId().startsWith("T_"))
                .singleElement()
                .satisfies(task -> {
                    assertThat(task.getRouteBucket()).isEqualTo("ROAD");
                    assertThat(task.getNodeId()).isEqualTo("S07");
                });
    }

    @Test
    void supplementalRefreshDoesNotRunWhenTaskSupplyAndScoresAreAlreadyHealthy() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(6);
        ruleSet.getTasks().setMaxInstances(6);
        ruleSet.getTasks().setSupplementCheckIntervalRound(30);
        ruleSet.getTasks().setSupplementMinActiveTasks(0);
        ruleSet.getTasks().setMaxSupplementTasksPerCheck(1);
        ruleSet.getTasks().setMaxSupplementTasks(2);
        ruleSet.getTasks().getCatchUpTaskScoreBands().addAll(Arrays.asList(60, 90, 110));
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        ruleSet.getTasks().getTemplates().add(taskTemplate("TR", "PASS_NODE",
                Arrays.asList("S03", "S07"), 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setTaskScore(120);
        context.getRequiredBean(LycheeTeamState.class, 2002).setTaskScore(120);

        playWaitRounds(context, 1, 29);
        appendWait(context, 30, 1001);
        appendWait(context, 30, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).isEmpty();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTaskSupplementRefreshCount()).isZero();
    }

    @Test
    void completedSupplementalTaskDoesNotConsumeFutureScheduledRefreshCapacity() {
        GameContext context = createContext(defaultConfig(), balancedRouteMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().setSupplementCheckIntervalRound(30);
        ruleSet.getTasks().setSupplementMinActiveTasks(1);
        ruleSet.getTasks().setMaxSupplementTasksPerCheck(1);
        ruleSet.getTasks().setMaxSupplementTasks(1);
        ruleSet.getTasks().setSupplementExpireRound(120);
        ruleSet.getTasks().getCatchUpTaskScoreBands().addAll(Arrays.asList(60, 90, 110));
        ruleSet.getTasks().getRouteTaskBuckets().put("ROAD", Arrays.asList("S03", "S07"));
        LycheeRuleSet.TaskRefreshRule scheduledRefresh = taskRefresh(40, 1, 120);
        scheduledRefresh.getRouteBuckets().add("ROAD");
        ruleSet.getTasks().getRefreshes().add(scheduledRefresh);
        ruleSet.getTasks().getTemplates().add(taskTemplate("TR", "PASS_NODE",
                Arrays.asList("S03", "S07"), 3, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        playWaitRounds(context, 1, 29);
        appendWait(context, 30, 1001);
        appendWait(context, 30, 2002);
        playRound(context);

        LycheeTaskState supplementalTask = context.getRequiredBean(LycheeMatchState.class).getTasks().get(0);
        supplementalTask.setActive(false);
        supplementalTask.setCompleted(true);
        nextRound(context);
        playWaitRounds(context, 31, 39);
        appendWait(context, 40, 1001);
        appendWait(context, 40, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .filteredOn(LycheeTaskState::isActive)
                .singleElement()
                .satisfies(task -> {
                    assertThat(task.getTaskId()).isEqualTo("T_002");
                    assertThat(task.getNodeId()).isEqualTo("S07");
                });
    }

    @Test
    void taskRefreshPrefersNoResourceFallbackWhenRequiredResourceTaskIsNotCurrentlyActionable() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().setMaxActive(2);
        ruleSet.getTasks().setMaxInstances(2);
        ruleSet.getTasks().getRouteTaskBuckets().put("WATER", Arrays.asList("S09", "S10"));
        LycheeRuleSet.TaskRefreshRule refresh = taskRefresh(1, 1, 120);
        refresh.getRouteBuckets().add("WATER");
        ruleSet.getTasks().getRefreshes().add(refresh);
        LycheeRuleSet.TaskTemplateRule horseTask = taskTemplate("T06", "CLAIM_TASK", "S09", 3, 30);
        horseTask.getRequiredResourceTypes().addAll(Arrays.asList("FAST_HORSE", "SHORT_HORSE"));
        ruleSet.getTasks().getTemplates().add(horseTask);
        ruleSet.getTasks().getTemplates().add(taskTemplate("T02", "STATION_PROCESS", "S10", 4, 30));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .singleElement()
                .satisfies(task -> {
                    assertThat(task.getTaskTemplateId()).isEqualTo("T02");
                    assertThat(task.getNodeId()).isEqualTo("S10");
                });
    }

    @Test
    void taskRefreshTreatsArrivalDiffAsSoftScoreWhenOnlyCandidateIsReachable() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getTasks().setMaxActive(1);
        ruleSet.getTasks().setMaxInstances(1);
        ruleSet.getTasks().setMaxTheoreticalArrivalDiffRound(2);
        ruleSet.getTasks().getRefreshes().clear();
        LycheeRuleSet.TaskRefreshRule refresh = taskRefresh(1, 1, 120);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_DIFF_SOFT", "STATION_PROCESS", "S09", 2, 15));
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S07");

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks())
                .singleElement()
                .extracting(LycheeTaskState::getNodeId)
                .isEqualTo("S09");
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
    void taskRefreshSkipsAfterRushStarts() {
        GameContext context = createContext(defaultConfig(), taskScheduleMap());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getRush().getTrigger().setMinRound(1);
        ruleSet.getRush().getTrigger().setForceRound(1);
        ruleSet.getTasks().setMaxActive(3);
        ruleSet.getTasks().setMaxInstances(3);
        ruleSet.getTasks().getRefreshes().clear();
        ruleSet.getTasks().getRefreshes().add(taskRefresh(1, 1, 60));
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_RUSH_SKIP", "CLAIM_TASK", "S09", 1, 20));
        context.putBean(ruleSet);
        keeper.init(context);

        appendWait(context, 1, 1001);
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(LycheeGameRoleKeeper.isRushPhase(context, 1)).isTrue();
        assertThat(context.getRequiredBean(LycheeMatchState.class).getTasks()).isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("TASK_REFRESH"));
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
    void taskRefreshPrefersCandidateAwayFromCurrentProcessTarget() {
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
        refresh.setExpireRound(60);
        ruleSet.getTasks().getRefreshes().add(refresh);
        ruleSet.getTasks().getTemplates().clear();
        ruleSet.getTasks().getTemplates().add(taskTemplate("T_DYNAMIC", "STATION_PROCESS",
                Arrays.asList("S03", "S07"), 2, 15));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        red.setState("PROCESSING");
        red.setCurrentProcessType("CLAIM_TASK");
        red.setProcessTargetNodeId("S03");
        red.setProcessRemainingRound(6);
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S01");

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
}
