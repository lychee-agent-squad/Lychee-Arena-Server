package com.huawei.game.server;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONException;

import com.huawei.game.message.GameError;
import com.huawei.game.message.GameErrorMessage;
import com.huawei.game.message.MessageDecoder;
import com.huawei.game.model.GameActions;
import com.huawei.game.model.GameReady;
import com.huawei.game.model.GameRegistration;
import com.huawei.game.utils.MessageUtils;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.exception.ExceptionUtils;

import java.net.SocketAddress;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * @Description
 * @Author ThreeStone
 **/
@Slf4j
@ChannelHandler.Sharable
class GameServerHandler extends SimpleChannelInboundHandler<String> {
    public static final Map<SocketAddress, Integer> PLAYER_ADDRESSES = new ConcurrentHashMap<>();

    private static final String GAME_REGISTRATION = "registration";

    private static final String GAME_READY = "ready";

    private static final String GAME_ACTION = "action";

    private final MessageDecoder messageDecoder = new MessageDecoder();

    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        log.info("Connected from client {}", ctx.channel().remoteAddress());
        super.channelActive(ctx);
    }

    // 断开连接时触发
    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        SocketAddress socketAddress = ctx.channel().remoteAddress();
        log.info("Break down from client {}", socketAddress);
        Optional.ofNullable(PLAYER_ADDRESSES.get(socketAddress)).ifPresent(Director.INSTANCE::breakDown);
        super.channelInactive(ctx);
    }

    @Override
    protected void channelRead0(ChannelHandlerContext ctx, String msg) {
        try {
            messageDecoder.receive(msg);
            if (!messageDecoder.isFinished() || messageDecoder.isExpired()) {
                return;
            }
            String messageName = messageDecoder.getMessageName();
            SocketAddress remoteAddress = ctx.channel().remoteAddress();
            if (GAME_REGISTRATION.equals(messageName)) {
                // 游戏开始，记录地图和玩家数据，初始化优秀，然后响应READY
                GameRegistration gameRegistration = JSON.parseObject(messageDecoder.getMessageData(),
                        GameRegistration.class);
                int playerId = gameRegistration.getPlayerId();
                String playerName = gameRegistration.getPlayerName();
                String version = gameRegistration.getVersion();
                if (playerName.length() > 16) {
                    gameRegistration.setPlayerName(playerName.substring(0, 16));
                }
                if (version.length() > 8) {
                    gameRegistration.setVersion(version.substring(0, 8));
                }
                PLAYER_ADDRESSES.put(remoteAddress, playerId);
                log.info("Record player {} with address {}", playerId, remoteAddress);
                Director.INSTANCE.registerPlayer(gameRegistration, ctx::writeAndFlush);
                log.info("Registered player {}", gameRegistration);
            } else if (GAME_READY.equals(messageName)) {
                // 询问动作，先刷新服务端传来的活动对象数据，推算动作，然后响应消息
                GameReady gameReady = JSON.parseObject(messageDecoder.getMessageData(), GameReady.class);
                int playerId = gameReady.getPlayerId();
                if (!Objects.equals(PLAYER_ADDRESSES.get(remoteAddress), playerId)) {
                    log.error("The game ready for player {} must from remote address {}, current is {}!", playerId,
                            getPlayerAddress(playerId), remoteAddress);
                    return;
                }
                Director.INSTANCE.playerReady(gameReady, ctx::writeAndFlush);
                log.info("Player  ready with {}", gameReady);
            } else if (GAME_ACTION.equals(messageName)) {
                // 询问动作，先刷新服务端传来的活动对象数据，推算动作，然后响应消息
                GameActions gameActions = JSON.parseObject(messageDecoder.getMessageData(), GameActions.class);
                int playerId = gameActions.getPlayerId();
                if (!Objects.equals(PLAYER_ADDRESSES.get(remoteAddress), playerId)) {
                    log.error("The game action for player {} must from remote address {}, current is {}!", playerId,
                            getPlayerAddress(playerId), remoteAddress);
                    return;
                }
                log.info("Player {} do action with {}",playerId, JSON.toJSONString(gameActions));
                Director.INSTANCE.playerAction(gameActions, ctx::writeAndFlush);
            } else {
                writeError(ctx, "ACTION_REJECTED", "Unsupported message type.");
            }
        } catch (NumberFormatException ex) {
            log.warn("Invalid message length prefix: {}", msg);
            messageDecoder.reset();
            writeError(ctx, "INVALID_LENGTH_PREFIX", "Invalid message length prefix.");
        } catch (JSONException ex) {
            log.warn("Invalid json message: {}", msg);
            messageDecoder.reset();
            writeError(ctx, "INVALID_JSON", "Invalid message format.");
        } catch (Exception ex) {
            log.error("Failed to play game cause by {}", ExceptionUtils.getStackTrace(ex));
            messageDecoder.reset();
            writeError(ctx, "ACTION_REJECTED", "Message rejected.");
        }
    }

    private void writeError(ChannelHandlerContext ctx, String errorCode, String message) {
        ctx.writeAndFlush(MessageUtils.format(new GameErrorMessage(GameError.of(errorCode, message))));
    }

    private SocketAddress getPlayerAddress(int playerId) {
        return PLAYER_ADDRESSES.entrySet()
                .stream()
                .filter(entry -> entry.getValue() == playerId)
                .findFirst()
                .map(Map.Entry::getKey)
                .orElse(null);
    }

    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        log.error("Failed to connect cause by {}", ExceptionUtils.getStackTrace(cause));
        // 释放资源
        ctx.close();
    }
}
