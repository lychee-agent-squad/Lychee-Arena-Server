package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.lang3.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
/**
 * @FileName GenericGameContext
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Slf4j
@Getter
@Setter
public class GenericGameContext implements GameContext {
    /** 常量：地图初始化大小。 */
    private static final int MAP_INIT_SIZE = 20;

    /** 常量：锁对象。 */
    private final Object LOCK_OBJECT = new Object();

    /** 回合号。 */
    private int round = 0;

    /** 上下文 Bean 缓存映射表。 */
    private Map<Class<?>, Map<String, Object>> beanCache = new ConcurrentHashMap<>(MAP_INIT_SIZE);

    /** 创建对象实例。 */
    public GenericGameContext() {
        this.putBean(new GameBattlefield());
        this.putBean(new GameRoundManager());
    }

    /** 获取当前对战地图。 */
    @Override
    public GameMap getGameMap() {
        return getRequiredBean(GameBattlefield.class).getGameMap();
    }

    /** 处理清障逻辑。 */
    @Override
    public void clear() {
        beanCache.clear();
    }

    /** 获取上下文 Bean。 */
    @Override
    public <T> Optional<T> getBean(Class<T> type) {
        if (type != null) {
            return getBean(type, lowerFirst(type.getSimpleName()));
        }
        return Optional.empty();
    }

    /** 获取上下文 Bean。 */
    @Override
    public <T> Optional<T> getBean(Class<T> type, String name) {
        if (type == null) {
            return Optional.empty();
        }
        List<Object> beanList = new ArrayList<>();
        for (Map.Entry<Class<?>, Map<String, Object>> entry : beanCache.entrySet()) {
            Class<?> cacheType = entry.getKey();
            if (type.isAssignableFrom(cacheType)) {
                if (entry.getValue().containsKey(name)) {
                    beanList.add(entry.getValue().get(name));
                }
            }
        }
        if (beanList.size() == 1) {
            return Optional.ofNullable(type.cast(beanList.get(0)));
        } else {
            log.info("Multi bean found by type {} and name {}!", type, name);
            return Optional.empty();
        }
    }

    /** 获取上下文 Bean，缺失时返回默认值。 */
    @Override
    public <T> T getBeanWithDefault(T defaultValue, Class<T> type, String name) {
        return getBean(type, name).orElse(defaultValue);
    }

    /** 按类型获取上下文 Bean 集合。 */
    @Override
    public <T> Map<String, T> getBeansOfType(Class<T> type) {
        Map<String, T> beanMap = new HashMap<>(16);
        if (type == null) {
            return beanMap;
        }
        for (Map.Entry<Class<?>, Map<String, Object>> entry : beanCache.entrySet()) {
            Class<?> cacheType = entry.getKey();
            if (type.isAssignableFrom(cacheType)) {
                entry.getValue().forEach((key, value) -> beanMap.put(key, type.cast(value)));
            }
        }
        return beanMap;
    }

    /** 写入上下文 Bean。 */
    @Override
    public void putBean(Object bean) {
        if (bean != null) {
            putBean(lowerFirst(bean.getClass().getSimpleName()), bean);
        }
    }

    /** 写入上下文 Bean。 */
    @Override
    public void putBean(String beanName, Object bean) {
        if (bean != null) {
            if (StringUtils.isEmpty(beanName)) {
                String msg = "Bean name can't be null or empty!";
                log.error(msg);
                throw new GameException(msg);
            }
            Class<?> beanType = bean.getClass();
            if (!beanCache.containsKey(beanType)) {
                beanCache.put(beanType, new ConcurrentHashMap<>(16));
            }
            if (beanCache.get(beanType).containsKey(beanName)) {
                log.debug("Override bean {} !", beanName);
            }
            beanCache.get(beanType).put(beanName, bean);
        }
    }

    /** 移除Bean。 */
    @Override
    public void removeBean(String beanName, Class<?> type) {
        if (StringUtils.isNotEmpty(beanName)) {
            for (Map.Entry<Class<?>, Map<String, Object>> entry : beanCache.entrySet()) {
                Class<?> cacheType = entry.getKey();
                if ((type == null || type.isAssignableFrom(cacheType)) && (entry.getValue().remove(beanName) != null)) {
                    log.debug("Removed bean {} of type {} !", beanName, type == null ? cacheType : type);
                }
            }
        }
    }

    /** 将类名首字母转为小写。 */
    private static String lowerFirst(String string) {
        if (string != null) {
            return string.substring(0, 1).toLowerCase(Locale.ENGLISH) + string.substring(1);
        }
        return null;
    }
}
