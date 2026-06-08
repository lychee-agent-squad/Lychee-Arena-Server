package com.huawei.game.server;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.handler.logging.LogLevel;
import io.netty.handler.logging.LoggingHandler;
import io.netty.util.concurrent.EventExecutorGroup;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.util.Objects;
import java.util.Optional;

@Slf4j
public class GameServer {

    private static final PrefixNamedThreadFactory THREAD_FACTORY = new PrefixNamedThreadFactory("GameServer", true);

    private final String host;

    private final int port;

    private boolean exitAfterGameOver = true;

    private EventLoopGroup receivingGroup;

    private EventLoopGroup processingGroup;

    private GameServer(String host, int port) {
        this.host = host;
        this.port = port;
    }

    /**
     * 构造监听本地IP和指定端口的服务
     *
     * @param port 端口号
     * @return 游戏服务端
     */
    public static GameServer listen(int port) {
        return listen("127.0.0.1", port);
    }

    /**
     * 构造监听指定地址和端口的服务
     *
     * @param host 地址
     * @param port 端口号
     * @return 游戏服务端
     */
    public static GameServer listen(String host, int port) {
        return new GameServer(Objects.toString(host, "127.0.0.1"), port);
    }

    /**
     * 游戏结束后是否退出
     *
     * @param exit 退出{@code true}，不退出{@code false}
     * @return 游戏服务端
     */
    public GameServer afterGameOver(boolean exit) {
        this.exitAfterGameOver = exit;
        return this;
    }

    /**
     * 启动服务端
     */
    public void start() {
        ChannelFuture channelFuture;
        try {
            // 服务器的启动过程是阻塞的，包括连接创建、流水线创建等
            channelFuture = run();
        } catch (InterruptedException ie) {
            log.error("[{}-{}]Failed to start game server cause by {}!", this.host, this.port,
                    ExceptionUtils.getStackTrace(ie));
            // 启动就异常，需要进行Netty关闭
            shutdownGracefully();
            return;
        }

        THREAD_FACTORY.newThread(() -> {
            while (!Director.INSTANCE.isGameOver()) {
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException ex) {
                    log.error("Interrupted the game server monitor!");
                }
            }

            log.info("The game is over, the game server will closed!");
            stop();
            if (exitAfterGameOver) {
                System.exit(0);
            }
        }).start();

        try {
            channelFuture.channel().closeFuture().sync();
        } catch (InterruptedException ex) {
            log.error("[{}-{}]Game Server is interrupted!", this.host, this.port);
        } finally {
            shutdownGracefully();
        }
    }

    /**
     * 停止服务端
     */
    public void stop() {
        shutdownGracefully();
    }

    private ChannelFuture run() throws InterruptedException {
        Director.INSTANCE.reset();
        GameServerHandler.PLAYER_ADDRESSES.clear();
        // 接收连接，并自动向processingGroup注册
        this.receivingGroup = new NioEventLoopGroup();
        // 处理已经被接收的连接
        this.processingGroup = new NioEventLoopGroup();
        // NIO服务的启动类
        ServerBootstrap serverBootstrap = new ServerBootstrap();
        serverBootstrap.group(this.receivingGroup, this.processingGroup)
                .channel(NioServerSocketChannel.class)
                .option(ChannelOption.SO_BACKLOG, 128)
                .childOption(ChannelOption.SO_KEEPALIVE, true)
                .handler(new LoggingHandler(LogLevel.INFO))
                .childHandler(new GameServerInitializer());
        // 绑定端口，开始接受链接
        return serverBootstrap.bind(this.host, this.port).sync();
    }

    private void shutdownGracefully() {
        Optional.ofNullable(receivingGroup).ifPresent(EventExecutorGroup::shutdownGracefully);
        Optional.ofNullable(processingGroup).ifPresent(EventExecutorGroup::shutdownGracefully);
    }
}
