package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.CampType;
import com.huawei.game.Game.GameOver;
import com.huawei.game.Game.GameOverPlayer;
import com.huawei.game.Game.GameStart;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GameStartPlayer;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeTeamState;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.model.GameActions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ServerAuditLoggerTest {
    @Test
    void sanitizePayloadMasksSensitiveFieldsAndKeepsOneLine() {
        String payload = "{\"msg_name\":\"start\",\"msg_data\":{\"seed\":123456,"
                + "\"seedHash\":\"sha256:public-hash\",\"token\":\"client-token\","
                + "\"nested\":{\"password\":\"secret\\nvalue\"}}}";

        String sanitized = ServerAuditLogger.sanitizePayload(payload);

        JSONObject root = JSON.parseObject(sanitized);
        JSONObject data = root.getJSONObject("msg_data");
        assertThat(data.getString("seed")).isEqualTo("***");
        assertThat(data.getString("seedHash")).isEqualTo("sha256:public-hash");
        assertThat(data.getString("token")).isEqualTo("***");
        assertThat(data.getJSONObject("nested").getString("password")).isEqualTo("***");
        assertThat(sanitized).doesNotContain("\n");
        assertThat(sanitized).doesNotContain("\r");
    }

    @Test
    void sanitizePayloadTruncatesLongPayload() {
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < ServerAuditLogger.MAX_PAYLOAD_CHARS + 100; i++) {
            builder.append('x');
        }

        String sanitized = ServerAuditLogger.sanitizePayload(builder.toString());

        assertThat(sanitized).contains("<truncated:");
        assertThat(sanitized.length()).isLessThan(ServerAuditLogger.MAX_PAYLOAD_CHARS + 64);
    }

    @Test
    void framePayloadRemovesProtocolLengthPrefix() {
        assertThat(ServerAuditLogger.framePayload("00013{\"msg\":\"ok\"}")).isEqualTo("{\"msg\":\"ok\"}");
        assertThat(ServerAuditLogger.framePayload("bad-frame")).isEqualTo("bad-frame");
    }

    @Test
    void routineAuditFlowWritesToInfoLog(@TempDir Path tempDir) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(tempDir);
        try {
            GameActions actions = new GameActions();
            actions.setMatchId("match-light-log");
            actions.setPlayerId(1001);
            actions.setRound(9);
            actions.getActions().add(RoleAction.builder()
                    .action(ActionType.MOVE)
                    .targetNodeId("S99_FULL_PAYLOAD_ONLY")
                    .build());

            ServerAuditLogger.received(new java.net.InetSocketAddress("127.0.0.1", 30101),
                    "action", 1001, 9,
                    "{\"msg_name\":\"action\",\"msg_data\":{\"targetNodeId\":\"S99_FULL_PAYLOAD_ONLY\"}}");
            ServerAuditLogger.actionAccepted("match-light-log", actions);
            ServerAuditLogger.roundResolveStart("match-light-log", 9,
                    Collections.singletonMap(actions.getPlayerId(), actions));
            ServerAuditLogger.sent("match-light-log", 9, 1001, "inquire",
                    "00100{\"msg_name\":\"inquire\",\"msg_data\":{\"nodes\":[{\"nodeId\":\"S99_FULL_PAYLOAD_ONLY\"}]}}");
            ServerAuditLogger.roundResolveEnd("match-light-log", 9,
                    Collections.singletonList(LycheeReplayEvent.of(9, "MOVE_PROGRESS", 1)
                            .put("targetNodeId", "S99_FULL_PAYLOAD_ONLY")));

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .contains("\"event\":\"RECEIVE\"")
                    .contains("\"messageName\":\"action\"")
                    .contains("\"event\":\"ACTION_ACCEPTED\"")
                    .contains("\"actionTypes\":[\"MOVE\"]")
                    .contains("\"event\":\"ROUND_RESOLVE_START\"")
                    .contains("\"event\":\"SEND\"")
                    .contains("\"messageName\":\"inquire\"")
                    .contains("\"event\":\"ROUND_RESOLVE_END\"")
                    .contains("\"eventTypes\":{\"MOVE_PROGRESS\":1}")
                    .doesNotContain("S99_FULL_PAYLOAD_ONLY")
                    .doesNotContain("\"payload\":\"");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void keyProtocolMessagesRemainVisibleInInfoLog(@TempDir Path tempDir) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(tempDir);
        try {
            ServerAuditLogger.received(new java.net.InetSocketAddress("127.0.0.1", 30101),
                    "registration", 1001, null,
                    "{\"msg_name\":\"registration\",\"msg_data\":{\"playerId\":1001}}");
            ServerAuditLogger.received(new java.net.InetSocketAddress("127.0.0.1", 30101),
                    "ready", 1001, 1,
                    "{\"msg_name\":\"ready\",\"msg_data\":{\"playerId\":1001}}");
            ServerAuditLogger.sent("match-visible-log", 0, 1001, "start",
                    "00042{\"msg_name\":\"start\",\"msg_data\":{}}");
            ServerAuditLogger.sent("match-visible-log", 12, 1001, "error",
                    "00042{\"msg_name\":\"error\",\"msg_data\":{}}");
            ServerAuditLogger.sent("match-visible-log", 600, 1001, "over",
                    "00041{\"msg_name\":\"over\",\"msg_data\":{}}");

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .contains("\"event\":\"RECEIVE\"")
                    .contains("\"messageName\":\"registration\"")
                    .contains("\"messageName\":\"ready\"")
                    .contains("\"event\":\"SEND\"")
                    .contains("\"messageName\":\"start\"")
                    .contains("\"messageName\":\"error\"")
                    .contains("\"messageName\":\"over\"");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void matchStartSummaryWritesReadableOneLineMatchContext(@TempDir Path tempDir) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(tempDir);
        try {
            GameConfig config = new GameConfig();
            config.setMatchId("match-start-summary");
            config.setStartupMode("client-debug");
            config.setDebugVisibility("summary");
            config.setLocalOpponent("baseline");
            config.setSeed(20260618L);
            config.getOutput().setReplayFilePath("E:\\log\\replay.txt");
            config.getOutput().setClientDebugSummaryFilePath("E:\\log\\client_debug.txt");

            GameStartPlayer red = new GameStartPlayer();
            red.setPlayerId(1001);
            red.setTeamId("RED");
            red.setCamp(1);
            red.setName("red-client");
            GameStartPlayer blue = new GameStartPlayer();
            blue.setPlayerId(2002);
            blue.setTeamId("BLUE");
            blue.setCamp(2);
            blue.setName("blue-client");
            GameStartMap map = new GameStartMap();
            map.setMapId("map_config");
            map.setMapConfigFile("map_config.json");
            GameStart start = GameStart.withPlayers(red, blue).playOnMap(map);

            ServerAuditLogger.matchStartSummary(config, start);

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .contains("\"event\":\"MATCH_START_SUMMARY\"")
                    .contains("\"matchId\":\"match-start-summary\"")
                    .contains("\"startupMode\":\"client-debug\"")
                    .contains("\"mapId\":\"map_config\"")
                    .contains("\"seed\":20260618")
                    .contains("\"teamId\":\"RED\"")
                    .contains("\"clientDebugSummary\":\"E:\\\\log\\\\client_debug.txt\"");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void importantEventSummaryOnlyWritesForKeyEvents(@TempDir Path tempDir) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(tempDir);
        try {
            LycheeReplayEvent moveProgress = LycheeReplayEvent.of(12, "MOVE_PROGRESS", 1)
                    .put("playerId", 1001);
            ServerAuditLogger.importantEventSummary("match-important", 12,
                    Collections.singletonList(moveProgress), Collections.emptyList());

            LycheeReplayEvent taskComplete = LycheeReplayEvent.of(13, "TASK_COMPLETE", 1)
                    .put("playerId", 1001)
                    .put("taskId", "T_ROAD_01");
            LycheeReplayEvent weatherChange = LycheeReplayEvent.of(13, "WEATHER_CHANGE", 2)
                    .put("weather", "RAIN");
            LycheeTeamState red = new LycheeTeamState();
            red.setPlayerId(1001);
            red.setCamp(CampType.RED);
            red.setCurrentNodeId("S09");
            red.setTotalScore(320);
            red.setFreshness(88.5);
            red.setGoodFruit(96);

            ServerAuditLogger.importantEventSummary("match-important", 13,
                    Arrays.asList(taskComplete, weatherChange), Collections.singletonList(red));

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .doesNotContain("\"round\":12")
                    .contains("\"event\":\"IMPORTANT_EVENT_SUMMARY\"")
                    .contains("\"round\":13")
                    .contains("\"importantTypes\":[\"TASK_COMPLETE\",\"WEATHER_CHANGE\"]")
                    .contains("\"node\":\"S09\"")
                    .contains("\"totalScore\":320");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void matchResultSummaryWritesFinalScoreBreakdown(@TempDir Path tempDir) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(tempDir);
        try {
            GameOver gameOver = new GameOver();
            gameOver.setMatchId("match-result-summary");
            gameOver.setOverRound(537);
            gameOver.setResultType("NORMAL");
            gameOver.setOverReason("ALL_DELIVERED");
            gameOver.setWinnerPlayerId(1001);
            gameOver.getPlayers().add(GameOverPlayer.builder()
                    .playerId(1001)
                    .playerName("winner")
                    .delivered(true)
                    .deliverRound(430)
                    .totalScore(742)
                    .taskScore(60)
                    .bountyScore(15)
                    .penaltyScore(0)
                    .goodFruit(92)
                    .freshness(86.5)
                    .build());
            gameOver.getPlayers().add(GameOverPlayer.builder()
                    .playerId(2002)
                    .playerName("runner")
                    .delivered(true)
                    .deliverRound(537)
                    .totalScore(670)
                    .taskScore(30)
                    .bountyScore(0)
                    .penaltyScore(8)
                    .goodFruit(91)
                    .freshness(75.4)
                    .build());

            ServerAuditLogger.matchResultSummary(gameOver);

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .contains("\"event\":\"MATCH_RESULT_SUMMARY\"")
                    .contains("\"matchId\":\"match-result-summary\"")
                    .contains("\"winnerPlayerId\":1001")
                    .contains("\"playerId\":1001")
                    .contains("\"totalScore\":742")
                    .contains("\"taskScore\":60")
                    .contains("\"penaltyScore\":8");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void actionEffectSummaryWritesWhetherAcceptedActionActuallyChangedState(@TempDir Path tempDir) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(tempDir);
        try {
            GameActions moved = new GameActions();
            moved.setMatchId("match-action-effect");
            moved.setPlayerId(1001);
            moved.setRound(21);
            moved.getActions().add(RoleAction.builder()
                    .action(ActionType.MOVE)
                    .targetNodeId("S03")
                    .build());

            GameActions rejected = new GameActions();
            rejected.setMatchId("match-action-effect");
            rejected.setPlayerId(2002);
            rejected.setRound(21);
            rejected.getActions().add(RoleAction.builder()
                    .action(ActionType.DELIVER)
                    .build());

            GameActions waiting = new GameActions();
            waiting.setMatchId("match-action-effect");
            waiting.setPlayerId(3003);
            waiting.setRound(21);
            waiting.getActions().add(RoleAction.builder()
                    .action(ActionType.WAIT)
                    .build());

            Map<Integer, GameActions> actions = new LinkedHashMap<>();
            actions.put(moved.getPlayerId(), moved);
            actions.put(rejected.getPlayerId(), rejected);
            actions.put(waiting.getPlayerId(), waiting);

            LycheeReplayEvent moveProgress = LycheeReplayEvent.of(21, "MOVE_PROGRESS", 1)
                    .put("playerId", 1001)
                    .put("targetNodeId", "S03");
            LycheeReplayEvent actionRejected = LycheeReplayEvent.of(21, "ACTION_REJECTED", 2)
                    .put("playerId", 2002)
                    .put("action", "DELIVER")
                    .put("errorCode", "DELIVER_NOT_VERIFIED");

            ServerAuditLogger.actionEffectSummary("match-action-effect", 21, actions,
                    Arrays.asList(moveProgress, actionRejected));

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .contains("\"event\":\"ACTION_EFFECT\"")
                    .contains("\"playerId\":1001")
                    .contains("\"actionTypes\":[\"MOVE\"]")
                    .contains("\"accepted\":true")
                    .contains("\"effective\":true")
                    .contains("\"effectTypes\":[\"MOVE_PROGRESS\"]")
                    .contains("\"playerId\":2002")
                    .contains("\"actionTypes\":[\"DELIVER\"]")
                    .contains("\"accepted\":false")
                    .contains("\"effective\":false")
                    .contains("\"errorCode\":\"DELIVER_NOT_VERIFIED\"")
                    .contains("\"playerId\":3003")
                    .contains("\"actionTypes\":[\"WAIT\"]")
                    .contains("\"result\":\"ACCEPTED_NO_EFFECT\"");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }
}
