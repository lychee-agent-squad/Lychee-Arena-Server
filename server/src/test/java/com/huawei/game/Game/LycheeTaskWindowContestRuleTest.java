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

class LycheeTaskWindowContestRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void taskContestWinnerStartsTaskProcessWithoutSubmitOrderBias() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_STATION", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("TASK");
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(red.getProcessTaskId()).isEqualTo(task.getTaskId());
        assertThat(red.getProcessRemainingRound()).isEqualTo(template.getProcessRound());
        assertThat(task.isCompleted()).isFalse();
    }
    @Test
    void taskWindowDrawLeavesTaskAvailableAndRestsBothTeams() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_TIE", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "ABSTAIN");
            appendWindow(context, round, 2002, contest.getContestId(), "ABSTAIN");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
    }
    @Test
    void taskWindowFreezesExpiryAndProtectsWinnerProcessingAfterExpire() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 3, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_PROTECTED", "S07", 1, 2);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        playRedWinsWindowCards(context, 2, contest);

        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(task.isActive()).isTrue();
        assertThat(task.getProtectionPlayerId()).isEqualTo(1001);
        assertThat(red.getCurrentProcessType()).isEqualTo("CLAIM_TASK");
        assertThat(red.getProcessRemainingRound()).isEqualTo(template.getProcessRound());
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_PROTECTION_START");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("playerId", 1001);
                });
        nextRound(context);

        appendWait(context, 5, 1001);
        appendMain(context, 5, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(task.isActive()).isTrue();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "TASK_PROTECTED"));
        nextRound(context);

        appendWait(context, 6, 1001);
        appendWait(context, 6, 2002);
        playRound(context);
        assertThat(task.isActive()).isTrue();
        nextRound(context);

        appendWait(context, 7, 1001);
        appendWait(context, 7, 2002);
        playRound(context);

        assertThat(task.isCompleted()).isTrue();
        assertThat(task.isActive()).isFalse();
        assertThat(task.getProtectionPlayerId()).isZero();
        assertThat(red.getTaskScore()).isEqualTo(15);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("TASK_COMPLETE"));
    }
    @Test
    void simultaneousNonWindowTaskClaimChoosesOnePlayerByObjectScopedResolveOrder() {
        GameConfig config = defaultConfig();
        config.setSeed(0L);
        GameContext context = createContext(config, phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_NO_WINDOW", "STATION_PROCESS", "S07", 4, 15);
        ruleSet.getProcessNodes().add(processNode("S07", "STATION_PROCESS", 4, false));
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_NO_WINDOW", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        List<LycheeTeamState> processing = Arrays.asList(red, blue)
                .stream()
                .filter(state -> "CLAIM_TASK".equals(state.getCurrentProcessType()))
                .collect(Collectors.toList());
        assertThat(processing).hasSize(1);
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(1)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "OBJECT_BUSY")
                        .containsEntry("objectKey", "TASK:" + task.getTaskId())
                        .containsEntry("ownerPlayerId", processing.get(0).getPlayerId())
                        .containsEntry("ownerProcessType", "CLAIM_TASK"));
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }
    @Test
    void taskWindowDrawFreezesExpiryUntilRestingEnds() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S07");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_DRAW_EXPIRED", "S07", 1, 2);

        LycheeContestState contest = playTaskDrawContest(context, 1, task.getTaskId());

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "TASK_EXPIRE".equals(event.getType()))
                .isEmpty();

        playWaitRounds(context, 5, 7);
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();

        appendWait(context, 8, 1001);
        appendWait(context, 8, 2002);
        playRound(context);

        assertThat(task.isActive()).isFalse();
        assertThat(task.isFailed()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_EXPIRE");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("reason", "EXPIRED");
                });
    }
    @Test
    void taskWindowDrawCooldownPausesExpiryUntilSuppressionEnds() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setMaxDrawRepeatsPerObject(1);
        ruleSet.getWindow().setDrawRepeatSuppressRound(12);
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        context.getRequiredBean(LycheeTeamState.class, 1001).setCurrentNodeId("S07");
        context.getRequiredBean(LycheeTeamState.class, 2002).setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_DRAW_COOLDOWN", "S07", 1, 6);

        LycheeContestState contest = playTaskDrawContest(context, 1, task.getTaskId());

        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(task.isActive()).isTrue();
        assertThat(task.getExpireRound()).isEqualTo(18);

        playWaitRounds(context, 5, 16);
        assertThat(task.isActive()).isTrue();
        assertThat(task.isFailed()).isFalse();

        appendWait(context, 17, 1001);
        appendWait(context, 17, 2002);
        playRound(context);

        assertThat(task.isActive()).isTrue();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "TASK_EXPIRE".equals(event.getType()))
                .isEmpty();
        nextRound(context);

        appendWait(context, 18, 1001);
        appendWait(context, 18, 2002);
        playRound(context);

        assertThat(task.isActive()).isFalse();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("TASK_EXPIRE");
                    assertThat(event.getPayload()).containsEntry("taskId", task.getTaskId())
                            .containsEntry("reason", "EXPIRED");
                });
    }
    @Test
    void taskWindowDrawDoesNotSuppressRepeatBeforeConfiguredDrawLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(12);
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_COOLDOWN_DRAW", "S07", 1, 40);

        LycheeContestState firstContest = playTaskDrawContest(context, 1, task.getTaskId());
        playWaitRounds(context, 5, 7);

        appendMain(context, 8, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 8, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .hasSize(1);
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "WINDOW_CONTEST_REPEAT_SUPPRESSED".equals(event.getType()))
                .isEmpty();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .isEmpty();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
    }
    @Test
    void repeatedTaskWindowDrawsStopCreatingNewContestsAfterRetryLimit() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().setDrawRepeatSuppressRound(0);
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S07");
        blue.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_REPEAT_DRAW", "S07", 1, 40);

        LycheeContestState firstContest = playTaskDrawContest(context, 1, task.getTaskId());
        playWaitRounds(context, 5, 7);
        LycheeContestState secondContest = playTaskDrawContest(context, 8, task.getTaskId());
        playWaitRounds(context, 12, 14);

        appendMain(context, 15, 1001, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        appendMain(context, 15, 2002, RoleAction.builder()
                .action(ActionType.CLAIM_TASK)
                .taskId(task.getTaskId())
                .build());
        playRound(context);

        assertThat(firstContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(secondContest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests()).hasSize(2);
        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .filteredOn(contest -> !contest.isResolved())
                .isEmpty();
        assertThat(task.isActive()).isTrue();
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "ACTION_REJECTED".equals(event.getType()))
                .hasSize(2)
                .allSatisfy(event -> assertThat(event.getPayload())
                        .containsEntry("errorCode", "WINDOW_DRAW_RETRY_LIMIT"));
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(blue.getIllegalActionCount()).isZero();
    }
}
