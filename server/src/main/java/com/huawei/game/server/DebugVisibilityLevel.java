package com.huawei.game.server;

import java.util.Locale;

enum DebugVisibilityLevel {
    NORMAL("normal"),
    SUMMARY("summary"),
    FULL("full");

    private final String cliValue;

    DebugVisibilityLevel(String cliValue) {
        this.cliValue = cliValue;
    }

    static DebugVisibilityLevel from(String value) {
        if (value == null || value.trim().isEmpty()) {
            return NORMAL;
        }
        String normalized = value.trim().replace('-', '_').toUpperCase(Locale.ROOT);
        if ("OFF".equals(normalized) || "NONE".equals(normalized)) {
            return NORMAL;
        }
        if ("SELF".equals(normalized)) {
            return SUMMARY;
        }
        if ("ALL".equals(normalized) || "GLOBAL".equals(normalized)) {
            return FULL;
        }
        for (DebugVisibilityLevel level : values()) {
            if (level.name().equals(normalized)) {
                return level;
            }
        }
        throw new IllegalArgumentException("Unsupported debug-visibility: " + value
                + ". Supported values: normal, summary, full.");
    }

    String cliValue() {
        return cliValue;
    }

    boolean enabled() {
        return this != NORMAL;
    }

    boolean full() {
        return this == FULL;
    }
}
