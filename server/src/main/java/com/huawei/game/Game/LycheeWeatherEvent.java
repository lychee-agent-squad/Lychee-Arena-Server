package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
public class LycheeWeatherEvent {
    /** 天气事件 ID。 */
    private String weatherId;

    /** 类型标识。 */
    private String type;

    /** 天气影响区域。 */
    private String region = "ALL";

    /** 开始回合。 */
    private int startRound;

    /** 总持续回合数。 */
    private int durationRound;

    /** 结束回合。 */
    private int endRound;

    /** 预报回合。 */
    private int forecastRound;

    /** 新鲜度损耗倍率。 */
    private double freshnessMultiplier = 1.0D;

    /** 路线移动成本倍率表。 */
    private Map<String, Double> routeCostMultiplier = new LinkedHashMap<>();

    /** 处理回合增量表。 */
    private Map<String, Integer> processRoundAdd = new LinkedHashMap<>();

    /** 判断是否是否生效。 */
    public boolean isActive(int round) {
        return round >= startRound && round < startRound + durationRound;
    }

    /** 判断天气预报是否可见。 */
    public boolean isForecastVisible(int round, int forecastLeadRound) {
        return round >= startRound - forecastLeadRound && round < startRound;
    }

    /** 获取结束回合。 */
    public int getEndRound() {
        return endRound > 0 ? endRound : startRound + durationRound;
    }

    /** 获取预报回合。 */
    public int getForecastRound() {
        return forecastRound > 0 ? forecastRound : Math.max(1, startRound - 30);
    }
}
