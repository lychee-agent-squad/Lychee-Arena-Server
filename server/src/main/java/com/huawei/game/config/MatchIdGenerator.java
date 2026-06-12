package com.huawei.game.config;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;

/**
 * 生成单局比赛唯一标识。
 */
public final class MatchIdGenerator {
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");

    private MatchIdGenerator() {
    }

    /**
     * 按时间、双方玩家 ID 和随机串生成本局比赛 ID。
     */
    public static String create(int redPlayerId, int bluePlayerId) {
        String random = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        return String.format(Locale.ENGLISH, "match_%s_%d_vs_%d_%s",
                LocalDateTime.now().format(FORMATTER), redPlayerId, bluePlayerId, random);
    }
}
