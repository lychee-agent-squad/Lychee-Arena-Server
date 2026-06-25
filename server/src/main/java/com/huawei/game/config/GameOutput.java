package com.huawei.game.config;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName GameOutput
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameOutput {
    private String directory = OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY;

    private String replayFilePath = "";

    private String debugReplayFilePath = "";

    private boolean debugReplayEnabled = false;

    private String clientDebugSummaryFilePath = "";

    private String dataFilePath = "";
}
