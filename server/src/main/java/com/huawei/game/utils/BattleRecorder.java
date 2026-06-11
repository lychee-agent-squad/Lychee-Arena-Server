package com.huawei.game.utils;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.huawei.game.Game.GameContext;
import com.huawei.game.Game.LycheeGameRoleKeeper;
import com.huawei.game.config.GameConfig;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/**
 * 输出裁判结果文件，供自动化验收读取。
 */
@Slf4j
public class BattleRecorder {
    public static void outputResultFile(GameContext gameContext) {
        try {
            String dataFilePath = gameContext.getBean(GameConfig.class)
                    .map(GameConfig::getOutput)
                    .map(output -> StringUtils.trimToEmpty(output.getDataFilePath()))
                    .filter(StringUtils::isNotBlank)
                    .orElse("");
            if (StringUtils.isBlank(dataFilePath)) {
                log.info("skip result file output because match output path is not configured.");
                return;
            }
            Path resultPath = Paths.get(dataFilePath);
            Optional.ofNullable(resultPath.getParent()).ifPresent(parent -> {
                try {
                    Files.createDirectories(parent);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            String json = JSON.toJSONString(LycheeGameRoleKeeper.toReplayPlayers(gameContext),
                    SerializerFeature.PrettyFormat, SerializerFeature.DisableCircularReferenceDetect);
            Files.write(resultPath, json.getBytes(StandardCharsets.UTF_8));
            log.info("已输出比赛结果文件：{}", resultPath);
        } catch (Exception ex) {
            log.error("输出比赛结果文件失败：{}", ExceptionUtils.getStackTrace(ex));
        }
    }
}
