package com.huawei.game.Game;
import org.springframework.lang.NonNull;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
public interface GameContext {
    /**
     * Not found bean
     */
    String NOT_FOUND_BEAN_WITH_TYPE_FOR_IDENTIFIER = "Not found bean with type [%s] for identifier: %s";

    /**
     * 获取当前游戏地图
     *
     * @return 游戏地图
     */
    @Deprecated
    com.huawei.game.Game.GameMap getGameMap();

    /**
     * 清空上下文，只清空当前上下文
     */
    void clear();

    /**
     * 根据类型获取bean
     *
     * @param type 类型
     * @param <T> 泛型参数
     * @return bean实例
     */
    <T> Optional<T> getBean(Class<T> type);

    /**
     * 根据类型获取bean
     *
     * @param type 类型
     * @param <T> 泛型参数
     * @return bean实例
     */
    @NonNull
    default <T> T getRequiredBean(Class<T> type) {
        return getBean(type).orElseThrow(() -> new GameException("Not found bean with type: " + type));
    }

    /**
     * 根据类型和名称获取bean实例
     *
     * @param type 类型
     * @param name 名称
     * @param <T> 泛型参数
     * @return bean实例
     */
    <T> Optional<T> getBean(Class<T> type, String name);

    /**
     * 根据类型和ID获取bean实例
     *
     * @param type 类型
     * @param id 唯一标识
     * @param <T> 泛型参数
     * @return bean实例
     */
    default <T> Optional<T> getBean(Class<T> type, int id) {
        return getBean(type, String.valueOf(id));
    }

    /**
     * 根据类型和名称获取bean实例
     *
     * @param type 类型
     * @param name 名称
     * @param <T> 泛型参数
     * @return bean实例
     */
    @NonNull
    default <T> T getRequiredBean(Class<T> type, String name) {
        return getBean(type, name).orElseThrow(() -> new GameException(
                String.format(Locale.ENGLISH, NOT_FOUND_BEAN_WITH_TYPE_FOR_IDENTIFIER, type, name)));
    }

    /**
     * 根据类型和ID获取bean实例
     *
     * @param type 类型
     * @param id 唯一标识
     * @param <T> 泛型参数
     * @return bean实例
     */
    @NonNull
    default <T> T getRequiredBean(Class<T> type, int id) {
        return getRequiredBean(type, String.valueOf(id));
    }

    /**
     * 根据类型和名称获取bean实例
     *
     * @param defaultValue 默认值
     * @param type 类型
     * @param name 名称
     * @param <T> 泛型参数
     * @return bean实例
     */
    <T> T getBeanWithDefault(T defaultValue, Class<T> type, String name);

    /**
     * 根据类型和名称获取bean实例
     *
     * @param defaultValue 默认值
     * @param type 类型
     * @param id 唯一标识
     * @param <T> 泛型参数
     * @return bean实例
     */
    default <T> T getBeanWithDefault(T defaultValue, Class<T> type, int id) {
        return getBeanWithDefault(defaultValue, type, String.valueOf(id));
    }

    /**
     * 根据类型获取Bean集合
     *
     * @param type 类型
     * @param <T> 泛型参数
     * @return bean集合
     */
    <T> Map<String, T> getBeansOfType(Class<T> type);

    /**
     * 添加bean
     *
     * @param bean 待添加bean实例
     */
    void putBean(Object bean);

    /**
     * 添加bean
     *
     * @param beanName bean名称
     * @param bean bean实例
     */
    void putBean(String beanName, Object bean);

    /**
     * 添加bean
     *
     * @param id 唯一标识
     * @param bean bean实例
     */
    default void putBean(int id, Object bean) {
        putBean(String.valueOf(id), bean);
    }

    /**
     * 根据名称和类型删除bean
     *
     * @param beanName bean名称
     * @param type 类型
     */
    void removeBean(String beanName, Class<?> type);

    /**
     * 根据名称和类型删除bean
     *
     * @param id 唯一标识
     * @param type 类型
     */
    default void removeBean(int id, Class<?> type) {
        removeBean(String.valueOf(id), type);
    }
}
