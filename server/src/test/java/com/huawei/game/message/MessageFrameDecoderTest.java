package com.huawei.game.message;

import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class MessageFrameDecoderTest {
    @Test
    void waitsForCompleteUtf8BodyWhenChineseCharacterIsSplitAcrossTcpChunks() {
        String body = "{\"msg_name\":\"registration\",\"msg_data\":{\"playerId\":1001,"
                + "\"playerName\":\"岭南贡队\",\"version\":\"1.0\"}}";
        byte[] framed = frameBytes(body);
        byte[] ling = "岭".getBytes(StandardCharsets.UTF_8);
        int split = indexOf(framed, ling) + 1;
        EmbeddedChannel channel = new EmbeddedChannel(new MessageFrameDecoder());

        channel.writeInbound(Unpooled.wrappedBuffer(framed, 0, split));

        assertThat((Object) channel.readInbound()).isNull();

        channel.writeInbound(Unpooled.wrappedBuffer(framed, split, framed.length - split));

        String decoded = channel.readInbound();
        assertThat(decoded).isEqualTo(new String(framed, StandardCharsets.UTF_8));
        assertThat((Object) channel.readInbound()).isNull();
        channel.finishAndReleaseAll();
    }

    @Test
    void decodesMultipleFramesFromOneTcpChunk() {
        String first = frame("{\"msg_name\":\"unknown\",\"msg_data\":{\"playerId\":1001}}");
        String second = frame("{\"msg_name\":\"unknown\",\"msg_data\":{\"playerId\":2002}}");
        EmbeddedChannel channel = new EmbeddedChannel(new MessageFrameDecoder());

        channel.writeInbound(Unpooled.wrappedBuffer((first + second).getBytes(StandardCharsets.UTF_8)));

        assertThat((String) channel.readInbound()).isEqualTo(first);
        assertThat((String) channel.readInbound()).isEqualTo(second);
        assertThat((Object) channel.readInbound()).isNull();
        channel.finishAndReleaseAll();
    }

    private byte[] frameBytes(String body) {
        return frame(body).getBytes(StandardCharsets.UTF_8);
    }

    private String frame(String body) {
        return String.format(Locale.ENGLISH, "%05d%s", body.getBytes(StandardCharsets.UTF_8).length, body);
    }

    private int indexOf(byte[] haystack, byte[] needle) {
        for (int index = 0; index <= haystack.length - needle.length; index++) {
            boolean matched = true;
            for (int offset = 0; offset < needle.length; offset++) {
                if (haystack[index + offset] != needle[offset]) {
                    matched = false;
                    break;
                }
            }
            if (matched) {
                return index;
            }
        }
        return -1;
    }
}
