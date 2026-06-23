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

class LycheeProcessDockRuleTest extends LycheeGameplayRuleTestSupport {
    @Test
    void configuredProcessCompletionCompletesMatchingTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S07", "STATION_PROCESS", 2, true));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_STATION_PROCESS", "STATION_PROCESS", "S07", 2, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S07");
        LycheeTaskState task = addTask(context, template, "TASK_STATION_PROCESS", "S07", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S07")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(task.isCompleted()).isFalse();
        assertThat(red.getTaskScore()).isEqualTo(0);
    }
    @Test
    void processNodeRequiresProcessBeforeLeaving() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S02", "TRANSFER", 2, true));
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

        assertThat(red.getCurrentNodeId()).isEqualTo("S02");
        assertThat(red.getNextNodeId()).isNull();
        assertThat(red.getIllegalActionCount()).isZero();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload()).containsEntry("errorCode", "PROCESS_REQUIRED");
                });
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .filteredOn(event -> "INVALID_ACTION".equals(event.getType()))
                .isEmpty();
    }
    @Test
    void heavyRainAddsConfiguredRoundToDockProcessing() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("HEAVY_RAIN");
        ruleSet.getWeatherEvents().get(0).getProcessRoundAdd().put("BOARD", 3);
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 6, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S04");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(red.getProcessTotalRound()).isEqualTo(9);
        assertThat(red.getProcessRemainingRound()).isEqualTo(8);
    }
    @Test
    void dockContestWinnerStartsBoardWithoutCompletingDockTask() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 2, true));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DOCK", "WIN_DOCK_WINDOW", "S04", 6, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S04");
        blue.setCurrentNodeId("S04");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_DOCK", "S04", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("DOCK");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(task.isCompleted()).isFalse();
        assertThat(red.getTaskScore()).isZero();
    }
    @Test
    void boatRightDoesNotAffectDockContestPointOrConsumeResource() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 2, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S04");
        blue.setCurrentNodeId("S04");
        red.getResources().put("BOAT_RIGHT", 1);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWait(context, round, 1001);
            appendWait(context, round, 2002);
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("DRAW");
        assertThat(contest.getRedPoint()).isZero();
        assertThat(contest.getBluePoint()).isZero();
        assertThat(red.getResources()).containsEntry("BOAT_RIGHT", 1);
        assertThat(red.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(blue.getCurrentProcessType()).isEqualTo("RESTING");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .noneSatisfy(event -> assertThat(event.getType()).isEqualTo("DOCK_RIGHT_USE"));
    }
    @Test
    void dockContestUsesConfiguredWaterTransferProcessType() {
        GameContext context = createContext(defaultConfig(), phase3MapWithS05());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().getDockProcessTypes().add("WATER_TRANSFER");
        ruleSet.getProcessNodes().add(processNode("S05", "WATER_TRANSFER", 2, true));
        LycheeRuleSet.TaskTemplateRule template = taskTemplate("T_DOCK_S05", "WIN_DOCK_WINDOW", "S05", 6, 15);
        ruleSet.getTasks().getTemplates().add(template);
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S05");
        blue.setCurrentNodeId("S05");
        blue.getResources().put("SHORT_HORSE", 3);
        LycheeTaskState task = addTask(context, template, "TASK_DOCK_S05", "S05", 1, 20);

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S05")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S05")
                .build());
        playRound(context);
        LycheeContestState contest = context.getRequiredBean(LycheeMatchState.class).getActiveContests().get(0);
        assertThat(contest.getContestType()).isEqualTo("DOCK");
        nextRound(context);

        for (int round = 2; round <= 4; round++) {
            appendWindow(context, round, 1001, contest.getContestId(), "BING_ZHENG");
            appendWindow(context, round, 2002, contest.getContestId(), "QIANG_XING");
            playRound(context);
            nextRound(context);
        }

        assertThat(contest.isResolved()).isTrue();
        assertThat(contest.getWinnerTeamId()).isEqualTo("RED");
        assertThat(red.getCurrentProcessType()).isEqualTo("WATER_TRANSFER");
        assertThat(task.isCompleted()).isFalse();
    }
    @Test
    void transferProcessCanEnterDockWindowWhenConfigured() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getWindow().getDockProcessTypes().add("TRANSFER");
        ruleSet.getProcessNodes().add(processNode("S02", "TRANSFER", 2, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S02");
        blue.setCurrentNodeId("S02");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S02")
                .build());
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S02")
                .build());
        playRound(context);

        assertThat(context.getRequiredBean(LycheeMatchState.class).getActiveContests())
                .singleElement()
                .satisfies(contest -> {
                    assertThat(contest.getContestType()).isEqualTo("DOCK");
                    assertThat(contest.getTargetNodeId()).isEqualTo("S02");
                });
        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(blue.getCurrentProcessType()).isNull();
    }
    @Test
    void processNodeBusyRejectsOpponentStartingSameDockReadBar() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 3, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        LycheeTeamState blue = context.getRequiredBean(LycheeTeamState.class, 2002);
        red.setCurrentNodeId("S04");
        red.setCurrentProcessType("BOARD");
        red.setProcessTargetNodeId("S04");
        red.setProcessRemainingRound(3);
        red.setProcessTotalRound(3);
        blue.setCurrentNodeId("S04");

        appendWait(context, 1, 1001);
        appendMain(context, 1, 2002, RoleAction.builder()
                .action(ActionType.dock)
                .targetNodeId("S04")
                .build());
        playRound(context);

        assertThat(blue.getCurrentProcessType()).isNull();
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("ACTION_REJECTED");
                    assertThat(event.getPayload())
                            .containsEntry("playerId", 2002)
                            .containsEntry("errorCode", "OBJECT_BUSY");
                });
    }
    @Test
    void processActionStartsConfiguredNodeProcess() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S04", "BOARD", 2, true));
        context.putBean(ruleSet);
        keeper.init(context);
        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S04");

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S04")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("BOARD");
        assertThat(red.getProcessTotalRound()).isEqualTo(2);
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        nextRound(context);

        appendWait(context, 2, 1001);
        appendWait(context, 2, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isNull();
        assertThat(red.getState()).isEqualTo("IDLE");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> assertThat(event.getType()).isEqualTo("PROCESS_COMPLETE"));
    }

    @Test
    void scoutMarkerReducesTransferProcessWhenConfiguredByDefault() {
        GameContext context = createContext(defaultConfig(), phase3Map());
        LycheeRuleSet ruleSet = testRuleSet("CLEAR");
        ruleSet.getProcessNodes().add(processNode("S02", "TRANSFER", 5, true));
        context.putBean(ruleSet);
        keeper.init(context);

        LycheeTeamState red = context.getRequiredBean(LycheeTeamState.class, 1001);
        red.setCurrentNodeId("S02");
        LycheeScoutMarker marker = new LycheeScoutMarker();
        marker.setNodeId("S02");
        marker.setExpireRound(30);
        marker.setRemainingTriggers(1);
        marker.setProcessReduceRound(3);
        red.getScoutMarkers().put("S02", new ArrayList<>(Collections.singletonList(marker)));

        appendMain(context, 1, 1001, RoleAction.builder()
                .action(ActionType.PROCESS)
                .targetNodeId("S02")
                .build());
        appendWait(context, 1, 2002);
        playRound(context);

        assertThat(red.getCurrentProcessType()).isEqualTo("TRANSFER");
        assertThat(red.getProcessTotalRound()).isEqualTo(2);
        assertThat(red.getProcessRemainingRound()).isEqualTo(1);
        assertThat(red.getCurrentScoutMarkerNodeId()).isEqualTo("S02");
        assertThat(context.getRequiredBean(LycheeRoundEvents.class).getEvents())
                .anySatisfy(event -> {
                    assertThat(event.getType()).isEqualTo("SCOUT_MARKER_APPLY");
                    assertThat(event.getPayload())
                            .containsEntry("targetNodeId", "S02")
                            .containsEntry("processType", "TRANSFER");
                });
    }
}
