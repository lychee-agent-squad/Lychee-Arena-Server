package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.model.GameActions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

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
    void highFrequencyAuditInfoLogsOmitFullPayloads(@TempDir Path tempDir) throws Exception {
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

            ServerAuditLogger.actionAccepted("match-light-log", actions);
            ServerAuditLogger.sent("match-light-log", 9, 1001, "inquire",
                    "00100{\"msg_name\":\"inquire\",\"msg_data\":{\"nodes\":[{\"nodeId\":\"S99_FULL_PAYLOAD_ONLY\"}]}}");
            ServerAuditLogger.roundResolveEnd("match-light-log", 9,
                    Collections.singletonList(LycheeReplayEvent.of(9, "MOVE_PROGRESS", 1)
                            .put("targetNodeId", "S99_FULL_PAYLOAD_ONLY")));

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText)
                    .contains("\"event\":\"ACTION_ACCEPTED\"")
                    .contains("\"actionTypes\":[\"MOVE\"]")
                    .contains("\"event\":\"SEND\"")
                    .contains("\"messageName\":\"inquire\"")
                    .contains("\"event\":\"ROUND_RESOLVE_END\"")
                    .contains("\"eventTypes\":{\"MOVE_PROGRESS\":1}");
            assertThat(logText)
                    .doesNotContain("S99_FULL_PAYLOAD_ONLY")
                    .doesNotContain("\"payload\":\"");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }
}
