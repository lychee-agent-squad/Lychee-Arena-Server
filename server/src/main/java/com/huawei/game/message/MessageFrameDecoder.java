package com.huawei.game.message;

import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.ByteToMessageDecoder;
import io.netty.handler.codec.CorruptedFrameException;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * 按“5 位长度前缀 + UTF-8 JSON body”从 TCP 字节流中拆出完整协议帧。
 */
public class MessageFrameDecoder extends ByteToMessageDecoder {
    /** 协议长度前缀固定为 5 个 ASCII 数字。 */
    private static final int PREFIX_LENGTH = 5;

    /** 5 位长度前缀能表达的最大 JSON body 字节数。 */
    private static final int MAX_BODY_BYTES = 99999;

    /**
     * 等完整 body 字节收齐后再做 UTF-8 解码，避免中文字符被半包拆开后提前转成坏字符串。
     */
    @Override
    protected void decode(io.netty.channel.ChannelHandlerContext ctx, ByteBuf in, List<Object> out) {
        if (in.readableBytes() < PREFIX_LENGTH) {
            return;
        }
        int bodyLength = readBodyLength(in);
        if (in.readableBytes() < PREFIX_LENGTH + bodyLength) {
            return;
        }
        in.skipBytes(PREFIX_LENGTH);
        byte[] body = new byte[bodyLength];
        in.readBytes(body);
        String text = new String(body, StandardCharsets.UTF_8);
        out.add(String.format(Locale.ENGLISH, "%05d%s", bodyLength, text));
    }

    /** 只预读长度前缀，不移动 readerIndex，等完整帧收齐后统一消费。 */
    private int readBodyLength(ByteBuf in) {
        int length = 0;
        int readerIndex = in.readerIndex();
        for (int offset = 0; offset < PREFIX_LENGTH; offset++) {
            byte next = in.getByte(readerIndex + offset);
            if (next < '0' || next > '9') {
                throw new CorruptedFrameException("Invalid 5-digit length prefix.");
            }
            length = length * 10 + next - '0';
        }
        if (length > MAX_BODY_BYTES) {
            throw new CorruptedFrameException("Message body exceeds 5-digit length prefix limit.");
        }
        return length;
    }
}
