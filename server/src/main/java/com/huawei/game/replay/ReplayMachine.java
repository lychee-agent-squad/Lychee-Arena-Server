package com.huawei.game.replay;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.huawei.game.Game.CampType;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

@Getter
@Slf4j
public class ReplayMachine {
    public static final ReplayMachine INSTANCE = new ReplayMachine();

    private static final String REPLAY_SUFFIX = ".txt";

    private final Map<CampType, AtomicBoolean> startRecorded = new EnumMap<>(CampType.class);

    private final Map<CampType, AtomicBoolean> finishRecorded = new EnumMap<>(CampType.class);

    private String replayFilePath = "";

    private String debugReplayFilePath = "";

    private ReplayMachine() {
    }

    public void reset() {
        startRecorded.clear();
        finishRecorded.clear();
        for (CampType campType : CampType.values()) {
            if (campType == CampType.NEUTRAL) {
                continue;
            }
            startRecorded.put(campType, new AtomicBoolean(false));
            finishRecorded.put(campType, new AtomicBoolean(false));
        }
    }

    public synchronized void setReplayFilePath(String replayFilePath) {
        this.replayFilePath = replayFilePath;
        deleteIfExists(getReplayPath(CampType.NONE), "replay");
    }

    public synchronized void setDebugReplayFilePath(String debugReplayFilePath) {
        this.debugReplayFilePath = debugReplayFilePath;
        deleteIfExists(getDebugReplayPath(), "debug replay");
    }

    public synchronized void start(Consumer<ReplayStart> startConsumer, CampType campType) {
        AtomicBoolean recorded = startRecorded.computeIfAbsent(campType, key -> new AtomicBoolean(false));
        if (recorded.get()) {
            return;
        }
        ReplayStart replayStart = new ReplayStart();
        startConsumer.accept(replayStart);
        appendLine(replayStart, campType);
        recorded.set(true);
    }

    public synchronized void round(Consumer<ReplayRound> roundConsumer, CampType campType) {
        ReplayRound replayRound = new ReplayRound();
        roundConsumer.accept(replayRound);
        appendLine(replayRound, campType);
    }

    public synchronized void finish(Consumer<ReplayFinish> finishConsumer, CampType campType) {
        AtomicBoolean recorded = finishRecorded.computeIfAbsent(campType, key -> new AtomicBoolean(false));
        if (recorded.get()) {
            return;
        }
        ReplayFinish replayFinish = new ReplayFinish();
        finishConsumer.accept(replayFinish);
        appendLine(replayFinish, campType);
        recorded.set(true);
    }

    public synchronized void debug(Consumer<Map<String, Object>> debugConsumer) {
        Map<String, Object> frame = new LinkedHashMap<>();
        debugConsumer.accept(frame);
        appendLineToPath(frame, getDebugReplayPath());
    }

    private void appendLine(Object lineObj, CampType campType) {
        appendLineToPath(lineObj, getReplayPath(campType));
    }

    private void appendLineToPath(Object lineObj, Path replayPath) {
        if (replayPath == null) {
            log.info("skip replay output because replay path is not configured.");
            return;
        }
        try {
            Optional.ofNullable(replayPath.getParent()).ifPresent(parent -> {
                try {
                    Files.createDirectories(parent);
                } catch (IOException ex) {
                    throw new IllegalStateException(ex);
                }
            });
            String jsonString = JSON.toJSONString(lineObj, SerializerFeature.DisableCircularReferenceDetect)
                    + System.lineSeparator();
            Files.write(replayPath, jsonString.getBytes(StandardCharsets.UTF_8), StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        } catch (Exception ex) {
            log.error("write replay failed: {}", ExceptionUtils.getStackTrace(ex));
        }
    }

    private void deleteIfExists(Path path, String label) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException ex) {
            log.error("delete {} file failed: {}", label, ExceptionUtils.getStackTrace(ex));
        }
    }

    private Path getReplayPath(CampType campType) {
        if (StringUtils.isBlank(replayFilePath)) {
            return null;
        }
        Path originReplayPath = Paths.get(replayFilePath);
        if (campType == CampType.NONE) {
            return originReplayPath;
        }
        String fileName = StringUtils.removeEndIgnoreCase(originReplayPath.getFileName().toString(), REPLAY_SUFFIX)
                + "-" + campType + REPLAY_SUFFIX;
        Path parent = originReplayPath.getParent();
        return parent == null ? Paths.get(fileName) : parent.resolve(fileName);
    }

    private Path getDebugReplayPath() {
        return StringUtils.isBlank(debugReplayFilePath) ? null : Paths.get(debugReplayFilePath);
    }
}
