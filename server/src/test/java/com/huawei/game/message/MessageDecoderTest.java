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
        String framed = String.format(Locale.ENGLISH, "%05d%s",
                body.getBytes(StandardCharsets.UTF_8).length, body);

        MessageDecoder decoder = new MessageDecoder();
        decoder.receive(framed);

        assertThat(decoder.isFinished()).isTrue();
        assertThat(decoder.getMessageName()).isEqualTo("registration");
        assertThat(decoder.getMessageData()).contains("岭南贡队");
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
}
