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
    void writesFreshLogTxtUnderMatchOutputDirectory(@TempDir Path matchOutputDirectory) throws Exception {
        Files.write(matchOutputDirectory.resolve("log.txt"),
                "stale-log-from-previous-match".getBytes(StandardCharsets.UTF_8));

        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(matchOutputDirectory);

        try {
            Logger logger = LogManager.getLogger(LogFileConfigurerTest.class);
            logger.info("log-file-test-marker");

            assertThat(logFile).isEqualTo(matchOutputDirectory.resolve("log.txt"));
            assertThat(Files.exists(logFile)).isTrue();
            assertThat(new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8))
                    .contains("log-file-test-marker")
                    .doesNotContain("stale-log-from-previous-match");
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }

    @Test
    void writesStartupRegistrationAndMatchLogsToMatchLogFile(@TempDir Path matchOutputDirectory) throws Exception {
        Path logFile = LogFileConfigurer.configureMatchOutputLogFile(matchOutputDirectory);

        try {
            Logger applicationLogger = LogManager.getLogger(Application.class);
            Logger directorLogger = LogManager.getLogger(Director.class);
            applicationLogger.info("game joinIds: 1001,2002");
            applicationLogger.info("game playerNum: 2");
            directorLogger.info("player registration received, playerId=1001");
            directorLogger.info("match start prepared, matchId=debug-001");
            directorLogger.info("等待玩家接入，playerNumber=2");

            String logText = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
            assertThat(logText).contains("game joinIds: 1001,2002")
                    .contains("game playerNum: 2")
                    .contains("player registration received, playerId=1001")
                    .contains("match start prepared, matchId=debug-001")
                    .contains("等待玩家接入，playerNumber=2");
            assertThat(logText.indexOf("game joinIds: 1001,2002"))
                    .isLessThan(logText.indexOf("等待玩家接入，playerNumber=2"));
        } finally {
            LogFileConfigurer.removeProjectRootLogFileAppender();
        }
    }
}
