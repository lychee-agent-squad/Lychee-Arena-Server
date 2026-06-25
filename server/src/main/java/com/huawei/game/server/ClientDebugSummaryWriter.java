package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.Map;
import java.util.Optional;

@Slf4j
final class ClientDebugSummaryWriter {
    private ClientDebugSummaryWriter() {
    }

    static void reset(String filePath) {
        if (StringUtils.isBlank(filePath)) {
            return;
        }
        try {
            Files.deleteIfExists(Paths.get(filePath));
        } catch (Exception ex) {
            log.error("delete client debug summary failed: {}", ExceptionUtils.getStackTrace(ex));
        }
    }

    static void append(String filePath, Map<String, Object> record) {
        if (StringUtils.isBlank(filePath) || record == null || record.isEmpty()) {
            return;
        }
        try {
            Path path = Paths.get(filePath);
            Optional.ofNullable(path.getParent()).ifPresent(parent -> {
                try {
                    Files.createDirectories(parent);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            String line = JSON.toJSONString(record, SerializerFeature.DisableCircularReferenceDetect)
                    + System.lineSeparator();
            Files.write(path, line.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND);
        } catch (Exception ex) {
            log.error("write client debug summary failed: {}", ExceptionUtils.getStackTrace(ex));
        }
    }
}
