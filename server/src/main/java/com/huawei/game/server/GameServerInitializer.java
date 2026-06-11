package com.huawei.game.server;

import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelPipeline;
import io.netty.channel.socket.SocketChannel;
import io.netty.handler.codec.string.StringDecoder;
import io.netty.handler.codec.string.StringEncoder;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.CharsetUtil;

import java.util.concurrent.TimeUnit;
class GameServerInitializer extends ChannelInitializer<SocketChannel> {
    /** 初始化 Netty 通道。 */
    @Override
    protected void initChannel(SocketChannel socketChannel) {
        ChannelPipeline pipeline = socketChannel.pipeline();
        pipeline.addLast("pingPong", new IdleStateHandler(TimeUnit.SECONDS.toMillis(15), 0, 0, TimeUnit.MILLISECONDS));
        pipeline.addLast("stringDecoder", new StringDecoder(CharsetUtil.UTF_8));
        pipeline.addLast("stringEncoder", new StringEncoder(CharsetUtil.UTF_8));
        // 配置Server端处理器
        pipeline.addLast(new GameServerHandler());
    }
}
