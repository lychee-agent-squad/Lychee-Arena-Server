package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameBattlefield;
import com.huawei.game.Game.GameStatus;
import com.huawei.game.Game.GameRoundManager;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.model.GameActions;
import com.huawei.game.model.GameReady;
import com.huawei.game.model.GameRegistration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DirectorLifecycleTest {
    private static final String RESULT_CSV_HEADER =
            "team_id,online,round,good_fruit_number,freshness,total_score,score_delivery,score_good_fruit,"
                    + "score_freshness,score_time,score_tasks,score_bounty,score_penalty,main_route,road_rounds,"
                    + "water_rounds,mountain_rounds,branch_rounds,route_switch_count,route_task_score,"
                    + "route_resource_count,progress,player_name";

    @AfterEach
    void clearOverrides() {
        System.clearProperty("game.player.number");
        System.clearProperty("game.output.replayFilePath");
        System.clearProperty("game.output.debugReplayFilePath");
        System.clearProperty("game.output.debugReplayEnabled");
        System.clearProperty("game.output.dataFilePath");
        System.clearProperty("game.output.directory");
        System.clearProperty("game.runtimeSettings.roundMaxTimeout");
        System.clearProperty("game.runtimeSettings.resolveWhenAllActionsSubmitted");
        System.clearProperty("game.localOpponent");
        System.clearProperty("game.startupMode");
        System.clearProperty("game.debugVisibility");
        System.clearProperty("game.matchId");
        System.clearProperty("game.seed");
        System.clearProperty("game.campPolicy");
        System.clearProperty("game.player.joinIds");
        System.clearProperty("game.player.redPlayerId");
        System.clearProperty("game.player.bluePlayerId");
        Director.INSTANCE.getGameContext().clear();
    }

    @Test
    void resetRejectsSinglePlayerConfiguration() {
        System.setProperty("game.player.number", "1");

        assertThatThrownBy(Director.INSTANCE::reset)
                .isInstanceOf(GameException.class)
                .hasMessageContaining("exactly 2");
    }

    @Test
    void configuredMatchIdIsUsedInStartMessage(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.matchId", "debug-001");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();

        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        assertThat(frame(redStart.get(0)).getJSONObject("msg_data").getString("matchId"))
                .isEqualTo("debug-001");
        assertThat(frame(blueStart.get(0)).getJSONObject("msg_data").getString("matchId"))
                .isEqualTo("debug-001");
    }

    @Test
    void swapBySeedCampPolicyKeepsConfiguredOrderForEvenSeed(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.seed", "20260618");
        System.setProperty("game.campPolicy", "swap-by-seed");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();

        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        JSONObject start = frame(redStart.get(0)).getJSONObject("msg_data");
        assertThat(playerIdForTeam(start, "RED")).isEqualTo(1001);
        assertThat(playerIdForTeam(start, "BLUE")).isEqualTo(2002);
    }

    @Test
    void swapBySeedCampPolicySwapsConfiguredOrderForOddSeed(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.seed", "20260619");
        System.setProperty("game.campPolicy", "swap-by-seed");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();

        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        JSONObject start = frame(redStart.get(0)).getJSONObject("msg_data");
        assertThat(playerIdForTeam(start, "RED")).isEqualTo(2002);
        assertThat(playerIdForTeam(start, "BLUE")).isEqualTo(1001);
    }

    @Test
    void joinIdsOnlyWhitelistPlayersAndDoNotForceCampOrder(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.campPolicy", "fixed");
        System.setProperty("game.player.joinIds", "2002,1001");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> firstStart = new ArrayList<>();
        List<String> secondStart = new ArrayList<>();

        director.registerPlayer(registration(2002, "join-first"), firstStart::add);
        director.registerPlayer(registration(1001, "join-second"), secondStart::add);

        JSONObject start = frame(firstStart.get(0)).getJSONObject("msg_data");
        assertThat(playerIdForTeam(start, "RED")).isEqualTo(1001);
        assertThat(playerIdForTeam(start, "BLUE")).isEqualTo(2002);
    }

    @Test
    void registrationOutsideWhitelistReturnsError(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.player.joinIds", "1001,2002");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> messages = new ArrayList<>();

        director.registerPlayer(registration(3003, "outsider"), messages::add);

        assertThat(messages).hasSize(1);
        JSONObject error = frame(messages.get(0));
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("PLAYER_NOT_ALLOWED");
        assertThat(director.getGameContext().getBeansOfType(com.huawei.game.Game.GamePlayerMetadata.class))
                .doesNotContainKey("3003");
    }

    @Test
    void registrationAfterMatchStartReturnsError(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        List<String> lateMessages = new ArrayList<>();

        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);
        director.registerPlayer(registration(3003, "late"), lateMessages::add);

        assertThat(lateMessages).hasSize(1);
        JSONObject error = frame(lateMessages.get(0));
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("MATCH_ALREADY_STARTED");
        assertThat(director.getGameContext().getBeansOfType(com.huawei.game.Game.GamePlayerMetadata.class))
                .doesNotContainKey("3003");
    }

    @Test
    void explicitCampPlayerIdsCanFixMirrorAuditAssignment(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.campPolicy", "fixed");
        System.setProperty("game.player.joinIds", "1001,2002");
        System.setProperty("game.player.redPlayerId", "2002");
        System.setProperty("game.player.bluePlayerId", "1001");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> firstStart = new ArrayList<>();
        List<String> secondStart = new ArrayList<>();

        director.registerPlayer(registration(1001, "blue-slot"), firstStart::add);
        director.registerPlayer(registration(2002, "red-slot"), secondStart::add);

        JSONObject start = frame(firstStart.get(0)).getJSONObject("msg_data");
        assertThat(playerIdForTeam(start, "RED")).isEqualTo(2002);
        assertThat(playerIdForTeam(start, "BLUE")).isEqualTo(1001);
    }

    @Test
    void registrationStartReadyAndFirstInquireLifecycle(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);
        assertThat(redStart).isEmpty();

        director.registerPlayer(registration(2002, "blue"), blueStart::add);
        assertThat(redStart).hasSize(1);
        assertThat(blueStart).hasSize(1);
        JSONObject start = frame(redStart.get(0));
        assertThat(start.getString("msg_name")).isEqualTo("start");
        assertThat(start.getJSONObject("msg_data").getJSONArray("players")).hasSize(2);
        assertThat(start.getJSONObject("msg_data").getJSONObject("map").getIntValue("maxX")).isEqualTo(80);
        assertThat(start.getJSONObject("msg_data").getJSONArray("resources")).isNotEmpty();
        assertThat(start.getJSONObject("msg_data").getJSONArray("taskTemplates")).isNotEmpty();
        String matchId = start.getJSONObject("msg_data").getString("matchId");

        List<String> redInquire = new ArrayList<>();
        List<String> blueInquire = new ArrayList<>();
        director.playerReady(ready(1001, matchId, 1), redInquire::add);
        assertThat(redInquire).isEmpty();

        director.playerReady(ready(2002, matchId, 1), blueInquire::add);
        assertThat(redInquire).hasSize(1);
        assertThat(blueInquire).hasSize(1);
        JSONObject inquire = frame(redInquire.get(0));
        assertThat(inquire.getString("msg_name")).isEqualTo("inquire");
        assertThat(inquire.getJSONObject("msg_data").getIntValue("round")).isEqualTo(1);
        assertThat(inquire.getJSONObject("msg_data").getJSONArray("players")).hasSize(2);
        assertThat(inquire.getJSONObject("msg_data").getJSONArray("players")
                .stream()
                .map(JSONObject.class::cast)
                .map(player -> player.getBooleanValue("online")))
                .containsOnly(true);
    }

    @Test
    void localWaitOpponentLetsSingleClientStartAndAutoSubmitsWait(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.localOpponent", "wait");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> playerMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "player"), playerMessages::add);

        assertThat(playerMessages).hasSize(1);
        JSONObject start = frame(playerMessages.get(0));
        assertThat(start.getString("msg_name")).isEqualTo("start");
        assertThat(start.getJSONObject("msg_data").getJSONArray("players")).hasSize(2);
        String matchId = start.getJSONObject("msg_data").getString("matchId");

        director.playerReady(ready(1001, matchId, 1), playerMessages::add);

        assertThat(director.getGameContext().getRequiredBean(GameBattlefield.class).getStatus())
                .isEqualTo(GameStatus.RUNNING);
        assertThat(playerMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");
        assertThat(director.getGameContext()
                .getRequiredBean(com.huawei.game.Game.GamePlayerMetadata.class, 2002).isOnline()).isTrue();

        GameActions wait = waitAction(1001, 1);
        wait.setMatchId(matchId);
        director.playerAction(wait, playerMessages::add);

        GameActions localAction = director.getGameContext().getRequiredBean(GameRoundManager.class)
                .getPlayerGameActions().get(1).get(2002);
        assertThat(localAction).isNotNull();
        assertThat(localAction.isServerGeneratedMissingAction()).isFalse();
        assertThat(localAction.getActions()).singleElement()
                .satisfies(action -> {
                    assertThat(action.getAction()).isEqualTo(ActionType.WAIT);
                    assertThat(action.isSystemGenerated()).isTrue();
                });
    }

    @Test
    void localBaselineOpponentMovesAlongMainRouteAfterSingleClientAction(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.localOpponent", "baseline");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> playerMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "player"), playerMessages::add);
        String matchId = frame(playerMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), playerMessages::add);

        GameActions wait = waitAction(1001, 1);
        wait.setMatchId(matchId);
        director.playerAction(wait, playerMessages::add);

        GameActions localAction = director.getGameContext().getRequiredBean(GameRoundManager.class)
                .getPlayerGameActions().get(1).get(2002);
        assertThat(localAction).isNotNull();
        assertThat(localAction.getActions()).singleElement()
                .satisfies(action -> {
                    assertThat(action.getAction()).isEqualTo(ActionType.MOVE);
                    assertThat(action.getTargetNodeId()).isEqualTo("S06");
                    assertThat(action.isSystemGenerated()).isTrue();
                });
    }

    @Test
    void startMatchGeneratesOutputFilesDirectlyUnderOutputDirectory(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        String replayFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getReplayFilePath();
        String debugReplayFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getDebugReplayFilePath();
        String clientDebugSummaryFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getClientDebugSummaryFilePath();
        String dataFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getDataFilePath();

        assertThat(replayFilePath).isEqualTo(tempDir.resolve("replay.txt").toString());
        assertThat(debugReplayFilePath).isEmpty();
        assertThat(clientDebugSummaryFilePath).isEmpty();
        assertThat(dataFilePath).isEqualTo(tempDir.resolve("data.csv").toString());
        assertThat(Files.exists(Paths.get(replayFilePath))).isTrue();
        assertThat(Files.exists(tempDir.resolve("debug_replay.txt"))).isFalse();
        assertThat(Files.exists(tempDir.resolve("client_debug.txt"))).isFalse();
    }

    @Test
    void startMatchGeneratesDebugReplayOnlyWhenEnabled(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.output.debugReplayEnabled", "true");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        String debugReplayFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getDebugReplayFilePath();

        assertThat(debugReplayFilePath).isEqualTo(tempDir.resolve("debug_replay.txt").toString());
        assertThat(Files.exists(Paths.get(debugReplayFilePath))).isTrue();
    }

    @Test
    void clientDebugSummaryStartKeepsOnlyNonDefaultRuntimeModeFields(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.startupMode", "client-debug");
        System.setProperty("game.localOpponent", "baseline");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);

        String clientDebugSummaryFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getClientDebugSummaryFilePath();
        assertThat(clientDebugSummaryFilePath).isEqualTo(tempDir.resolve("client_debug.txt").toString());
        JSONObject summaryStart = JSON.parseObject(
                Files.readAllLines(Paths.get(clientDebugSummaryFilePath), StandardCharsets.UTF_8).get(0));

        assertThat(summaryStart.getString("type")).isEqualTo("summary_start");
        assertThat(summaryStart.getString("startupMode")).isEqualTo("client-debug");
        assertThat(summaryStart.getString("localOpponent")).isEqualTo("baseline");
        assertThat(summaryStart).doesNotContainKey("seedHash");
    }

    @Test
    void clientDebugSummaryRoundAndOverOmitRuntimeModeFields(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.startupMode", "client-debug");
        System.setProperty("game.localOpponent", "baseline");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), redMessages::add);

        GameActions redWait = waitAction(1001, 1);
        redWait.setMatchId(matchId);
        director.playerAction(redWait, redMessages::add);
        directPlay(director);
        director.getGameContext().getRequiredBean(GameBattlefield.class).setStatus(GameStatus.OVER);
        director.gameOverMessage();

        String clientDebugSummaryFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getClientDebugSummaryFilePath();
        List<JSONObject> records = Files.readAllLines(Paths.get(clientDebugSummaryFilePath), StandardCharsets.UTF_8)
                .stream()
                .map(JSON::parseObject)
                .collect(Collectors.toList());
        JSONObject summaryRound = records.stream()
                .filter(record -> "summary_round".equals(record.getString("type")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing summary_round"));
        JSONObject summaryOver = records.stream()
                .filter(record -> "summary_over".equals(record.getString("type")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing summary_over"));

        assertThat(summaryRound).doesNotContainKey("startupMode")
                .doesNotContainKey("localOpponent")
                .doesNotContainKey("seedHash");
        assertThat(summaryOver).doesNotContainKey("startupMode")
                .doesNotContainKey("localOpponent")
                .doesNotContainKey("seedHash");
    }

    @Test
    void startMatchGeneratesUniqueMatchIdForCurrentGame(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        String redMatchId = frame(redStart.get(0)).getJSONObject("msg_data").getString("matchId");
        String blueMatchId = frame(blueStart.get(0)).getJSONObject("msg_data").getString("matchId");
        String configMatchId = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getMatchId();

        assertThat(redMatchId).isEqualTo(blueMatchId).isEqualTo(configMatchId);
        assertThat(redMatchId).isNotEqualTo("match_001");
        assertThat(redMatchId).matches("match_\\d{8}_\\d{6}_\\d{3}_(1001_vs_2002|2002_vs_1001)_[0-9a-f]{8}");
    }

    @Test
    void gameOverMessageWritesResultFileWhenBattlefieldWasAlreadyMarkedOver(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redStart = new ArrayList<>();
        List<String> blueStart = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redStart::add);
        director.registerPlayer(registration(2002, "blue"), blueStart::add);

        String dataFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getDataFilePath();

        director.getGameContext().getRequiredBean(GameBattlefield.class).setStatus(GameStatus.OVER);
        director.gameOverMessage();

        assertThat(Files.exists(Paths.get(dataFilePath))).isTrue();
        List<String> lines = Files.readAllLines(Paths.get(dataFilePath), StandardCharsets.UTF_8);
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0)).isEqualTo(RESULT_CSV_HEADER);
        assertThat(lines).anySatisfy(line -> assertThat(line).startsWith("1001,FALSE,"));
        assertThat(lines).anySatisfy(line -> assertThat(line).startsWith("2002,FALSE,"));
    }

    @Test
    void postGameOverHeartbeatDoesNotRewriteResultFileWithLaterOfflineState(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), redMessages::add);
        director.playerReady(ready(2002, matchId, 1), blueMessages::add);

        String dataFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getDataFilePath();

        director.getGameContext().getRequiredBean(GameBattlefield.class).setStatus(GameStatus.OVER);
        director.gameOverMessage();
        List<String> firstResult = Files.readAllLines(Paths.get(dataFilePath), StandardCharsets.UTF_8);
        assertThat(firstResult).anySatisfy(line -> assertThat(line).startsWith("1001,TRUE,"));
        assertThat(firstResult).anySatisfy(line -> assertThat(line).startsWith("2002,TRUE,"));

        director.breakDown(2002);
        GameActions heartbeat = new GameActions();
        heartbeat.setMatchId(matchId);
        heartbeat.setPlayerId(1001);
        heartbeat.setRound(1);
        director.playerAction(heartbeat, redMessages::add);

        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .contains("over");
        assertThat(Files.readAllLines(Paths.get(dataFilePath), StandardCharsets.UTF_8))
                .isEqualTo(firstResult);
    }

    @Test
    void advancesRoundImmediatelyWhenAllActionsArrive(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());
        System.setProperty("game.runtimeSettings.roundMaxTimeout", "500");

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), redMessages::add);
        director.playerReady(ready(2002, matchId, 1), blueMessages::add);

        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");
        assertThat(blueMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire");

        GameActions redWait = waitAction(1001, 1);
        redWait.setMatchId(matchId);
        GameActions blueWait = waitAction(2002, 1);
        blueWait.setMatchId(matchId);
        director.playerAction(redWait, redMessages::add);
        director.playerAction(blueWait, blueMessages::add);

        assertThat(director.getGameContext().getRequiredBean(GameRoundManager.class).getRound()).isEqualTo(2);
        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire", "inquire");
        assertThat(blueMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("start", "inquire", "inquire");
    }

    @Test
    void breakdownOnlyMarksPlayerOfflineAndDoesNotEndMatchImmediately(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), redMessages::add);
        director.playerReady(ready(2002, matchId, 1), blueMessages::add);

        director.breakDown(1001);

        assertThat(director.isGameOver()).isFalse();
        assertThat(director.getGameContext().getRequiredBean(GameBattlefield.class).getStatus())
                .isEqualTo(GameStatus.RUNNING);
        assertThat(director.getGameContext()
                .getRequiredBean(com.huawei.game.Game.GamePlayerMetadata.class, 1001).isOnline()).isFalse();
        assertThat(director.getGameContext()
                .getRequiredBean(com.huawei.game.Game.LycheeTeamState.class, 1001).isOnline()).isFalse();
    }

    @Test
    void singleRetiredPlayerLosesToRemainingPlayerInGameOver(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        director.registerPlayer(registration(1001, "red"), ignored -> {
        });
        director.registerPlayer(registration(2002, "blue"), ignored -> {
        });
        director.getGameContext().getRequiredBean(com.huawei.game.Game.LycheeTeamState.class, 1001)
                .setRetired(true);

        JSONObject over = (JSONObject) JSON.toJSON(director.gameOverMessage().getMsg_data());

        assertThat(over.getString("resultType")).isEqualTo("FORFEIT");
        assertThat(over.getString("overReason")).isEqualTo("SINGLE_RETIRED");
        assertThat(over.getIntValue("winnerPlayerId")).isEqualTo(2002);
    }

    @Test
    void bothRetiredAndScoreTieUseNullWinnerPlayerId(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        director.registerPlayer(registration(1001, "red"), ignored -> {
        });
        director.registerPlayer(registration(2002, "blue"), ignored -> {
        });
        director.getGameContext().getRequiredBean(com.huawei.game.Game.LycheeTeamState.class, 1001)
                .setRetired(true);
        director.getGameContext().getRequiredBean(com.huawei.game.Game.LycheeTeamState.class, 2002)
                .setRetired(true);

        JSONObject invalid = (JSONObject) JSON.toJSON(director.gameOverMessage().getMsg_data());

        assertThat(invalid.getString("resultType")).isEqualTo("INVALID");
        assertThat(invalid.getString("overReason")).isEqualTo("BOTH_RETIRED");
        assertThat(invalid.get("winnerPlayerId")).isNull();

        director.reset();
        director.registerPlayer(registration(1001, "red"), ignored -> {
        });
        director.registerPlayer(registration(2002, "blue"), ignored -> {
        });

        JSONObject draw = (JSONObject) JSON.toJSON(director.gameOverMessage().getMsg_data());

        assertThat(draw.getString("resultType")).isEqualTo("DRAW");
        assertThat(draw.get("winnerPlayerId")).isNull();
    }

    @Test
    void playerActionRejectsWrongMatchWrongRoundAndDuplicateSubmissions(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), redMessages::add);
        director.playerReady(ready(2002, matchId, 1), blueMessages::add);
        redMessages.clear();
        String currentMatchId = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getMatchId();

        GameActions missingMatch = waitAction(1001, 1);
        director.playerAction(missingMatch, redMessages::add);

        GameActions wrongMatch = waitAction(1001, 1);
        wrongMatch.setMatchId("wrong_match");
        director.playerAction(wrongMatch, redMessages::add);

        GameActions futureRound = waitAction(1001, 2);
        futureRound.setMatchId(currentMatchId);
        director.playerAction(futureRound, redMessages::add);

        GameActions valid = waitAction(1001, 1);
        valid.setMatchId(currentMatchId);
        director.playerAction(valid, redMessages::add);

        GameActions duplicate = waitAction(1001, 1);
        duplicate.setMatchId(currentMatchId);
        director.playerAction(duplicate, redMessages::add);

        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("error", "error", "error", "error");
        assertThat(frame(redMessages.get(0)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("MATCH_ID_MISMATCH");
        assertThat(frame(redMessages.get(1)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("MATCH_ID_MISMATCH");
        assertThat(frame(redMessages.get(2)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("ACTION_TOO_LATE");
        assertThat(frame(redMessages.get(3)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("DUPLICATE_ACTION");
        assertThat(director.getGameContext().getRequiredBean(GameRoundManager.class)
                .getCurrentRoundActions().get(1001).getActions()).hasSize(1);
    }

    @Test
    void playerReadyRejectsMissingWrongMatchAndWrongRound(@TempDir Path tempDir) {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        redMessages.clear();

        director.playerReady(ready(1001), redMessages::add);
        director.playerReady(ready(1001, "wrong_match", 1), redMessages::add);
        director.playerReady(ready(1001, matchId, 2), redMessages::add);

        assertThat(redMessages).extracting(message -> frame(message).getString("msg_name"))
                .containsExactly("error", "error", "error");
        assertThat(frame(redMessages.get(0)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("MATCH_ID_MISMATCH");
        assertThat(frame(redMessages.get(1)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("MATCH_ID_MISMATCH");
        assertThat(frame(redMessages.get(2)).getJSONObject("msg_data").getString("errorCode"))
                .isEqualTo("ACTION_TOO_LATE");
    }

    @Test
    void emptyActionPackageIsHeartbeatAndKeepsMovingTeamGliding(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        List<String> redMessages = new ArrayList<>();
        List<String> blueMessages = new ArrayList<>();
        director.registerPlayer(registration(1001, "red"), redMessages::add);
        director.registerPlayer(registration(2002, "blue"), blueMessages::add);
        String matchId = frame(redMessages.get(0)).getJSONObject("msg_data").getString("matchId");
        director.playerReady(ready(1001, matchId, 1), redMessages::add);
        director.playerReady(ready(2002, matchId, 1), blueMessages::add);

        GameActions move = waitAction(1001, 1);
        move.setMatchId(matchId);
        move.getActions().clear();
        move.getActions().add(RoleAction.builder().action(ActionType.MOVE).targetNodeId("S02").build());
        director.playerAction(move, redMessages::add);
        GameActions blueWait = waitAction(2002, 1);
        blueWait.setMatchId(matchId);
        director.playerAction(blueWait, blueMessages::add);
        int beforeProgress = director.getGameContext()
                .getRequiredBean(com.huawei.game.Game.LycheeTeamState.class, 1001)
                .getEdgeProgressMs();

        GameActions heartbeat = new GameActions();
        heartbeat.setMatchId(matchId);
        heartbeat.setPlayerId(1001);
        heartbeat.setRound(2);
        director.playerAction(heartbeat, redMessages::add);
        GameActions blueWaitRound2 = waitAction(2002, 2);
        blueWaitRound2.setMatchId(matchId);
        director.playerAction(blueWaitRound2, blueMessages::add);

        assertThat(director.getGameContext()
                .getRequiredBean(com.huawei.game.Game.LycheeTeamState.class, 1001)
                .getEdgeProgressMs()).isGreaterThan(beforeProgress);
        assertThat(director.getGameContext().getRequiredBean(GameRoundManager.class)
                .getPlayerGameActions().get(2).get(1001).getActions()).isEmpty();
    }

    @Test
    void gameOverWritesRefereeResultFileFromGameOverData(@TempDir Path tempDir) throws Exception {
        System.setProperty("game.output.directory", tempDir.toString());

        Director director = Director.INSTANCE;
        director.reset();
        director.registerPlayer(registration(1001, "red"), ignored -> {
        });
        director.registerPlayer(registration(2002, "blue"), ignored -> {
        });
        String dataFilePath = director.getGameContext()
                .getRequiredBean(com.huawei.game.config.GameConfig.class)
                .getOutput()
                .getDataFilePath();

        director.gameOver();

        List<String> lines = Files.readAllLines(Paths.get(dataFilePath), StandardCharsets.UTF_8);
        List<Integer> playerIds = lines
                .stream()
                .skip(1)
                .map(line -> Integer.parseInt(line.split(",", -1)[0]))
                .collect(Collectors.toList());
        assertThat(lines).hasSize(3);
        assertThat(lines.get(0)).isEqualTo(RESULT_CSV_HEADER);
        assertThat(playerIds).containsExactlyInAnyOrder(1001, 2002);
    }

    private GameRegistration registration(int playerId, String name) {
        GameRegistration registration = new GameRegistration();
        registration.setPlayerId(playerId);
        registration.setPlayerName(name);
        registration.setVersion("test");
        return registration;
    }

    private GameReady ready(int playerId) {
        GameReady ready = new GameReady();
        ready.setPlayerId(playerId);
        return ready;
    }

    private GameReady ready(int playerId, String matchId, int round) {
        GameReady ready = ready(playerId);
        ready.setMatchId(matchId);
        ready.setRound(round);
        return ready;
    }

    private GameActions waitAction(int playerId, int round) {
        GameActions actions = new GameActions();
        actions.setPlayerId(playerId);
        actions.setRound(round);
        actions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        return actions;
    }

    private JSONObject frame(String message) {
        return JSON.parseObject(message.substring(5));
    }

    private int playerIdForTeam(JSONObject start, String teamId) {
        return start.getJSONArray("players")
                .stream()
                .map(JSONObject.class::cast)
                .filter(player -> teamId.equals(player.getString("teamId")))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing team: " + teamId))
                .getIntValue("playerId");
    }

    private void directPlay(Director director) throws Exception {
        Method method = Director.class.getDeclaredMethod("directPlay");
        method.setAccessible(true);
        method.invoke(director);
    }
}
