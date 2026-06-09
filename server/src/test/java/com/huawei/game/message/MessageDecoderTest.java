package com.huawei.game.message;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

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
}
