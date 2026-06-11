package com.huawei.game.config;

import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MutablePropertySources;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

import java.io.IOException;
/**
 * @FileName GameConfigurer
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Slf4j
public abstract class GameConfigurer {
    /** 常量：配置环境容器。 */
    private static final StandardEnvironment ENVIRONMENT = new StandardEnvironment();

    /** 常量：资源模式解析器。 */
    private static final ResourcePatternResolver RESOURCE_PATTERN_RESOLVER = new PathMatchingResourcePatternResolver();

    static {
        try {
            MutablePropertySources propertySources = ENVIRONMENT.getPropertySources();
            for (Resource yamlResource : RESOURCE_PATTERN_RESOLVER.getResources("classpath*:game-*.yaml")) {
                new YamlPropertySourceLoader().load(yamlResource.getFilename(), yamlResource)
                        .forEach(propertySources::addLast);
            }
            for (Resource propertiesResource : RESOURCE_PATTERN_RESOLVER.getResources("classpath*:game-*.properties")) {
                new PropertiesPropertySourceLoader().load(propertiesResource.getFilename(), propertiesResource)
                        .forEach(propertySources::addLast);
            }
        } catch (IOException ex) {
            log.error("Failed to load game config files cause by {}!", ExceptionUtils.getRootCauseMessage(ex));
            throw new IllegalStateException("Failed to load game config files!", ex);
        }
    }

    /**
     * 绑定并创建对象
     *
     * @param key 名称或前缀
     * @param type 对象类型
     * @param <T> 泛型参数
     * @return 对象
     */
    public static <T> T bindAndCreate(String key, Class<T> type) {
        Binder binder = Binder.get(ENVIRONMENT);
        return binder.bindOrCreate(key, type);
    }

    /** 获取配置属性。 */
    public static String getProperty(String key) {
        return ENVIRONMENT.getProperty(key);
    }

    /**
     * 获取属性值
     *
     * @param key 名称或前缀
     * @param type 属性类型
     * @param <T> 泛型参数
     * @return 对象
     */
    public static <T> T getProperty(String key, Class<T> type) {
        return ENVIRONMENT.getProperty(key, type);
    }

    /**
     * 获取属性值
     *
     * @param key 名称或前缀
     * @param type 属性类型
     * @param defaultValue 默认值
     * @param <T> 泛型参数
     * @return 对象
     */
    public static <T> T getProperty(String key, Class<T> type, T defaultValue) {
        return ENVIRONMENT.getProperty(key, type, defaultValue);
    }

}
