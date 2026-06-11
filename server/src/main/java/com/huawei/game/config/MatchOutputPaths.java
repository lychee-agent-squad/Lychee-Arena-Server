package com.huawei.game.config;

import lombok.Getter;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

@Getter
public class MatchOutputPaths {
    private static final DateTimeFormatter MATCH_DIRECTORY_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");

    private final String replayFilePath;

    private final String debugReplayFilePath;

    private final String dataFilePath;

    private MatchOutputPaths(String replayFilePath, String debugReplayFilePath, String dataFilePath) {
        this.replayFilePath = replayFilePath;
        this.debugReplayFilePath = debugReplayFilePath;
        this.dataFilePath = dataFilePath;
    }

    public static MatchOutputPaths create(GameOutput output, int redPlayerId, int bluePlayerId, LocalDateTime timestamp) {
        String directory = output == null ? null : output.getDirectory();
        Path outputDirectory = OutputDirectoryResolver.resolve(directory);
        String matchDirectoryName = timestamp.format(MATCH_DIRECTORY_FORMATTER)
                + "_" + redPlayerId + "_vs_" + bluePlayerId;
        Path matchDirectory = outputDirectory.resolve(matchDirectoryName);
        return new MatchOutputPaths(
                matchDirectory.resolve("replay.txt").toString(),
                matchDirectory.resolve("debug_replay.txt").toString(),
                matchDirectory.resolve("result.json").toString());
    }

    public void applyTo(GameOutput output) {
        if (output == null) {
            return;
        }
        output.setReplayFilePath(replayFilePath);
        output.setDebugReplayFilePath(debugReplayFilePath);
        output.setDataFilePath(dataFilePath);
    }
}
