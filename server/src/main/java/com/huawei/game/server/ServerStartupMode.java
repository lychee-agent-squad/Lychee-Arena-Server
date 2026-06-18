package com.huawei.game.server;

import java.util.Locale;

enum ServerStartupMode {
    MATCH("match"),
    CLIENT_DEBUG("client-debug");

    private final String cliValue;

    ServerStartupMode(String cliValue) {
        this.cliValue = cliValue;
    }

    static ServerStartupMode from(String value) {
        if (value == null || value.trim().isEmpty()) {
            return MATCH;
        }
        String normalized = value.trim().replace('-', '_').toUpperCase(Locale.ROOT);
        if ("NORMAL".equals(normalized)) {
            return MATCH;
        }
        if ("DEBUG".equals(normalized) || "CLIENTDEBUG".equals(normalized)) {
            return CLIENT_DEBUG;
        }
        for (ServerStartupMode mode : values()) {
            if (mode.name().equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unsupported mode: " + value
                + ". Supported values: match, client-debug.");
    }

    String cliValue() {
        return cliValue;
    }

    boolean clientDebug() {
        return this == CLIENT_DEBUG;
    }
}
