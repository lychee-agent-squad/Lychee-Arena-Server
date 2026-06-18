package com.huawei.game.server;

import java.util.Locale;

enum LocalOpponentMode {
    OFF,
    WAIT,
    BASELINE;

    static LocalOpponentMode from(String value) {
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

    boolean enabled() {
        return this != OFF;
    }
}
