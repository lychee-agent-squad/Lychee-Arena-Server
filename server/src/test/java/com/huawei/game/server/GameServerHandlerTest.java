package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.message.MessageFrameDecoder;
import com.huawei.game.utils.MessageUtils;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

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

    @Test
    void frameDecoderLengthPrefixErrorReturnsProtocolErrorMessage() {
        EmbeddedChannel channel = new EmbeddedChannel(new MessageFrameDecoder(), new GameServerHandler());

        channel.writeInbound(Unpooled.wrappedBuffer("abcde{}".getBytes(StandardCharsets.UTF_8)));

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("INVALID_LENGTH_PREFIX");
        channel.finishAndReleaseAll();
    }

    @Test
    void unknownActionTypeReturnsActionTypeErrorMessage() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());
        JSONObject data = dataWithPlayerId(1001);
        data.put("round", 1);
        JSONArray actions = new JSONArray();
        JSONObject action = new JSONObject(true);
        action.put("action", "BOGUS_ACTION");
        actions.add(action);
        data.put("actions", actions);

        channel.writeInbound(frame("action", data));

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("INVALID_ACTION_TYPE");
        assertThat(error.getJSONObject("msg_data").getString("message")).isEqualTo("Unknown action.");
        channel.finishAndReleaseAll();
    }

    @Test
    void readyFromUnregisteredAddressReturnsAddressMismatchError() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());
        JSONObject data = dataWithPlayerId(1001);

        channel.writeInbound(frame("ready", data));

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("PLAYER_ADDRESS_MISMATCH");
        channel.finishAndReleaseAll();
    }

    @Test
    void actionFromUnregisteredAddressReturnsAddressMismatchError() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());
        JSONObject data = dataWithPlayerId(1001);
        data.put("round", 1);
        data.put("actions", new JSONArray());

        channel.writeInbound(frame("action", data));

        JSONObject error = outboundPayload(channel);
        assertThat(error.getString("msg_name")).isEqualTo("error");
        assertThat(error.getJSONObject("msg_data").getString("errorCode")).isEqualTo("PLAYER_ADDRESS_MISMATCH");
        channel.finishAndReleaseAll();
    }

    @Test
    void stickyInboundFramesAreAllHandledFromSameRead() {
        EmbeddedChannel channel = new EmbeddedChannel(new GameServerHandler());

        channel.writeInbound(frame("unknown", dataWithPlayerId(1001))
                + frame("unknown", dataWithPlayerId(2002)));

        JSONObject first = outboundPayload(channel);
        JSONObject second = outboundPayload(channel);
        assertThat(first.getJSONObject("msg_data").getString("errorCode")).isEqualTo("ACTION_REJECTED");
        assertThat(second.getJSONObject("msg_data").getString("errorCode")).isEqualTo("ACTION_REJECTED");
        Object extraOutbound = channel.readOutbound();
        assertThat(extraOutbound).isNull();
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
