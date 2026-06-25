package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.CampType;
import com.huawei.game.Game.GameBattlefield;
import com.huawei.game.Game.GameContext;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GamePlayerMetadata;
import com.huawei.game.Game.GameRoundManager;
import com.huawei.game.Game.GameOverPlayer;
import com.huawei.game.Game.GameStart;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.LycheeBountyState;
import com.huawei.game.Game.LycheeContestState;
import com.huawei.game.Game.LycheeMatchState;
import com.huawei.game.Game.LycheeNodeState;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeRoundEvents;
import com.huawei.game.Game.LycheeScoreDetail;
import com.huawei.game.Game.LycheeScoutMarker;
import com.huawei.game.Game.LycheeTaskState;
import com.huawei.game.Game.LycheeTeamState;
import com.huawei.game.Game.LycheeWeatherEvent;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.GameMapLoader;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.message.GameOverMessage;
import com.huawei.game.message.inquire.GameInquire;
import com.huawei.game.message.inquire.PlayerInquire;
import com.huawei.game.model.GameActions;
import com.huawei.game.replay.ReplayMachine;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class DirectorInquireProjectionTest {
    @TempDir
    Path outputDir;

    @BeforeEach
    void routeDefaultOutputsToTempDir() {
        System.setProperty("game.output.directory", outputDir.toString());
        ReplayMachine.INSTANCE.setReplayFilePath(outputDir.resolve("replay.txt").toString());
        ReplayMachine.INSTANCE.setDebugReplayFilePath(outputDir.resolve("debug_replay.txt").toString());
        ReplayMachine.INSTANCE.reset();
    }

    @AfterEach
    void clearSingletonState() {
        System.clearProperty("game.output.directory");
        Director.INSTANCE.getGameContext().clear();
        ReplayMachine.INSTANCE.setReplayFilePath("");
        ReplayMachine.INSTANCE.setDebugReplayFilePath("");
        ReplayMachine.INSTANCE.reset();
    }

    @Test
    void matchSeedIsGeneratedPerMatchWhenNotConfiguredAndExplicitSeedIsPreserved() {
        GameConfig first = new GameConfig();
        first.setSeed(0L);
        long firstSeed = Director.resolveMatchSeed(first);
        assertThat(firstSeed).isNotEqualTo(0L);
        assertThat(first.getSeed()).isEqualTo(firstSeed);
        assertThat(first.getSeedHash()).startsWith("sha256:");
        assertThat(first.getSeedHash()).isNotEqualTo("sha256_dev_seed");

        GameConfig second = new GameConfig();
        second.setSeed(0L);
        long secondSeed = Director.resolveMatchSeed(second);
        assertThat(secondSeed).isNotEqualTo(0L);
        assertThat(secondSeed).isNotEqualTo(firstSeed);
        assertThat(second.getSeed()).isEqualTo(secondSeed);
        assertThat(second.getSeedHash()).startsWith("sha256:");
        assertThat(second.getSeedHash()).isNotEqualTo(first.getSeedHash());

        GameConfig explicit = new GameConfig();
        explicit.setSeed(123456789L);
        explicit.setSeedHash("sha256_fixed_seed");
        assertThat(Director.resolveMatchSeed(explicit)).isEqualTo(123456789L);
        assertThat(explicit.getSeed()).isEqualTo(123456789L);
        assertThat(explicit.getSeedHash()).isEqualTo("sha256_fixed_seed");
    }

    @Test
    void fixedSeedGetsDeterministicPublicHashWhenDefaultHashIsStillConfigured() {
        GameConfig fixed = new GameConfig();
        fixed.setSeed(20260618L);

        assertThat(Director.resolveMatchSeed(fixed)).isEqualTo(20260618L);
        assertThat(fixed.getSeedHash()).startsWith("sha256:");
        assertThat(fixed.getSeedHash()).isNotEqualTo("sha256_dev_seed");
    }

    @Test
    void realtimeStartHidesConfiguredResourcesAndTaskTemplates() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.getOutput().setDirectory(outputDir.toString());
        config.setSeedHash("sha256_visible_only");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        GamePlayerMetadata red = new GamePlayerMetadata(1001);
        red.setPlayerName("red");
        GamePlayerMetadata blue = new GamePlayerMetadata(2002);
        blue.setPlayerName("blue");
        context.putBean(red.getPlayerId(), red);
        context.putBean(blue.getPlayerId(), blue);

        Method startGameMethod = Director.class.getDeclaredMethod("startGame");
        startGameMethod.setAccessible(true);
        GameStart start = (GameStart) startGameMethod.invoke(director);

        assertThat(start.getSeedHash()).isEqualTo("sha256_visible_only");
        assertThat(start.getResources()).isEmpty();
        assertThat(start.getTaskTemplates()).isEmpty();
    }

    @Test
    void inquireContainsProtocolMetadataEventsActionResultsAndProcessFields() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_projection");
        config.setRulesVersion("4.1-test");
        RuntimeSettings runtimeSettings = new RuntimeSettings();
        runtimeSettings.setMaxTime(600);
        config.setRuntimeSettings(runtimeSettings);
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());

        GameBattlefield battlefield = context.getRequiredBean(GameBattlefield.class);
        battlefield.getGameMap().loadMap(map());

        GamePlayerMetadata metadata = new GamePlayerMetadata(1001);
        metadata.setPlayerName("red");
        metadata.setCamp(CampType.RED);
        metadata.setOnline(true);
        context.putBean(metadata.getPlayerId(), metadata);
        battlefield.setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(metadata.getPlayerId(), metadata);
        }});

        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setPlayerName("red");
        state.setCamp(CampType.RED);
        state.setCurrentNodeId("S14");
        state.setCurrentProcessType("VERIFY_GATE");
        state.setProcessStartedRound(5);
        state.setProcessTargetNodeId("S14");
        state.setProcessRemainingRound(3);
        state.setProcessTotalRound(6);
        state.setFrozenGoodFruit(5);
        context.putBean(state.getPlayerId(), state);

        GameActions actions = new GameActions();
        actions.setRound(7);
        actions.setPlayerId(1001);
        actions.getActions().add(RoleAction.builder().action(ActionType.DELIVER).build());
        GameRoundManager roundManager = context.getRequiredBean(GameRoundManager.class);
        roundManager.appendActions(actions);

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(7, "INVALID_ACTION", 1)
                .put("playerId", 1001)
                .put("errorCode", "DELIVER_NOT_VERIFIED"));
        context.putBean(events);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 8);

        assertThat(inquire.getMatchId()).isEqualTo("match_projection");
        assertThat(inquire.getRulesVersion()).isEqualTo("4.1-test");
        assertThat(inquire.getRound()).isEqualTo(8);
        assertThat(inquire.getTick()).isEqualTo(7);
        assertThat(inquire.getPhase()).isEqualTo("NORMAL");
        assertThat(inquire.getNodes()).hasSize(3);
        assertThat(inquire.getEdges()).hasSize(2);
        assertThat(inquire.getEvents()).extracting(LycheeReplayEvent::getType).containsExactly("INVALID_ACTION");
        assertThat(inquire.getActionResults()).hasSize(1);
        assertThat(inquire.getActionResults().get(0).isAccepted()).isFalse();
        assertThat(inquire.getActionResults().get(0).getAction()).isEqualTo("DELIVER");
        assertThat(inquire.getActionResults().get(0).getErrorCode()).isEqualTo("DELIVER_NOT_VERIFIED");

        PlayerInquire player = inquire.getPlayers().get(0);
        assertThat(player.getCurrentProcess().getType()).isEqualTo("VERIFY_GATE");
        assertThat(player.getCurrentProcess().getAction()).isEqualTo("VERIFY_GATE");
        assertThat(player.getCurrentProcess().getObjectKey()).isEqualTo("GATE:S14");
        assertThat(player.getCurrentProcess().getTargetNodeId()).isEqualTo("S14");
        assertThat(player.getCurrentProcess().getStartedRound()).isEqualTo(5);
        assertThat(player.getCurrentProcess().getRemainRound()).isEqualTo(3);
        assertThat(player.getCurrentProcess().getRemainingRound()).isEqualTo(3);
        assertThat(player.getFrozenGoodFruit()).isEqualTo(5);
        assertThat(player.getSquadAvailable()).isEqualTo(8);
        assertThat(player.getGuardActionPoint()).isEqualTo(4);
    }

    @Test
    void actionResultsOnlyUseInvalidEventsFromSettledRound() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_action_result_round");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        GamePlayerMetadata metadata = new GamePlayerMetadata(1001);
        metadata.setPlayerName("red");
        metadata.setCamp(CampType.RED);
        metadata.setOnline(true);
        context.putBean(metadata.getPlayerId(), metadata);
        context.getRequiredBean(GameBattlefield.class).setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(metadata.getPlayerId(), metadata);
        }});
        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setCamp(CampType.RED);
        state.setCurrentNodeId("S01");
        context.putBean(state.getPlayerId(), state);

        GameRoundManager roundManager = context.getRequiredBean(GameRoundManager.class);
        GameActions badRound = new GameActions();
        badRound.setRound(1);
        badRound.setPlayerId(1001);
        badRound.getActions().add(RoleAction.builder().action(ActionType.DELIVER).build());
        roundManager.appendActions(badRound);
        GameActions goodRound = new GameActions();
        goodRound.setRound(2);
        goodRound.setPlayerId(1001);
        goodRound.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        roundManager.appendActions(goodRound);

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(1, "INVALID_ACTION", 1)
                .put("playerId", 1001)
                .put("errorCode", "DELIVER_NOT_VERIFIED"));
        context.putBean(events);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 3);

        assertThat(inquire.getActionResults()).hasSize(1);
        assertThat(inquire.getActionResults().get(0).getRound()).isEqualTo(2);
        assertThat(inquire.getActionResults().get(0).getAction()).isEqualTo("WAIT");
        assertThat(inquire.getActionResults().get(0).isAccepted()).isTrue();
    }

    @Test
    void actionResultsIncludeBusinessRejectedEventsFromSettledRound() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_action_result_rejected");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        GamePlayerMetadata metadata = new GamePlayerMetadata(1001);
        metadata.setPlayerName("red");
        metadata.setCamp(CampType.RED);
        metadata.setOnline(true);
        context.putBean(metadata.getPlayerId(), metadata);
        context.getRequiredBean(GameBattlefield.class).setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(metadata.getPlayerId(), metadata);
        }});
        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setCamp(CampType.RED);
        state.setCurrentNodeId("S14");
        context.putBean(state.getPlayerId(), state);

        GameActions rejectedRound = new GameActions();
        rejectedRound.setRound(1);
        rejectedRound.setPlayerId(1001);
        rejectedRound.getActions().add(RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId("S15")
                .build());
        context.getRequiredBean(GameRoundManager.class).appendActions(rejectedRound);

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(1, "ACTION_REJECTED", 1)
                .put("playerId", 1001)
                .put("errorCode", "VERIFY_REQUIRED"));
        context.putBean(events);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 2);

        assertThat(inquire.getActionResults()).hasSize(1);
        assertThat(inquire.getActionResults().get(0).isAccepted()).isFalse();
        assertThat(inquire.getActionResults().get(0).getAction()).isEqualTo("MOVE");
        assertThat(inquire.getActionResults().get(0).getResult()).isEqualTo("ACTION_REJECTED");
        assertThat(inquire.getActionResults().get(0).getErrorCode()).isEqualTo("VERIFY_REQUIRED");
    }

    @Test
    void replayStartContainsFullWeatherSchedule(@TempDir Path tempDir) throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_replay_weather");
        config.setSeed(123456789L);
        config.setRulesVersion("4.1-test");
        RuntimeSettings runtimeSettings = new RuntimeSettings();
        runtimeSettings.setMaxTime(600);
        config.setRuntimeSettings(runtimeSettings);
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());

        LycheeWeatherEvent weather = new LycheeWeatherEvent();
        weather.setWeatherId("W_TEST");
        weather.setType("HOT");
        weather.setStartRound(10);
        weather.setDurationRound(20);
        weather.setFreshnessMultiplier(1.5D);
        LycheeMatchState matchState = new LycheeMatchState();
        matchState.getWeatherEvents().add(weather);
        context.putBean(matchState);

        Path replayPath = tempDir.resolve("match.txt");
        ReplayMachine.INSTANCE.setReplayFilePath(replayPath.toString());
        ReplayMachine.INSTANCE.reset();

        GameStart gameStart = new GameStart().playOnMap(map());
        LycheeRuleSet.ResourceStock resource = new LycheeRuleSet.ResourceStock();
        resource.setNodeId("S03");
        resource.setResourceType("ICE_BOX");
        resource.setCount(1);
        gameStart.getResources().add(resource);
        LycheeRuleSet.TaskTemplateRule taskTemplate = new LycheeRuleSet.TaskTemplateRule();
        taskTemplate.setTaskTemplateId("T_TEST");
        taskTemplate.setScore(20);
        gameStart.getTaskTemplates().add(taskTemplate);

        Method replayStartMethod = Director.class.getDeclaredMethod("replayStart", GameStart.class);
        replayStartMethod.setAccessible(true);
        replayStartMethod.invoke(director, gameStart);

        JSONObject startFrame = JSON.parseObject(readUtf8(replayPath));
        assertThat(startFrame.getLongValue("seed")).isEqualTo(123456789L);
        assertThat(startFrame.getJSONArray("resources")).hasSize(1);
        assertThat(startFrame.getJSONArray("resources").getJSONObject(0))
                .containsEntry("nodeId", "S03")
                .containsEntry("resourceType", "ICE_BOX");
        assertThat(startFrame.getJSONArray("taskTemplates")).hasSize(1);
        assertThat(startFrame.getJSONArray("taskTemplates").getJSONObject(0))
                .containsEntry("taskTemplateId", "T_TEST")
                .containsEntry("score", 20);
        assertThat(startFrame.getJSONArray("weatherEvents")).hasSize(1);
        assertThat(startFrame.getJSONArray("weatherEvents").getJSONObject(0))
                .containsEntry("weatherId", "W_TEST")
                .containsEntry("type", "HOT")
                .containsEntry("startRound", 10)
                .containsEntry("durationRound", 20);
    }

    @Test
    void debugReplayStartContainsClientDebugRuntimeMetadata(@TempDir Path tempDir) throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_debug_start");
        config.setStartupMode("client-debug");
        config.setDebugVisibility("full");
        config.setLocalOpponent("baseline");
        config.setSeed(20260618L);
        Director.resolveMatchSeed(config);
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.putBean(new LycheeMatchState());

        Path replayPath = tempDir.resolve("replay.txt");
        Path debugReplayPath = tempDir.resolve("debug_replay.txt");
        ReplayMachine.INSTANCE.setReplayFilePath(replayPath.toString());
        ReplayMachine.INSTANCE.setDebugReplayFilePath(debugReplayPath.toString());
        ReplayMachine.INSTANCE.reset();

        Method replayStartMethod = Director.class.getDeclaredMethod("replayStart", GameStart.class);
        replayStartMethod.setAccessible(true);
        replayStartMethod.invoke(director, new GameStart().playOnMap(map()));

        JSONObject debugStart = JSON.parseObject(readUtf8(debugReplayPath));
        assertThat(debugStart.getString("type")).isEqualTo("debug_start");
        assertThat(debugStart.getString("startupMode")).isEqualTo("client-debug");
        assertThat(debugStart.getString("debugVisibility")).isEqualTo("full");
        assertThat(debugStart.getString("localOpponent")).isEqualTo("baseline");
        assertThat(debugStart.getLongValue("seed")).isEqualTo(20260618L);
        assertThat(debugStart.getString("seedHash")).startsWith("sha256:");
        assertThat(debugStart.getJSONObject("outputs").getString("debugReplay")).isEqualTo(debugReplayPath.toString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void inquireWeatherActiveContainsRegionAndRemainRound() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_weather_view");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());
        context.putBean(new LycheeRuleSet());

        LycheeWeatherEvent weather = new LycheeWeatherEvent();
        weather.setWeatherId("W_RAIN");
        weather.setType("HEAVY_RAIN");
        weather.setRegion("WATER");
        weather.setStartRound(10);
        weather.setDurationRound(20);
        LycheeMatchState matchState = new LycheeMatchState();
        matchState.getWeatherEvents().add(weather);
        context.putBean(matchState);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 12);

        List<Map<String, Object>> active = (List<Map<String, Object>>) inquire.getWeather().get("active");
        assertThat(active).hasSize(1);
        assertThat(active.get(0)).containsEntry("weatherId", "W_RAIN")
                .containsEntry("type", "HEAVY_RAIN")
                .containsEntry("region", "WATER")
                .containsEntry("remainRound", 18);
    }

    @Test
    void replayStartMatchesUnityFullCoverageStartShape(@TempDir Path tempDir) throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_unity_shape");
        config.getMap().setPath("classpath:maps/map_config.json");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());

        LycheeWeatherEvent weather = new LycheeWeatherEvent();
        weather.setWeatherId("W01");
        weather.setType("HOT");
        weather.setStartRound(100);
        weather.setDurationRound(60);
        LycheeMatchState matchState = new LycheeMatchState();
        matchState.getWeatherEvents().add(weather);
        context.putBean(matchState);

        Path replayPath = tempDir.resolve("replay.txt");
        ReplayMachine.INSTANCE.setReplayFilePath(replayPath.toString());
        ReplayMachine.INSTANCE.reset();

        Method replayStartMethod = Director.class.getDeclaredMethod("replayStart", GameStart.class);
        replayStartMethod.setAccessible(true);
        replayStartMethod.invoke(director,
                new GameStart().playOnMap(GameMapLoader.load("classpath:maps/map_config.json")));

        JSONObject startFrame = JSON.parseObject(readUtf8(replayPath));
        assertThat(startFrame.getString("type")).isEqualTo("start");
        assertThat(startFrame.getString("mapConfigFile")).isEqualTo("map_config.json");
        assertThat(startFrame.getJSONArray("nodes")).hasSize(15);
        assertThat(startFrame.getJSONArray("edges")).hasSize(21);
        assertThat(startFrame.getJSONArray("routePaths")).hasSize(21);
        assertThat(startFrame.getJSONArray("weatherSchedule").getJSONObject(0))
                .containsEntry("weatherId", "W01")
                .containsEntry("type", "HOT")
                .containsEntry("startRound", 100)
                .containsEntry("durationRound", 60);
    }

    @Test
    void replayRoundContainsAuthoritativeStateFields(@TempDir Path tempDir) throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_replay_round");
        context.putBean(config);
        context.putBean(new GameRoundManager());
        GameBattlefield battlefield = new GameBattlefield();
        battlefield.getGameMap().loadMap(map());
        context.putBean(battlefield);

        LycheeMatchState matchState = new LycheeMatchState();
        LycheeNodeState node = LycheeNodeState.fromNode(map().getNodes().get(1));
        node.getResourceStock().put("ICE_BOX", 1);
        matchState.getNodes().put(node.getNodeId(), node);
        LycheeWeatherEvent weather = new LycheeWeatherEvent();
        weather.setWeatherId("W_ACTIVE");
        weather.setType("HOT");
        weather.setStartRound(1);
        weather.setDurationRound(10);
        matchState.getWeatherEvents().add(weather);
        LycheeTaskState task = new LycheeTaskState();
        task.setTaskId("TASK_REPLAY");
        task.setNodeId("S14");
        matchState.getTasks().add(task);
        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("BOUNTY_REPLAY");
        bounty.setRewardResourceType("ICE_BOX");
        matchState.getBounties().add(bounty);
        LycheeContestState contest = new LycheeContestState();
        contest.setContestId("CONTEST_REPLAY");
        contest.setContestType("RESOURCE");
        matchState.getActiveContests().add(contest);
        context.putBean(matchState);

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(1, "WAIT", 1));
        context.putBean(events);

        Path replayPath = tempDir.resolve("round.txt");
        ReplayMachine.INSTANCE.setReplayFilePath(replayPath.toString());
        ReplayMachine.INSTANCE.reset();

        Method replayRoundMethod = Director.class.getDeclaredMethod("replayRound");
        replayRoundMethod.setAccessible(true);
        replayRoundMethod.invoke(director);

        JSONObject roundFrame = JSON.parseObject(readUtf8(replayPath));
        assertThat(roundFrame.getString("type")).isEqualTo("round");
        assertThat(roundFrame.getJSONArray("nodes")).hasSize(1);
        assertThat(roundFrame.getJSONObject("weather").getJSONArray("active")).hasSize(1);
        assertThat(roundFrame.getJSONArray("tasks").getJSONObject(0)).containsEntry("taskId", "TASK_REPLAY");
        assertThat(roundFrame.getJSONArray("bounties").getJSONObject(0)).containsEntry("rewardResourceType", "ICE_BOX");
        assertThat(roundFrame.getJSONArray("contests").getJSONObject(0)).containsEntry("contestId", "CONTEST_REPLAY");
    }

    @Test
    void debugReplayRoundContainsSubmittedActionsAndEvents(@TempDir Path tempDir) throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_debug_round");
        config.setStartupMode("client-debug");
        config.setDebugVisibility("full");
        context.putBean(config);
        GameRoundManager roundManager = new GameRoundManager();
        context.putBean(roundManager);
        GameBattlefield battlefield = new GameBattlefield();
        battlefield.getGameMap().loadMap(map());
        context.putBean(battlefield);
        context.putBean(new LycheeMatchState());

        GameActions actions = new GameActions();
        actions.setPlayerId(1001);
        actions.setRound(1);
        actions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        roundManager.appendActions(actions);

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(1, "WAIT", 1).put("playerId", 1001));
        context.putBean(events);

        Path publicReplayPath = tempDir.resolve("replay.txt");
        Path debugReplayPath = tempDir.resolve("debug_replay.txt");
        ReplayMachine.INSTANCE.setReplayFilePath(publicReplayPath.toString());
        ReplayMachine.INSTANCE.setDebugReplayFilePath(debugReplayPath.toString());
        ReplayMachine.INSTANCE.reset();

        Method replayRoundMethod = Director.class.getDeclaredMethod("replayRound");
        replayRoundMethod.setAccessible(true);
        replayRoundMethod.invoke(director);

        JSONObject debugFrame = JSON.parseObject(readUtf8(debugReplayPath));
        assertThat(debugFrame.getString("type")).isEqualTo("debug_round");
        assertThat(debugFrame.getString("startupMode")).isEqualTo("client-debug");
        assertThat(debugFrame.getString("debugVisibility")).isEqualTo("full");
        assertThat(debugFrame.getJSONArray("actions").getJSONObject(0)).containsEntry("playerId", 1001);
        assertThat(debugFrame.getJSONArray("events").getJSONObject(0)).containsEntry("type", "WAIT");
        assertThat(debugFrame.getJSONArray("players")).isNotNull();
        assertThat(debugFrame.getJSONArray("nodes")).isNotNull();
        assertThat(debugFrame.getJSONObject("weather")).isNotNull();
        assertThat(debugFrame.getJSONObject("scorePreview")).isNotNull();
    }

    @Test
    @SuppressWarnings("unchecked")
    void clientDebugInquireSummaryIncludesRuntimeMetadataWithoutFullAuthorityDump() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_client_debug_summary");
        config.setStartupMode("client-debug");
        config.setDebugVisibility("summary");
        config.setLocalOpponent("wait");
        config.setSeed(20260618L);
        Director.resolveMatchSeed(config);
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());
        context.putBean(new LycheeMatchState());

        LycheeTeamState red = new LycheeTeamState();
        red.setPlayerId(1001);
        red.setCamp(CampType.RED);
        red.setState("MOVING");
        red.setCurrentNodeId("S01");
        context.putBean(red.getPlayerId(), red);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        Map<String, Object> debug = inquire.getDebug();
        assertThat(debug).containsEntry("startupMode", "client-debug")
                .containsEntry("debugVisibility", "summary")
                .containsEntry("localOpponent", "wait")
                .containsEntry("viewerPlayerId", 1001)
                .containsEntry("seed", 20260618L);
        assertThat(debug.get("seedHash").toString()).startsWith("sha256:");
        assertThat((List<Map<String, Object>>) debug.get("players")).hasSize(1);
        assertThat(debug).doesNotContainKeys("nodes", "actions", "events");
    }

    @Test
    void matchModeRealtimeDebugExposesOnlySeedHashEvenWhenFullDebugIsEnabled() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_debug_seed_hidden");
        config.setStartupMode("match");
        config.setDebugVisibility("full");
        config.setSeed(20260618L);
        Director.resolveMatchSeed(config);
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());
        context.putBean(new LycheeMatchState());

        LycheeTeamState red = new LycheeTeamState();
        red.setPlayerId(1001);
        red.setCamp(CampType.RED);
        red.setState("IDLE");
        red.setCurrentNodeId("S01");
        context.putBean(red.getPlayerId(), red);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        Map<String, Object> debug = inquire.getDebug();
        assertThat(debug).containsEntry("startupMode", "match")
                .containsEntry("debugVisibility", "full")
                .containsKey("seedHash");
        assertThat(debug).doesNotContainKey("seed");
    }

    @Test
    void clientDebugInquireFullVisibilityIncludesAuthorityDump() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_client_debug_full");
        config.setStartupMode("client-debug");
        config.setDebugVisibility("full");
        context.putBean(config);
        GameRoundManager roundManager = new GameRoundManager();
        context.putBean(roundManager);
        context.putBean(new GameBattlefield());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeMatchState matchState = new LycheeMatchState();
        LycheeNodeState node = LycheeNodeState.fromNode(map().getNodes().get(0));
        matchState.getNodes().put(node.getNodeId(), node);
        context.putBean(matchState);

        GameActions actions = new GameActions();
        actions.setPlayerId(1001);
        actions.setRound(1);
        actions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        roundManager.appendActions(actions);

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(1, "WAIT", 1).put("playerId", 1001));
        context.putBean(events);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        Map<String, Object> debug = inquire.getDebug();
        assertThat(debug).containsEntry("debugVisibility", "full");
        assertThat(debug.get("nodes")).isNotNull();
        assertThat(debug.get("actions")).isNotNull();
        assertThat(debug.get("events")).isNotNull();
        assertThat(debug.get("weather")).isNotNull();
        assertThat(debug.get("scorePreview")).isNotNull();
    }

    @Test
    void inquirePublishesResourceStockWithoutScout() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_public_resources");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeMatchState matchState = new LycheeMatchState();
        LycheeNodeState resourceNode = LycheeNodeState.fromNode(map().getNodes().get(1));
        resourceNode.setResourceVisible(false);
        resourceNode.getResourceStock().put("ICE_BOX", 1);
        matchState.getNodes().put(resourceNode.getNodeId(), resourceNode);
        LycheeNodeState emptyNode = LycheeNodeState.fromNode(map().getNodes().get(2));
        matchState.getNodes().put(emptyNode.getNodeId(), emptyNode);
        context.putBean(matchState);

        LycheeTeamState red = new LycheeTeamState();
        red.setPlayerId(1001);
        red.setCamp(CampType.RED);
        red.setState("MOVING");
        red.setCurrentNodeId("S01");
        context.putBean(red.getPlayerId(), red);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire hidden = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        LycheeNodeState hiddenNode = hidden.getNodes().stream()
                .filter(node -> "S14".equals(node.getNodeId()))
                .findFirst()
                .orElseThrow(AssertionError::new);
        assertThat(hiddenNode.isResourceVisible()).isTrue();
        assertThat(hiddenNode.getResourceStock()).containsEntry("ICE_BOX", 1);

        LycheeNodeState emptyResourceNode = hidden.getNodes().stream()
                .filter(node -> "S15".equals(node.getNodeId()))
                .findFirst()
                .orElseThrow(AssertionError::new);
        assertThat(emptyResourceNode.isResourceVisible()).isTrue();
        assertThat(emptyResourceNode.getResourceStock()).isEmpty();
    }

    @Test
    void nodeViewContainsLiveScoutMarkersForViewerTeam() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_scouted_node_view");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeMatchState matchState = new LycheeMatchState();
        LycheeNodeState node = LycheeNodeState.fromNode(map().getNodes().get(0));
        matchState.getNodes().put(node.getNodeId(), node);
        context.putBean(matchState);

        LycheeTeamState red = new LycheeTeamState();
        red.setPlayerId(1001);
        red.setCamp(CampType.RED);
        red.getScoutedNodeIds().add(node.getNodeId());
        red.getScoutMarkers().put(node.getNodeId(), java.util.Arrays.asList(
                scoutMarker(node.getNodeId(), 13, 1, 3),
                scoutMarker(node.getNodeId(), 20, 1, 3)));
        context.putBean(red.getPlayerId(), red);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 10, 1001);

        JSONObject nodeJson = (JSONObject) JSON.toJSON(inquire.getNodes().get(0));
        assertThat(nodeJson.getJSONArray("scouted")).hasSize(2);
        assertThat(nodeJson.getJSONArray("scouted").getJSONObject(0))
                .containsEntry("teamId", "RED")
                .containsEntry("remainRound", 3)
                .containsEntry("processReduceRound", 3)
                .containsEntry("remainingTriggers", 1);
        assertThat(nodeJson.getJSONArray("scouted").getJSONObject(1))
                .containsEntry("teamId", "RED")
                .containsEntry("remainRound", 10)
                .containsEntry("processReduceRound", 3)
                .containsEntry("remainingTriggers", 1);
    }

    @Test
    void inquireProjectsV483MovementFields() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_edge_progress");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());
        context.putBean(new LycheeMatchState());

        LycheeTeamState red = new LycheeTeamState();
        red.setPlayerId(1001);
        red.setCamp(CampType.RED);
        red.setState("MOVING");
        red.setCurrentNodeId("S01");
        red.setNextNodeId("S14");
        red.setRouteEdgeId("E01");
        red.setEdgeProgressMs(1000);
        red.setEdgeTotalMs(1400);
        red.setEdgeProgressPermille(714);
        context.putBean(red.getPlayerId(), red);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        PlayerInquire player = inquire.getPlayers().get(0);
        assertThat(player.getMoveDirection()).isEqualTo("FORWARD");
        assertThat(player.getEdgeProgressMs()).isEqualTo(1000);
        assertThat(player.getEdgeTotalMs()).isEqualTo(1400);
        assertThat(player.getEdgeProgressPermille()).isEqualTo(714);
    }

    @Test
    void inquireProjectsSuppressedWindowCooldownAsContestView() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_suppressed_contest");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeMatchState matchState = new LycheeMatchState();
        matchState.getWindowDrawSuppressUntilRound()
                .put("TASK:S09:null:T_001:RED=1001:BLUE=2002", 24);
        context.putBean(matchState);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 10, 1001);

        assertThat(inquire.getContests()).hasSize(1);
        JSONObject contest = (JSONObject) JSON.toJSON(inquire.getContests().get(0));
        assertThat(contest)
                .containsEntry("contestType", "TASK")
                .containsEntry("status", "SUPPRESSED")
                .containsEntry("taskId", "T_001")
                .containsEntry("suppressUntilRound", 24)
                .containsEntry("remainRound", 14)
                .containsEntry("objectKey", "TASK:T_001");
    }

    @Test
    void inquireHidesActiveBountyRewardResourceUntilCompleted() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_hidden_bounty");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeBountyState bounty = new LycheeBountyState();
        bounty.setBountyId("B_SECRET");
        bounty.setBountyType("KEY_BOUNTY");
        bounty.setNodeId("S14");
        bounty.setOwnerTeamId("RED");
        bounty.setTriggerReason("KEY_PASS_COMBAT");
        bounty.setRewardScore(15);
        bounty.setRewardResourceType("ICE_BOX");
        LycheeMatchState matchState = new LycheeMatchState();
        matchState.getBounties().add(bounty);
        context.putBean(matchState);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire hidden = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        assertThat(hidden.getBounties()).hasSize(1);
        assertThat(hidden.getBounties().get(0).getRewardResourceType()).isNull();
        assertThat(matchState.getBounties().get(0).getRewardResourceType()).isEqualTo("ICE_BOX");

        bounty.setActive(false);
        bounty.setCompleted(true);
        GameInquire revealed = (GameInquire) inquireMethod.invoke(director, 1, 1001);

        assertThat(revealed.getBounties().get(0).getRewardResourceType()).isEqualTo("ICE_BOX");
    }

    @Test
    void inquireHidesBountyCreateRewardResourceInRealtimeEvents() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_hidden_bounty_event");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeRoundEvents events = new LycheeRoundEvents();
        events.add(LycheeReplayEvent.of(1, "BOUNTY_CREATE", 1)
                .put("bountyId", "B_SECRET")
                .put("rewardResourceType", "ICE_BOX")
                .put("rewardScore", 15));
        context.putBean(events);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class, Integer.class);
        inquireMethod.setAccessible(true);
        GameInquire inquire = (GameInquire) inquireMethod.invoke(director, 2, 1001);

        assertThat(inquire.getEvents()).hasSize(1);
        assertThat(inquire.getEvents().get(0).getPayload()).doesNotContainKey("rewardResourceType");
        assertThat(events.getEvents().get(0).getPayload()).containsEntry("rewardResourceType", "ICE_BOX");
    }

    @Test
    void inquirePhaseUsesRushForceRoundFromRuleSet() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_phase");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRush().getTrigger().setMinRound(8);
        ruleSet.getRush().getTrigger().setForceRound(8);
        context.putBean(ruleSet);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire beforeRush = (GameInquire) inquireMethod.invoke(director, 7);
        GameInquire rush = (GameInquire) inquireMethod.invoke(director, 8);

        assertThat(beforeRush.getPhase()).isEqualTo("NORMAL");
        assertThat(rush.getPhase()).isEqualTo("RUSH");
    }

    @Test
    void inquirePhaseUsesRushGateDistanceTrigger() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_phase_distance");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRush().getTrigger().setMinRound(10);
        ruleSet.getRush().getTrigger().setForceRound(50);
        ruleSet.getRush().getTrigger().setGateNodeId("S14");
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(1);
        context.putBean(ruleSet);

        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setCamp(CampType.RED);
        state.setCurrentNodeId("S15");
        context.putBean(state.getPlayerId(), state);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire rush = (GameInquire) inquireMethod.invoke(director, 10);

        assertThat(rush.getPhase()).isEqualTo("RUSH");
    }

    @Test
    void inquirePhaseSkipsExcludedRushTriggerNodesUntilForceRound() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_phase_excluded");
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRush().getTrigger().setMinRound(10);
        ruleSet.getRush().getTrigger().setForceRound(12);
        ruleSet.getRush().getTrigger().setGateNodeId("S14");
        ruleSet.getRush().getTrigger().setGateChebyshevDistance(1);
        ruleSet.getRush().getTrigger().getExcludedTriggerNodeIds().add("S15");
        context.putBean(ruleSet);

        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setCamp(CampType.RED);
        state.setCurrentNodeId("S15");
        context.putBean(state.getPlayerId(), state);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire beforeForce = (GameInquire) inquireMethod.invoke(director, 11);
        GameInquire forced = (GameInquire) inquireMethod.invoke(director, 12);

        assertThat(beforeForce.getPhase()).isEqualTo("NORMAL");
        assertThat(forced.getPhase()).isEqualTo("RUSH");
    }

    @Test
    void inquirePhaseUsesRemainingDeliveryRoundTrigger() throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_phase_deadline");
        RuntimeSettings runtimeSettings = new RuntimeSettings();
        runtimeSettings.setMaxGameRound(100);
        config.setRuntimeSettings(runtimeSettings);
        context.putBean(config);
        context.putBean(new GameBattlefield());
        context.putBean(new GameRoundManager());
        context.getRequiredBean(GameBattlefield.class).getGameMap().loadMap(map());

        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getRush().getTrigger().setMinRound(95);
        ruleSet.getRush().getTrigger().setForceRound(200);
        ruleSet.getRush().getTrigger().setRemainingDeliveryRound(5);
        context.putBean(ruleSet);
        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setCamp(CampType.RED);
        state.setCurrentNodeId("S01");
        context.putBean(state.getPlayerId(), state);

        Method inquireMethod = Director.class.getDeclaredMethod("inquire", int.class);
        inquireMethod.setAccessible(true);
        GameInquire beforeDeadline = (GameInquire) inquireMethod.invoke(director, 94);
        GameInquire deadline = (GameInquire) inquireMethod.invoke(director, 95);

        assertThat(beforeDeadline.getPhase()).isEqualTo("NORMAL");
        assertThat(deadline.getPhase()).isEqualTo("RUSH");
    }

    @Test
    void gameOverCapsTaskAndBountyScoreForUndeliveredPlayersFromRuleSet() {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_unfinished_score");
        context.putBean(config);
        context.putBean(new GameRoundManager());
        context.putBean(new GameBattlefield());

        GamePlayerMetadata metadata = new GamePlayerMetadata(1001);
        metadata.setPlayerName("red");
        metadata.setCamp(CampType.RED);
        metadata.setOnline(true);
        context.putBean(metadata.getPlayerId(), metadata);
        context.getRequiredBean(GameBattlefield.class).setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(metadata.getPlayerId(), metadata);
        }});

        LycheeRuleSet ruleSet = new LycheeRuleSet();
        ruleSet.getScoring().setUnfinishedTaskScoreCap(40);
        ruleSet.getScoring().setUnfinishedBountyScoreCap(15);
        context.putBean(ruleSet);

        LycheeTeamState state = new LycheeTeamState();
        state.setPlayerId(1001);
        state.setPlayerName("red");
        state.setCamp(CampType.RED);
        state.setTaskScore(95);
        state.setBountyScore(95);
        state.setPenaltyScore(5);
        context.putBean(state.getPlayerId(), state);

        GameOverMessage message = director.gameOverMessage();
        assertThat(message.getMsg_data().getOverReason()).isEqualTo("TIME_LIMIT");
        GameOverPlayer player = message.getMsg_data().getPlayers().get(0);
        LycheeScoreDetail scoreDetail = (LycheeScoreDetail) player.getScoreDetail();

        assertThat(scoreDetail.getDelivery()).isZero();
        assertThat(scoreDetail.getGoodFruit()).isZero();
        assertThat(scoreDetail.getFreshness()).isZero();
        assertThat(scoreDetail.getTime()).isZero();
        assertThat(scoreDetail.getTasks()).isEqualTo(40);
        assertThat(scoreDetail.getBounty()).isEqualTo(15);
        assertThat(scoreDetail.getTotal()).isEqualTo(50);
        assertThat(player.getTotalScore()).isEqualTo(50);
    }

    @Test
    void gameOverMarksEqualScoresAsDrawWithoutWinner() {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_score_draw");
        context.putBean(config);
        context.putBean(new GameRoundManager());
        context.putBean(new LycheeRuleSet());

        GameBattlefield battlefield = new GameBattlefield();
        GamePlayerMetadata red = new GamePlayerMetadata(1001);
        red.setPlayerName("red");
        red.setCamp(CampType.RED);
        GamePlayerMetadata blue = new GamePlayerMetadata(2002);
        blue.setPlayerName("blue");
        blue.setCamp(CampType.BLUE);
        battlefield.setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(red.getPlayerId(), red);
            put(blue.getPlayerId(), blue);
        }});
        context.putBean(battlefield);

        LycheeTeamState redState = new LycheeTeamState();
        redState.setPlayerId(red.getPlayerId());
        redState.setPlayerName("red");
        redState.setCamp(CampType.RED);
        redState.setDelivered(true);
        redState.setTotalScore(88);
        redState.setScoreDetail(new LycheeScoreDetail());
        context.putBean(redState.getPlayerId(), redState);

        LycheeTeamState blueState = new LycheeTeamState();
        blueState.setPlayerId(blue.getPlayerId());
        blueState.setPlayerName("blue");
        blueState.setCamp(CampType.BLUE);
        blueState.setDelivered(true);
        blueState.setTotalScore(88);
        blueState.setScoreDetail(new LycheeScoreDetail());
        context.putBean(blueState.getPlayerId(), blueState);

        GameOverMessage message = director.gameOverMessage();

        assertThat(message.getMsg_data().getResultType()).isEqualTo("DRAW");
        assertThat(message.getMsg_data().getOverReason()).isEqualTo("SCORE_TIE");
        assertThat(message.getMsg_data().getWinnerPlayerId()).isNull();
    }

    @Test
    void replayOverContainsWinnerPlayersAndScoreDetail(@TempDir Path tempDir) throws Exception {
        Director director = Director.INSTANCE;
        GameContext context = director.getGameContext();
        context.clear();

        GameConfig config = new GameConfig();
        config.setMatchId("match_replay_over");
        context.putBean(config);
        context.putBean(new GameRoundManager());
        context.putBean(new LycheeRuleSet());

        GameBattlefield battlefield = new GameBattlefield();
        GamePlayerMetadata red = new GamePlayerMetadata(1001);
        red.setPlayerName("red");
        red.setCamp(CampType.RED);
        GamePlayerMetadata blue = new GamePlayerMetadata(2002);
        blue.setPlayerName("blue");
        blue.setCamp(CampType.BLUE);
        battlefield.setGamePlayers(new HashMap<Integer, GamePlayerMetadata>() {{
            put(red.getPlayerId(), red);
            put(blue.getPlayerId(), blue);
        }});
        context.putBean(battlefield);

        LycheeScoreDetail redScore = new LycheeScoreDetail();
        redScore.setDelivery(300);
        redScore.setTotal(77);
        LycheeTeamState redState = new LycheeTeamState();
        redState.setPlayerId(red.getPlayerId());
        redState.setPlayerName("red");
        redState.setCamp(CampType.RED);
        redState.setDelivered(true);
        redState.setScoreDetail(redScore);
        redState.setTotalScore(77);
        context.putBean(redState.getPlayerId(), redState);

        LycheeScoreDetail blueScore = new LycheeScoreDetail();
        blueScore.setTotal(33);
        LycheeTeamState blueState = new LycheeTeamState();
        blueState.setPlayerId(blue.getPlayerId());
        blueState.setPlayerName("blue");
        blueState.setCamp(CampType.BLUE);
        blueState.setDelivered(true);
        blueState.setScoreDetail(blueScore);
        blueState.setTotalScore(33);
        context.putBean(blueState.getPlayerId(), blueState);

        Path replayPath = tempDir.resolve("over.txt");
        Path debugReplayPath = tempDir.resolve("debug_replay.txt");
        ReplayMachine.INSTANCE.setReplayFilePath(replayPath.toString());
        ReplayMachine.INSTANCE.setDebugReplayFilePath(debugReplayPath.toString());
        ReplayMachine.INSTANCE.reset();

        director.gameOverMessage();

        JSONObject overFrame = JSON.parseObject(readUtf8(replayPath));
        assertThat(overFrame.getString("type")).isEqualTo("over");
        assertThat(overFrame.getString("matchId")).isEqualTo("match_replay_over");
        assertThat(overFrame.getString("resultType")).isEqualTo("NORMAL");
        assertThat(overFrame.getString("overReason")).isEqualTo("ALL_DELIVERED");
        assertThat(overFrame.getIntValue("winnerPlayerId")).isEqualTo(1001);
        assertThat(overFrame.getJSONArray("players")).hasSize(2);
        JSONObject redFrame = overFrame.getJSONArray("players")
                .stream()
                .map(JSONObject.class::cast)
                .filter(player -> player.getIntValue("playerId") == 1001)
                .findFirst()
                .orElseThrow(() -> new AssertionError("red player missing from replay over frame"));
        assertThat(redFrame.getJSONObject("scoreDetail").getIntValue("total")).isEqualTo(77);

        assertThat(Files.exists(debugReplayPath)).isTrue();
        JSONObject debugOverFrame = JSON.parseObject(readUtf8(debugReplayPath));
        assertThat(debugOverFrame.getString("type")).isEqualTo("debug_over");
        assertThat(debugOverFrame.getString("matchId")).isEqualTo("match_replay_over");
        assertThat(debugOverFrame.getIntValue("overRound")).isEqualTo(overFrame.getIntValue("overRound"));
        assertThat(debugOverFrame.getString("resultType")).isEqualTo("NORMAL");
        assertThat(debugOverFrame.getString("overReason")).isEqualTo("ALL_DELIVERED");
        assertThat(debugOverFrame.getIntValue("winnerPlayerId")).isEqualTo(1001);
        assertThat(debugOverFrame.getJSONArray("players")).hasSize(2);
        assertThat(debugOverFrame.getJSONArray("players").getJSONObject(0).getJSONObject("scoreDetail")).isNotNull();
    }

    private String readUtf8(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    private LycheeScoutMarker scoutMarker(String nodeId, int expireRound, int remainingTriggers, int processReduceRound) {
        LycheeScoutMarker marker = new LycheeScoutMarker();
        marker.setNodeId(nodeId);
        marker.setExpireRound(expireRound);
        marker.setRemainingTriggers(remainingTriggers);
        marker.setProcessReduceRound(processReduceRound);
        return marker;
    }

    private GameStartMap map() {
        GameStartMap map = new GameStartMap();
        map.setMaxX(3);
        map.setMaxY(1);
        map.setData("101,114,115");

        GameMapNode start = new GameMapNode();
        start.setNodeId("S01");
        start.setName("start");
        start.setStart(true);
        start.setX(0);

        GameMapNode gate = new GameMapNode();
        gate.setNodeId("S14");
        gate.setName("gate");
        gate.setNodeType("GATE");
        gate.setX(1);

        GameMapNode terminal = new GameMapNode();
        terminal.setNodeId("S15");
        terminal.setName("terminal");
        terminal.setTerminal(true);
        terminal.setNodeType("PALACE");
        terminal.setX(2);
        map.setNodes(java.util.Arrays.asList(start, gate, terminal));

        GameMapEdge startToGate = new GameMapEdge();
        startToGate.setEdgeId("E01");
        startToGate.setFromNode("S01");
        startToGate.setToNode("S14");
        startToGate.setRouteType("ROAD");
        startToGate.setDistance(1);
        startToGate.setBidirectional(true);

        GameMapEdge gateToTerminal = new GameMapEdge();
        gateToTerminal.setEdgeId("E02");
        gateToTerminal.setFromNode("S14");
        gateToTerminal.setToNode("S15");
        gateToTerminal.setRouteType("ROAD");
        gateToTerminal.setDistance(1);
        gateToTerminal.setBidirectional(true);
        map.setEdges(java.util.Arrays.asList(startToGate, gateToTerminal));
        return map;
    }
}
