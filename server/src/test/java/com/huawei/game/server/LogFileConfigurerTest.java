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
}
