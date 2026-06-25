package com.huawei.game.server;

import com.huawei.game.config.OutputDirectoryResolver;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.Appender;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.FileAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.layout.PatternLayout;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 配置服务端运行日志文件。
 */
public final class LogFileConfigurer {
    private static final String APPENDER_NAME = "PROJECT_ROOT_LOG_FILE";
    private static final String LOG_FILE_NAME = "log.txt";
    private static final String LOG_PATTERN = "%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%t] %logger{36} - %msg%n";

    private LogFileConfigurer() {
    }

    /**
     * 在项目根目录下启用 log.txt 文件输出。
     */
    public static Path configureProjectRootLogFile() throws IOException {
        return configureMatchOutputLogFile(OutputDirectoryResolver.resolve(OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY));
    }

    /**
     * 在指定项目根目录下启用 log.txt 文件输出。
     */
    static Path configureProjectRootLogFile(Path projectRoot) throws IOException {
        return configureMatchOutputLogFile(projectRoot);
    }

    /**
     * Enables fresh log.txt output under the current match output directory.
     */
    static Path configureMatchOutputLogFile(Path matchOutputDirectory) throws IOException {
        Path logFile = matchOutputDirectory.resolve(LOG_FILE_NAME).toAbsolutePath().normalize();
        Files.createDirectories(logFile.getParent());

        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Configuration configuration = context.getConfiguration();
        LoggerConfig rootLogger = configuration.getRootLogger();

        removeProjectRootLogFileAppender(configuration, rootLogger);

        PatternLayout layout = PatternLayout.newBuilder()
                .withPattern(LOG_PATTERN)
                .withCharset(StandardCharsets.UTF_8)
                .build();
        FileAppender appender = FileAppender.newBuilder()
                .setName(APPENDER_NAME)
                .withFileName(logFile.toString())
                .withAppend(false)
                .withImmediateFlush(true)
                .setLayout(layout)
                .setConfiguration(configuration)
                .build();
        appender.start();
        configuration.addAppender(appender);
        rootLogger.setLevel(Level.INFO);
        rootLogger.addAppender(appender, null, null);
        context.updateLoggers();
        return logFile;
    }

    /**
     * 移除项目根目录日志文件输出，主要用于测试释放 Windows 文件句柄。
     */
    static void removeProjectRootLogFileAppender() {
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        Configuration configuration = context.getConfiguration();
        removeProjectRootLogFileAppender(configuration, configuration.getRootLogger());
        context.updateLoggers();
    }

    private static void removeProjectRootLogFileAppender(Configuration configuration, LoggerConfig rootLogger) {
        Appender appender = configuration.getAppender(APPENDER_NAME);
        if (appender == null) {
            return;
        }
        rootLogger.removeAppender(APPENDER_NAME);
        configuration.getAppenders().remove(APPENDER_NAME);
        appender.stop();
    }
}
