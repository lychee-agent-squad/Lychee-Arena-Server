package com.huawei.game.utils;

import com.huawei.game.Game.GameContext;
import com.huawei.game.Game.GameOver;
import com.huawei.game.Game.GameOverPlayer;
import com.huawei.game.Game.LycheeGameRoleKeeper;
import com.huawei.game.Game.LycheeScoreDetail;
import com.huawei.game.config.GameConfig;
import com.huawei.game.replay.ReplayPlayer;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * 输出裁判结果文件，供自动化验收读取。
 */
@Slf4j
public class BattleRecorder {
    private static final String CSV_HEADER =
            "team_id,online,round,good_fruit_number,freshness,total_score,score_delivery,score_good_fruit,"
                    + "score_freshness,score_time,score_tasks,score_bounty,score_penalty,main_route,road_rounds,"
                    + "water_rounds,mountain_rounds,branch_rounds,route_switch_count,route_task_score,"
                    + "route_resource_count,progress,player_name";

    /** 输出当前对局的结果文件。 */
    public static void outputResultFile(GameContext gameContext) {
        outputResultFile(gameContext, null);
    }

    /** 输出当前对局的结果文件。 */
    public static void outputResultFile(GameContext gameContext, GameOver gameOver) {
        try {
            String dataFilePath = gameContext.getBean(GameConfig.class)
                    .map(GameConfig::getOutput)
                    .map(output -> StringUtils.trimToEmpty(output.getDataFilePath()))
                    .filter(StringUtils::isNotBlank)
                    .orElse("");
            if (StringUtils.isBlank(dataFilePath)) {
                log.info("skip result file output because match output path is not configured.");
                return;
            }
            Path resultPath = Paths.get(dataFilePath);
            Optional.ofNullable(resultPath.getParent()).ifPresent(parent -> {
                try {
                    Files.createDirectories(parent);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            String csv = gameOver == null ? replayPlayersCsv(gameContext) : gameOverCsv(gameOver);
            Files.write(resultPath, csv.getBytes(StandardCharsets.UTF_8));
            log.info("已输出比赛结果文件：{}", resultPath);
        } catch (Exception ex) {
            log.error("输出比赛结果文件失败：{}", ExceptionUtils.getStackTrace(ex));
        }
    }

    private static String gameOverCsv(GameOver gameOver) {
        List<String> lines = new ArrayList<>();
        lines.add(CSV_HEADER);
        if (gameOver != null) {
            for (GameOverPlayer player : gameOver.getPlayers()) {
                LycheeScoreDetail scoreDetail = scoreDetail(player.getScoreDetail());
                lines.add(csvLine(
                        String.valueOf(player.getPlayerId()),
                        booleanText(player.isOnline()),
                        roundText(player.getDeliverRound(), gameOver.getOverRound()),
                        String.valueOf(player.getGoodFruit()),
                        freshnessText(player.getFreshness()),
                        String.valueOf(player.getTotalScore()),
                        String.valueOf(scoreDetail.getDelivery()),
                        String.valueOf(scoreDetail.getGoodFruit()),
                        String.valueOf(scoreDetail.getFreshness()),
                        String.valueOf(scoreDetail.getTime()),
                        String.valueOf(scoreDetail.getTasks()),
                        String.valueOf(scoreDetail.getBounty()),
                        String.valueOf(scoreDetail.getPenalty()),
                        player.getMainRoute(),
                        String.valueOf(player.getRoadRounds()),
                        String.valueOf(player.getWaterRounds()),
                        String.valueOf(player.getMountainRounds()),
                        String.valueOf(player.getBranchRounds()),
                        String.valueOf(player.getRouteSwitchCount()),
                        player.getRouteTaskScore(),
                        player.getRouteResourceCount(),
                        progressText(player.getProgress(), player.isDelivered()),
                        player.getPlayerName()));
            }
        }
        return String.join("\n", lines) + "\n";
    }

    private static String replayPlayersCsv(GameContext gameContext) {
        List<String> lines = new ArrayList<>();
        lines.add(CSV_HEADER);
        for (ReplayPlayer player : LycheeGameRoleKeeper.toReplayPlayers(gameContext)) {
            LycheeScoreDetail scoreDetail = scoreDetail(player.getScoreDetail());
            lines.add(csvLine(
                    numberText(player.getPlayerId()),
                    booleanText(player.isOnline()),
                    String.valueOf(player.getDeliverRound()),
                    String.valueOf(player.getGoodFruit()),
                    freshnessText(player.getFreshness()),
                    String.valueOf(player.getTotalScore()),
                    String.valueOf(scoreDetail.getDelivery()),
                    String.valueOf(scoreDetail.getGoodFruit()),
                    String.valueOf(scoreDetail.getFreshness()),
                    String.valueOf(scoreDetail.getTime()),
                    String.valueOf(scoreDetail.getTasks()),
                    String.valueOf(scoreDetail.getBounty()),
                    String.valueOf(scoreDetail.getPenalty()),
                    player.getMainRoute(),
                    String.valueOf(player.getRoadRounds()),
                    String.valueOf(player.getWaterRounds()),
                    String.valueOf(player.getMountainRounds()),
                    String.valueOf(player.getBranchRounds()),
                    String.valueOf(player.getRouteSwitchCount()),
                    player.getRouteTaskScore(),
                    player.getRouteResourceCount(),
                    progressText(player.getProgress(), player.isDelivered()),
                    player.getName()));
        }
        return String.join("\n", lines) + "\n";
    }

    private static String roundText(int deliverRound, int overRound) {
        return String.valueOf(deliverRound > 0 ? deliverRound : overRound);
    }

    private static LycheeScoreDetail scoreDetail(Object value) {
        if (value instanceof LycheeScoreDetail) {
            return (LycheeScoreDetail) value;
        }
        return new LycheeScoreDetail();
    }

    private static String freshnessText(double freshness) {
        return String.format(Locale.US, "%.2f", freshness);
    }

    private static String progressText(double progress, boolean delivered) {
        double normalized = progress > 0.0D ? progress : (delivered ? 1.0D : 0.0D);
        double clamped = Math.max(0.0D, Math.min(1.0D, normalized));
        return String.format(Locale.US, "%.2f%%", clamped * 100.0D);
    }

    private static String numberText(Integer value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static String booleanText(boolean value) {
        return value ? "TRUE" : "FALSE";
    }

    private static String csvLine(String... values) {
        List<String> cells = new ArrayList<>();
        for (String value : values) {
            cells.add(csvValue(value));
        }
        return String.join(",", cells);
    }

    private static String csvValue(String value) {
        String normalized = value == null ? "" : value;
        boolean needQuote = normalized.contains(",")
                || normalized.contains("\"")
                || normalized.contains("\n")
                || normalized.contains("\r");
        if (!needQuote) {
            return normalized;
        }
        return "\"" + normalized.replace("\"", "\"\"") + "\"";
    }
}
