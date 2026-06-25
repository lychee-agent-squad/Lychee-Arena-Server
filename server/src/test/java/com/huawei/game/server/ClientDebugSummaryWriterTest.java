package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ClientDebugSummaryWriterTest {
    @Test
    void appendsOneJsonObjectPerLine(@TempDir Path tempDir) throws Exception {
        Path summaryPath = tempDir.resolve("client_debug.txt");
        Map<String, Object> start = new LinkedHashMap<>();
        start.put("type", "summary_start");
        start.put("matchId", "debug-001");
        Map<String, Object> round = new LinkedHashMap<>();
        round.put("type", "summary_round");
        round.put("round", 7);

        ClientDebugSummaryWriter.append(summaryPath.toString(), start);
        ClientDebugSummaryWriter.append(summaryPath.toString(), round);

        List<String> lines = Files.readAllLines(summaryPath, StandardCharsets.UTF_8);
        assertThat(lines).hasSize(2);
        JSONObject first = JSON.parseObject(lines.get(0));
        JSONObject second = JSON.parseObject(lines.get(1));
        assertThat(first.getString("type")).isEqualTo("summary_start");
        assertThat(first.getString("matchId")).isEqualTo("debug-001");
        assertThat(second.getString("type")).isEqualTo("summary_round");
        assertThat(second.getIntValue("round")).isEqualTo(7);
    }

    @Test
    void skipsBlankPath() {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("type", "summary_round");

        ClientDebugSummaryWriter.append("", record);
    }
}
