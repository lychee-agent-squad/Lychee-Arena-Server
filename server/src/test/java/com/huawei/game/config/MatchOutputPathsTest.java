package com.huawei.game.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class MatchOutputPathsTest {
    @Test
    void writesFilesDirectlyUnderOutputDirectory() {
        GameOutput output = new GameOutput();

        MatchOutputPaths paths = MatchOutputPaths.create(output, 4, 2002,
                LocalDateTime.of(2026, 6, 11, 9, 7, 42));

        Path outputDirectory = OutputDirectoryResolver.resolve(OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY);
        assertThat(paths.getReplayFilePath())
                .isEqualTo(outputDirectory.resolve("replay.txt").toString());
        assertThat(paths.getDebugReplayFilePath())
                .isEqualTo(outputDirectory.resolve("debug_replay.txt").toString());
        assertThat(paths.getClientDebugSummaryFilePath())
                .isEqualTo(outputDirectory.resolve("client_debug.txt").toString());
        assertThat(paths.getDataFilePath())
                .isEqualTo(outputDirectory.resolve("data.csv").toString());
    }

    @Test
    void appliesGeneratedPathsBackToOutputConfig() {
        GameOutput output = new GameOutput();

        MatchOutputPaths.create(output, 1001, 2002,
                LocalDateTime.of(2026, 6, 11, 9, 8))
                .applyTo(output);

        Path outputDirectory = OutputDirectoryResolver.resolve(OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY);
        assertThat(output.getReplayFilePath()).isEqualTo(outputDirectory.resolve("replay.txt").toString());
        assertThat(output.getDebugReplayFilePath()).isEqualTo(outputDirectory.resolve("debug_replay.txt").toString());
        assertThat(output.getClientDebugSummaryFilePath())
                .isEqualTo(outputDirectory.resolve("client_debug.txt").toString());
        assertThat(output.getDataFilePath()).isEqualTo(outputDirectory.resolve("data.csv").toString());
    }
}
