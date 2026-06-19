package com.huawei.game.message;

import com.huawei.game.utils.MessageUtils;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MessageDecoderTest {
    @Test
    void decodesMessageByUtf8ByteLengthWhenBodyContainsChineseCharacters() {
        String body = "{\"msg_name\":\"registration\",\"msg_data\":{\"playerId\":1001,"
                + "\"playerName\":\"岭南贡队\",\"version\":\"1.0\"}}";

        MessageDecoder decoder = new MessageDecoder();
        decoder.receive(frame(body));

        assertThat(decoder.isFinished()).isTrue();
        assertThat(decoder.getMessageName()).isEqualTo("registration");
        assertThat(decoder.getMessageData()).contains("岭南贡队");
    }

    @Test
    void waitsForCompleteBodyWhenFrameArrivesInFragments() {
        String body = "{\"msg_name\":\"ready\",\"msg_data\":{\"playerId\":1001,\"round\":1}}";
        String framed = frame(body);
        MessageDecoder decoder = new MessageDecoder();

        decoder.receive(framed.substring(0, 8));

        assertThat(decoder.isFinished()).isFalse();

        decoder.receive(framed.substring(8));

        assertThat(decoder.isFinished()).isTrue();
        assertThat(decoder.getMessageName()).isEqualTo("ready");
        assertThat(decoder.getMessageData()).contains("\"round\":1");
    }

    @Test
    void keepsBufferedFramesAvailableAfterDecodingFirstFrame() {
        String firstBody = "{\"msg_name\":\"ready\",\"msg_data\":{\"playerId\":1001,\"round\":1}}";
        String secondBody = "{\"msg_name\":\"action\",\"msg_data\":{\"playerId\":1001,\"round\":1}}";
        MessageDecoder decoder = new MessageDecoder();

        decoder.receive(frame(firstBody) + frame(secondBody));

        assertThat(decoder.isFinished()).isTrue();
        assertThat(decoder.isExpired()).isTrue();
        assertThat(decoder.getMessageName()).isEqualTo("ready");

        assertThat(decoder.isFinished()).isTrue();
        assertThat(decoder.isExpired()).isFalse();
        assertThat(decoder.getMessageName()).isEqualTo("action");
    }

    @Test
    void messageFormatPrefixUsesUtf8BodyBytesWithoutUnicodeEscaping() {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("msg_name", "error");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("message", "中文错误");
        message.put("msg_data", data);

        String framed = MessageUtils.format(message);
        String body = framed.substring(5);

        assertThat(Integer.parseInt(framed.substring(0, 5)))
                .isEqualTo(body.getBytes(StandardCharsets.UTF_8).length);
        assertThat(body).contains("中文错误").doesNotContain("\\u4e2d");
    }

    private String frame(String body) {
        return String.format(Locale.ENGLISH, "%05d%s",
                body.getBytes(StandardCharsets.UTF_8).length, body);
    }
}
