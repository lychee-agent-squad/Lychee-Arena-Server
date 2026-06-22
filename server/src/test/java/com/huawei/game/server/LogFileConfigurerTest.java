package com.huawei.game.server;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class LogFileConfigurerTest {
    @Test
    void writesLogTxtUnderProjectRoot(@TempDir Path projectRoot) throws Exception {
        Path logFile = LogFileConfigurer.configureProjectRootLogFile(projectRoot);

        try {
            Logger logger = LogManager.getLogger(LogFileConfigurerTest.class);
            logger.info("log-file-test-marker");

            assertThat(logFile).isEqualTo(projectRoot.resolve("log.txt"));
            assertThat(Files.exists(logFile)).isTrue();
            assertThat(new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8))
                    .contains("log-file-test-marker");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void writesApplicationStartupLogsBeforeWaitingForPlayers(@TempDir Path projectRoot) throws Exception {
        Path logFile = LogFileConfigurer.configureProjectRootLogFile(projectRoot);

        try {
            Logger applicationLogger = LogManager.getLogger(Application.class);
            Logger directorLogger = LogManager.getLogger(Director.class);
            applicationLogger.info("game joinIds: 1001,2002");
            applicationLogger.info("game playerNum: 2");
            directorLogger.info("等待玩家接入，playerNumber=2");

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText).contains("game joinIds: 1001,2002")
                    .contains("game playerNum: 2")
                    .contains("等待玩家接入，playerNumber=2");
            assertThat(logText.indexOf("game joinIds: 1001,2002"))
                    .isLessThan(logText.indexOf("等待玩家接入，playerNumber=2"));
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }
}
