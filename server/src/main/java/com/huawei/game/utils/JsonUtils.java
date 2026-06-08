package com.huawei.game.utils;
import com.alibaba.fastjson.JSON;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.core.io.FileUrlResource;
import org.springframework.util.ResourceUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
/**
 * @FileName JsonUtils
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Slf4j
public class JsonUtils {

    /**
     * 读取JSON文件为指定类型的对象
     *
     * @param path JSON文件相对路径
     * @param type 指定类型
     * @param <T> 泛型参数
     * @return 对象
     */
    public static <T> T readObject(String path, Class<T> type) {
        try (InputStream inputStream = new FileUrlResource(ResourceUtils.getURL(path)).getInputStream()) {
            return JSON.parseObject(inputStream, StandardCharsets.UTF_8, type);
        } catch (IOException ex) {
            log.error("Failed to read json {} as type {} cause by {}", path, type, ExceptionUtils.getStackTrace(ex));
            return null;
        }
    }
}
