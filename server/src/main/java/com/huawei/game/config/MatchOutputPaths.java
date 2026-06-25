package com.huawei.game.config;

import lombok.Getter;

import java.nio.file.Path;
import java.time.LocalDateTime;

@Getter
public class MatchOutputPaths {
    private final String replayFilePath;

    private final String debugReplayFilePath;

    private final String clientDebugSummaryFilePath;

    private final String dataFilePath;

    private MatchOutputPaths(String replayFilePath, String debugReplayFilePath,
                             String clientDebugSummaryFilePath, String dataFilePath) {
        this.replayFilePath = replayFilePath;
        this.debugReplayFilePath = debugReplayFilePath;
        this.clientDebugSummaryFilePath = clientDebugSummaryFilePath;
        this.dataFilePath = dataFilePath;
    }

    public static MatchOutputPaths create(GameOutput output, int redPlayerId, int bluePlayerId,
                                          boolean clientDebugSummaryEnabled, LocalDateTime timestamp) {
        String directory = output == null ? null : output.getDirectory();
        Path outputDirectory = OutputDirectoryResolver.resolve(directory);
        boolean debugReplayEnabled = output != null && output.isDebugReplayEnabled();
        return new MatchOutputPaths(
                outputDirectory.resolve("replay.txt").toString(),
                debugReplayEnabled ? outputDirectory.resolve("debug_replay.txt").toString() : "",
                clientDebugSummaryEnabled ? outputDirectory.resolve("client_debug.txt").toString() : "",
                outputDirectory.resolve("data.csv").toString());
    }

    public void applyTo(GameOutput output) {
        if (output == null) {
            return;
        }
        output.setReplayFilePath(replayFilePath);
        output.setDebugReplayFilePath(debugReplayFilePath);
        output.setClientDebugSummaryFilePath(clientDebugSummaryFilePath);
        output.setDataFilePath(dataFilePath);
    }
}
