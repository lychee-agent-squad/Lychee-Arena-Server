package com.huawei.game.replay;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;

import com.huawei.game.Game.CampType;
import com.huawei.game.Game.GameContexts;
import com.huawei.game.config.GameConfig;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
/**
 * @FileName ReplayMachine
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@Slf4j
public class ReplayMachine {
    public static final ReplayMachine INSTANCE = new ReplayMachine();

    private static final String REPLAY_SUFFIX = ".txt";

    private Map<CampType, AtomicBoolean> startRecorded = new HashMap<>();

    private Map<CampType, AtomicBoolean> finishRecorded = new HashMap<>();

    private String replayFilePath;

    private ReplayMachine() {
        this.replayFilePath = GameContexts.getGameContext()
                .getRequiredBean(GameConfig.class)
                .getOutput()
                .getReplayFilePath();
    }

    public void reset() {
        startRecorded.clear();
        finishRecorded.clear();
        ReplayMessage.reset();
        for (CampType campType : CampType.values()) {
            if (campType == CampType.NEUTRAL) {
                continue;
            }
            startRecorded.put(campType, new AtomicBoolean(false));
            finishRecorded.put(campType, new AtomicBoolean(false));
            Path replayPath = getReplayPath(campType);
            try {
                Files.deleteIfExists(replayPath);
            } catch (IOException ex) {
                log.error("Failed to delete replay file {}", replayPath);
            }
        }
    }

    public synchronized void start(Consumer<ReplayStart> startConsumer, CampType campType) {
        AtomicBoolean recorded = startRecorded.get(campType);
        if (Optional.ofNullable(recorded).map(AtomicBoolean::get).orElse(false)) {
            return;
        }
        ReplayStart replayStart = new ReplayStart();
        startConsumer.accept(replayStart);
        appendLine(replayStart, campType);
        Optional.ofNullable(recorded).ifPresent(rd -> rd.set(true));
    }

    public synchronized void round(Consumer<ReplayRound> roundConsumer, CampType campType) {
        ReplayRound replayRound = new ReplayRound();
        roundConsumer.accept(replayRound);
        appendLine(replayRound, campType);
    }

    public synchronized void finish(Consumer<ReplayFinish> finishConsumer, CampType campType) {
        AtomicBoolean recorded = finishRecorded.get(campType);
        if (Optional.ofNullable(recorded).map(AtomicBoolean::get).orElse(false)) {
            return;
        }
        ReplayFinish replayFinish = new ReplayFinish();
        finishConsumer.accept(replayFinish);
        appendLine(replayFinish, campType);
        Optional.ofNullable(recorded).ifPresent(rd -> rd.set(true));
    }

    private void appendLine(Object lineObj, CampType campType) {
        try {
            String jsonString = JSON.toJSONString(lineObj, SerializerFeature.DisableCircularReferenceDetect)
                    + System.lineSeparator();
            Path originReplayPath = getReplayPath(campType);
            Files.write(originReplayPath, jsonString.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        } catch (IOException ex) {
            log.error("Failed to append replay line cause by {}", ExceptionUtils.getStackTrace(ex));
        }
    }

    private Path getReplayPath(CampType campType) {
        Path originReplayPath = Paths.get(replayFilePath);
        if (campType != CampType.NONE) {
            originReplayPath = originReplayPath.getParent()
                    .resolve(StringUtils.removeEndIgnoreCase(originReplayPath.getFileName().toString(), REPLAY_SUFFIX) + "-"
                            + campType + REPLAY_SUFFIX);
        }
        return originReplayPath;
    }
}
