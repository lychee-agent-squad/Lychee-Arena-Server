package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.utils.MessageUtils;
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

    @Test
    void fragmentedInvalidJsonWaitsForCompleteFrameBeforeReturningError() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());

        channel.writeInbound("0000");
        Object outbound = channel.readOutbound();

        assertThat(outbound).isNull();

        channel.writeInbound("4{bad");

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("INVALID_JSON");
        channel.finishAndReleaseAll();
    }

    @Test
    void unsupportedMessageTypeReturnsErrorMessage() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());

        channel.writeInbound(frame("unknown", dataWithPlayerId(1001)));

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("ACTION_REJECTED");
        channel.finishAndReleaseAll();
    }

    private JSONObject outboundPayload(EmbeddedChannel channel) {
        String message = channel.readOutbound();
        assertThat(message).isNotBlank();
        return JSON.parseObject(message.substring(5));
    }

    private String frame(String messageName, JSONObject messageData) {
        JSONObject envelope = new JSONObject(true);
        envelope.put("msg_name", messageName);
        envelope.put("msg_data", messageData);
        return MessageUtils.format(envelope);
    }

    private JSONObject dataWithPlayerId(int playerId) {
        JSONObject data = new JSONObject(true);
        data.put("playerId", playerId);
        return data;
    }
}
