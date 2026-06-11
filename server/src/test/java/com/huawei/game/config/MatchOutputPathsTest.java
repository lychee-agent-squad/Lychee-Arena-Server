package com.huawei.game.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class MatchOutputPathsTest {
    @Test
    void usesOutputDirectoryPlayerIdsAndMinuteTimestamp() {
        GameOutput output = new GameOutput();
        output.setDirectory("match_outputs");

        MatchOutputPaths paths = MatchOutputPaths.create(output, 4, 2002,
                LocalDateTime.of(2026, 6, 11, 9, 7, 42));

        Path matchDirectory = OutputDirectoryResolver.resolve("match_outputs")
                .resolve("20260611_090742_4_vs_2002");
        assertThat(paths.getReplayFilePath())
                .isEqualTo(matchDirectory.resolve("replay.txt").toString());
        assertThat(paths.getDebugReplayFilePath())
                .isEqualTo(matchDirectory.resolve("debug_replay.txt").toString());
        assertThat(paths.getDataFilePath())
                .isEqualTo(matchDirectory.resolve("result.json").toString());
    }

    @Test
    void appliesGeneratedPathsBackToOutputConfig() {
        GameOutput output = new GameOutput();
        output.setDirectory("match_outputs");

        MatchOutputPaths.create(output, 1001, 2002,
                LocalDateTime.of(2026, 6, 11, 9, 8))
                .applyTo(output);

        assertThat(output.getReplayFilePath()).endsWith("20260611_090800_1001_vs_2002\\replay.txt");
        assertThat(output.getDebugReplayFilePath()).endsWith("20260611_090800_1001_vs_2002\\debug_replay.txt");
        assertThat(output.getDataFilePath()).endsWith("20260611_090800_1001_vs_2002\\result.json");
    }
}
