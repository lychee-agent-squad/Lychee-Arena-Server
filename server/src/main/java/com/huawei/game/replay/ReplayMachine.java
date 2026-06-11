package com.huawei.game.replay;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.huawei.game.Game.CampType;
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
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * 一行一帧的 replay 写入器。
 */
@Getter
@Setter
@Slf4j
public class ReplayMachine {
    /** 常量：单例实例。 */
    public static final ReplayMachine INSTANCE = new ReplayMachine();

    /** 常量：回放文件后缀。 */
    private static final String REPLAY_SUFFIX = ".txt";

    /** 各阵营开局回放写入标记映射表。 */
    private final Map<CampType, AtomicBoolean> startRecorded = new EnumMap<>(CampType.class);

    /** 各阵营结算回放写入标记映射表。 */
    private final Map<CampType, AtomicBoolean> finishRecorded = new EnumMap<>(CampType.class);

    /** 正式回放文件路径。 */
    private String replayFilePath = "./reply.txt";

    /** 调试回放文件路径。 */
    private String debugReplayFilePath = "./debug_reply.txt";

    /** 创建对象实例。 */
    private ReplayMachine() {
    }

    /** 重置内部运行状态。 */
    public void reset() {
        startRecorded.clear();
        finishRecorded.clear();
        for (CampType campType : CampType.values()) {
            if (campType == CampType.NEUTRAL) {
                continue;
            }
            startRecorded.put(campType, new AtomicBoolean(false));
            finishRecorded.put(campType, new AtomicBoolean(false));
            try {
                Files.deleteIfExists(getReplayPath(campType));
            } catch (IOException ex) {
                log.error("删除 replay 文件失败：{}", ExceptionUtils.getStackTrace(ex));
            }
        }
        try {
            Files.deleteIfExists(getDebugReplayPath());
        } catch (IOException ex) {
            log.error("删除 debug replay 文件失败：{}", ExceptionUtils.getStackTrace(ex));
        }
    }

    /** 处理是否起点逻辑。 */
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

    /** 处理回合号逻辑。 */
    public synchronized void round(Consumer<ReplayRound> roundConsumer, CampType campType) {
        ReplayRound replayRound = new ReplayRound();
        roundConsumer.accept(replayRound);
        appendLine(replayRound, campType);
    }

    /** 处理结束逻辑。 */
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

    /** 写入调试回放数据。 */
    public synchronized void debug(Consumer<Map<String, Object>> debugConsumer) {
        Map<String, Object> frame = new LinkedHashMap<>();
        debugConsumer.accept(frame);
        appendLineToPath(frame, getDebugReplayPath());
    }

    /** 追加一行回放数据。 */
    private void appendLine(Object lineObj, CampType campType) {
        appendLineToPath(lineObj, getReplayPath(campType));
    }

    /** 向指定路径追加回放数据。 */
    private void appendLineToPath(Object lineObj, Path replayPath) {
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
            log.error("写入 replay 失败：{}", ExceptionUtils.getStackTrace(ex));
        }
    }

    /** 获取阵营对应的回放路径。 */
    private Path getReplayPath(CampType campType) {
        Path originReplayPath = Paths.get(StringUtils.defaultIfBlank(replayFilePath, "./reply.txt"));
        if (campType == CampType.NONE) {
            return originReplayPath;
        }
        String fileName = StringUtils.removeEndIgnoreCase(originReplayPath.getFileName().toString(), REPLAY_SUFFIX)
                + "-" + campType + REPLAY_SUFFIX;
        Path parent = originReplayPath.getParent();
        return parent == null ? Paths.get(fileName) : parent.resolve(fileName);
    }

    /** 获取调试回放路径。 */
    private Path getDebugReplayPath() {
        return Paths.get(StringUtils.defaultIfBlank(debugReplayFilePath, "./debug_reply.txt"));
    }
}
