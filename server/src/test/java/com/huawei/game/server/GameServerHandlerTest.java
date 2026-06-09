package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class GameServerHandlerTest {
    @Test
    void invalidLengthPrefixReturnsErrorMessage() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());

        channel.writeInbound("abcde{}");

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("INVALID_LENGTH_PREFIX");
        channel.finishAndReleaseAll();
    }

    @Test
    void invalidJsonReturnsErrorMessage() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());

        channel.writeInbound("00004{bad");

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("INVALID_JSON");
        channel.finishAndReleaseAll();
    }

    private JSONObject outboundPayload(EmbeddedChannel channel) {
        String message = channel.readOutbound();
        assertThat(message).isNotBlank();
        return JSON.parseObject(message.substring(5));
    }
}
