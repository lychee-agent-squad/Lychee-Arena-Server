package com.huawei.game.server;
import lombok.extern.slf4j.Slf4j;

import org.springframework.lang.NonNull;

import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;

@Slf4j
public class PrefixNamedThreadFactory implements ThreadFactory {
    /** 常量：线程池编号。 */
    private static final AtomicInteger POOL_NUMBER = new AtomicInteger(1);

    /** 线程组。 */
    private final ThreadGroup group;

    /** 线程编号。 */
    private final AtomicInteger threadNumber = new AtomicInteger(1);

    /** 线程名前缀。 */
    private final String namePrefix;

    /** 是否守护线程。 */
    private final boolean daemon;

    /**
     * Creates a new ThreadFactory where threads are created with a name prefix
     * of <code>prefix</code>.
     *
     * @param prefix Thread name prefix. Never use a value of "pool" as in that case you might as well have used
     * {@link java.util.concurrent.Executors#defaultThreadFactory()}.
     */
    public PrefixNamedThreadFactory(String prefix) {
        this(prefix, false);
    }

    /** 创建对象实例。 */
    public PrefixNamedThreadFactory(String prefix, boolean daemon) {
        group = Thread.currentThread().getThreadGroup();
        namePrefix = prefix + "-" + POOL_NUMBER.getAndIncrement() + "-thread-";
        this.daemon = daemon;
    }

    /**
     * 创建线程
     *
     * @param runnable 可执行任务
     * @return 线程对象
     */
    @Override
    public Thread newThread(@NonNull Runnable runnable) {
        Thread thread = new Thread(group, runnable, namePrefix + threadNumber.getAndIncrement(), 0);
        thread.setDaemon(this.daemon);
        thread.setUncaughtExceptionHandler(
                (thd, ex) -> log.error("Thread {} throws uncaughtException {}", thd.getName(), ex.getClass().getName()));
        return thread;
    }
}
