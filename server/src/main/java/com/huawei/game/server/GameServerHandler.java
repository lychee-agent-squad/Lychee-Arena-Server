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
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.handler.codec.CorruptedFrameException;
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
    /** 常量：玩家连接地址表。 */
    public static final Map<SocketAddress, Integer> PLAYER_ADDRESSES = new ConcurrentHashMap<>();

    /** 常量：注册消息名称。 */
    private static final String GAME_REGISTRATION = "registration";

    /** 常量：准备消息名称。 */
    private static final String GAME_READY = "ready";

    /** 常量：动作消息名称。 */
    private static final String GAME_ACTION = "action";

    /** 消息解码器。 */
    private final MessageDecoder messageDecoder = new MessageDecoder();

    /** 处理客户端连接建立事件。 */
    @Override
    public void channelActive(ChannelHandlerContext ctx) throws Exception {
        ServerAuditLogger.connection("CLIENT_CONNECTED", "客户端连接建立", ctx.channel().remoteAddress(), null);
        super.channelActive(ctx);
    }

    // 断开连接时触发
    @Override
    public void channelInactive(ChannelHandlerContext ctx) throws Exception {
        SocketAddress socketAddress = ctx.channel().remoteAddress();
        Integer playerId = PLAYER_ADDRESSES.get(socketAddress);
        ServerAuditLogger.connection("CLIENT_DISCONNECTED", "客户端连接断开", socketAddress, playerId);
        Optional.ofNullable(playerId).ifPresent(Director.INSTANCE::breakDown);
        super.channelInactive(ctx);
    }

    /** 处理客户端上行消息。 */
    @Override
    protected void channelRead0(ChannelHandlerContext ctx, String msg) {
        try {
            messageDecoder.receive(msg);
            while (messageDecoder.isFinished()) {
                String messageName = messageDecoder.getMessageName();
                String messageData = messageDecoder.getMessageData();
                String receivingMessage = messageDecoder.getReceivingMessage();
                SocketAddress remoteAddress = ctx.channel().remoteAddress();
                Integer auditPlayerId = extractIntField(messageData, "playerId");
                Integer auditRound = extractIntField(messageData, "round");
                ServerAuditLogger.received(remoteAddress, messageName, auditPlayerId, auditRound, receivingMessage);
                if (GAME_REGISTRATION.equals(messageName)) {
                    // 游戏开始，记录地图和玩家数据，初始化优秀，然后响应READY
                    GameRegistration gameRegistration = JSON.parseObject(messageData, GameRegistration.class);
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
                    Director.INSTANCE.registerPlayer(gameRegistration, ctx::writeAndFlush);
                    log.info("Registered player {}", gameRegistration);
                } else if (GAME_READY.equals(messageName)) {
                    // 询问动作，先刷新服务端传来的活动对象数据，推算动作，然后响应消息
                    GameReady gameReady = JSON.parseObject(messageData, GameReady.class);
                    int playerId = gameReady.getPlayerId();
                    if (!Objects.equals(PLAYER_ADDRESSES.get(remoteAddress), playerId)) {
                        log.error("The game ready for player {} must from registered remote address.", playerId);
                        ServerAuditLogger.protocolError(remoteAddress, playerId, "PLAYER_ADDRESS_MISMATCH",
                                receivingMessage);
                        writeError(ctx, "PLAYER_ADDRESS_MISMATCH", "Player id does not match registered connection.");
                        return;
                    }
                    Director.INSTANCE.playerReady(gameReady, ctx::writeAndFlush);
                    log.info("Player  ready with {}", gameReady);
                } else if (GAME_ACTION.equals(messageName)) {
                    // 询问动作，先刷新服务端传来的活动对象数据，推算动作，然后响应消息
                    GameActions gameActions = JSON.parseObject(messageData, GameActions.class);
                    int playerId = gameActions.getPlayerId();
                    if (!Objects.equals(PLAYER_ADDRESSES.get(remoteAddress), playerId)) {
                        log.error("The game action for player {} must from registered remote address.", playerId);
                        ServerAuditLogger.protocolError(remoteAddress, playerId, "PLAYER_ADDRESS_MISMATCH",
                                receivingMessage);
                        writeError(ctx, "PLAYER_ADDRESS_MISMATCH", "Player id does not match registered connection.");
                        return;
                    }
                    log.debug("Player {} do action, round={}, actionCount={}", playerId, gameActions.getRound(),
                            gameActions.getActions() == null ? 0 : gameActions.getActions().size());
                    Director.INSTANCE.playerAction(gameActions, ctx::writeAndFlush);
                } else {
                    ServerAuditLogger.protocolError(remoteAddress, auditPlayerId, "UNSUPPORTED_MESSAGE_TYPE",
                            receivingMessage);
                    writeError(ctx, "ACTION_REJECTED", "Unsupported message type.");
                }
            }
        } catch (NumberFormatException ex) {
            log.warn("Invalid message length prefix.");
            ServerAuditLogger.protocolError(ctx.channel().remoteAddress(),
                    PLAYER_ADDRESSES.get(ctx.channel().remoteAddress()), "INVALID_LENGTH_PREFIX", msg);
            messageDecoder.reset();
            writeError(ctx, "INVALID_LENGTH_PREFIX", "Invalid message length prefix.");
        } catch (JSONException ex) {
            if (isUnsupportedActionType(ex)) {
                log.warn("Unsupported action type.");
                ServerAuditLogger.protocolError(ctx.channel().remoteAddress(),
                        PLAYER_ADDRESSES.get(ctx.channel().remoteAddress()), "INVALID_ACTION_TYPE", msg);
                messageDecoder.reset();
                writeError(ctx, "INVALID_ACTION_TYPE", "Unknown action.");
                return;
            }
            log.warn("Invalid json message.");
            ServerAuditLogger.protocolError(ctx.channel().remoteAddress(),
                    PLAYER_ADDRESSES.get(ctx.channel().remoteAddress()), "INVALID_JSON", msg);
            messageDecoder.reset();
            writeError(ctx, "INVALID_JSON", "Invalid message format.");
        } catch (Exception ex) {
            log.error("Failed to play game cause by {}", ExceptionUtils.getStackTrace(ex));
            ServerAuditLogger.protocolError(ctx.channel().remoteAddress(),
                    PLAYER_ADDRESSES.get(ctx.channel().remoteAddress()), "ACTION_REJECTED", msg);
            messageDecoder.reset();
            writeError(ctx, "ACTION_REJECTED", "Message rejected.");
        }
    }

    /** 写回错误消息。 */
    private ChannelFuture writeError(ChannelHandlerContext ctx, String errorCode, String message) {
        String frame = MessageUtils.format(new GameErrorMessage(GameError.of(errorCode, message)));
        ServerAuditLogger.sent(null, null, PLAYER_ADDRESSES.get(ctx.channel().remoteAddress()), "error", frame);
        return ctx.writeAndFlush(frame);
    }

    /** 从协议 msg_data 中提取整数审计字段。 */
    private boolean isUnsupportedActionType(JSONException ex) {
        return ex != null && ex.getMessage() != null && ex.getMessage().contains("Unsupported action type:");
    }

    private Integer extractIntField(String messageData, String fieldName) {
        try {
            return JSON.parseObject(messageData).getInteger(fieldName);
        } catch (Exception ignored) {
            return null;
        }
    }

    /** 处理 Netty 通道异常。 */
    @Override
    public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) {
        if (cause instanceof CorruptedFrameException) {
            log.warn("Invalid protocol frame: {}", cause.getMessage());
            ServerAuditLogger.protocolError(ctx.channel().remoteAddress(),
                    PLAYER_ADDRESSES.get(ctx.channel().remoteAddress()), "INVALID_LENGTH_PREFIX", "");
            writeError(ctx, "INVALID_LENGTH_PREFIX", "Invalid message length prefix.")
                    .addListener(ChannelFutureListener.CLOSE);
            return;
        }
        log.error("Failed to connect cause by {}", ExceptionUtils.getStackTrace(cause));
        // 释放资源
        ctx.close();
    }
}
