package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
public class LycheeWeatherEvent {
    private String weatherId;

    private String type;

    private String region = "ALL";

    private int startRound;

    private int durationRound;

    private int endRound;

    private int forecastRound;

    private double freshnessMultiplier = 1.0D;

    private Map<String, Double> routeCostMultiplier = new LinkedHashMap<>();

    private Map<String, Integer> processRoundAdd = new LinkedHashMap<>();

    public boolean isActive(int round) {
        return round >= startRound && round < startRound + durationRound;
    }

    public boolean isForecastVisible(int round, int forecastLeadRound) {
        return round >= startRound - forecastLeadRound && round < startRound;
    }

    public int getEndRound() {
        return endRound > 0 ? endRound : startRound + durationRound;
    }

    public int getForecastRound() {
        return forecastRound > 0 ? forecastRound : Math.max(1, startRound - 30);
    }
}
