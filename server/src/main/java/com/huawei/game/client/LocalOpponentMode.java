package com.huawei.game.client;

import java.util.Locale;

public enum LocalOpponentMode {
    OFF,
    WAIT,
    BASELINE;

    public static LocalOpponentMode from(String value) {
        if (value == null || value.trim().isEmpty()) {
            return OFF;
        }
        String normalized = value.trim().replace('-', '_').toUpperCase(Locale.ROOT);
        for (LocalOpponentMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unsupported local-opponent mode: " + value
                + ". Supported values: off, wait, baseline.");
    }

    public boolean enabled() {
        return this != OFF;
    }

    public String cliValue() {
        return name().toLowerCase(Locale.ROOT);
    }
}
