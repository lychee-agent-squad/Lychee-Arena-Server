package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;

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
}
