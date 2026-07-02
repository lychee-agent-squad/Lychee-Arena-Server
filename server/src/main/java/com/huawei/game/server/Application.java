package com.huawei.game.server;
import com.huawei.game.Game.GameRecorder;
import com.huawei.game.client.LocalOpponentMode;
import com.huawei.game.config.OutputDirectoryResolver;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.HelpFormatter;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;

@Slf4j
public class Application {
    /** 常量：默认回放文件路径。 */
    static final String DEFAULT_OUTPUT_DIRECTORY = OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY;

    /** 启动参数未传 -a 时使用的单回合最大等待时间。 */
    static final String DEFAULT_ROUND_MAX_TIMEOUT = "500";

    /** 服务端启动入口。 */
    public static void main(String[] args) throws ParseException, IOException {
        Options options = buildOptions();

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);
        if (cmd.hasOption("help") || cmd.hasOption("?")) {
            printStartupHelp(options);
            return;
        }

        String outputDirectory = cmd.getOptionValue("r", DEFAULT_OUTPUT_DIRECTORY);
        Path resolvedOutputDirectory = OutputDirectoryResolver.resolve(outputDirectory);
        Path logFilePath = LogFileConfigurer.configureMatchOutputLogFile(resolvedOutputDirectory);
        log.info("match log file enabled, logFilePath={}", logFilePath);

        String joinIds = cmd.getOptionValue("C", "");
        log.info("game joinIds: {}", joinIds);
        System.setProperty("game.player.joinIds", joinIds);

        String ip = cmd.getOptionValue("h", "127.0.0.1");
        log.info("game ip: {}", ip);
        int port = Integer.parseInt(cmd.getOptionValue("p", "30000"));
        log.info("game port: {}", port);

        String roundMaxTimeout = cmd.getOptionValue("a", DEFAULT_ROUND_MAX_TIMEOUT);
        System.setProperty("game.runtimeSettings.roundMaxTimeout", roundMaxTimeout);
        log.info("game roundMaxTimeout: {}", roundMaxTimeout);

        System.setProperty("game.output.directory", resolvedOutputDirectory.toString());
        log.info("game outputDirectory: {}", resolvedOutputDirectory);
        applyMapPathOverride(cmd);
        applyStartupModeOverride(cmd);
        applyDebugVisibilityOverride(cmd);
        applyDebugReplayOverride(cmd);
        applySeedOverride(cmd);
        applyCampPolicyOverride(cmd);
        applyCampPlayerOverride(cmd);
        applyMatchIdOverride(cmd);
        applyLocalOpponentOverride(cmd);

        String playerNum = requireTwoPlayers(cmd.getOptionValue("n", "2"));
        System.setProperty("game.player.number", playerNum);
        log.info("game playerNum: {}", playerNum);

        String maxRegisterTimeout = cmd.getOptionValue("c", "30000");
        System.setProperty("game.runtimeSettings.maxRegisterTimeout", maxRegisterTimeout);
        log.info("game maxRegisterTimeout: {}", maxRegisterTimeout);

        String maxReadyTimeout = cmd.getOptionValue("d", "30000");
        System.setProperty("game.runtimeSettings.maxReadyTimeout", maxReadyTimeout);
        log.info("game maxReadyTimeout: {}", maxReadyTimeout);

        String logLevel = cmd.getOptionValue("l", "INFO");
        log.info("game log level: {}", logLevel);
        log.info("game logFilePath: {}", logFilePath);
        Configurator.setAllLevels(LogManager.getRootLogger().getName(), Level.toLevel(logLevel));
        File outputDir = resolvedOutputDirectory.toFile();
        if (!outputDir.exists()) {
            boolean createDir = outputDir.mkdirs();
            log.info("output dir not exist. create result : {}", createDir);
        }
        GameRecorder.INSTANCE.setGameInitiateTime(System.currentTimeMillis());
        Director.INSTANCE.initInitiateTimer();
        GameServer.listen(ip, port).start();
    }

    static Options buildOptions() {
        Options options = new Options();
        options.addOption(Option.builder().option("h").required(false).hasArg(true).desc("Socket listen host").build());
        options.addOption(Option.builder().option("p").required(false).hasArg(true).desc("Socket listen port").build());
        options.addOption(
                Option.builder().option("a").required(false).hasArg(true).desc("Client action message timeout").build());
        options.addOption(
                Option.builder().option("r").required(false).hasArg(true).desc("Replay File Directory").build());
        options.addOption(Option.builder().option("n").required(false).hasArg(true).desc("Player Number").build());
        options.addOption(
                Option.builder().option("c").required(false).hasArg(true).desc("Client registration timeout").build());
        options.addOption(
                Option.builder().option("d").required(false).hasArg(true).desc("Client ready timeout").build());
        options.addOption(Option.builder("?").longOpt("help").required(false)
                .desc("Show server startup help").build());
        options.addOption(Option.builder().option("C").required(false).hasArg(true).desc("Player Info").build());
        options.addOption(Option.builder().option("l").required(false).hasArg(true).desc("log level").build());
        options.addOption(Option.builder().option("m").longOpt("map").required(false).hasArg(true)
                .desc("External map config file path").build());
        options.addOption(Option.builder().longOpt("local-opponent").required(false).hasArg(true)
                .desc("Local single-client opponent mode: off, wait, baseline").build());
        options.addOption(Option.builder().longOpt("mode").required(false).hasArg(true)
                .desc("Server startup mode: match, client-debug").build());
        options.addOption(Option.builder().longOpt("debug-visibility").required(false).hasArg(true)
                .desc("Client debug visibility: normal, summary, full").build());
        options.addOption(Option.builder().longOpt("debug-replay").required(false).hasArg(true)
                .desc("Enable server private debug_replay.txt output: true, false. Default false").build());
        options.addOption(Option.builder().longOpt("seed").required(false).hasArg(true)
                .desc("Fixed match random seed").build());
        options.addOption(Option.builder().longOpt("camp-policy").required(false).hasArg(true)
                .desc("Camp assignment policy: fixed, swap-by-seed").build());
        options.addOption(Option.builder().longOpt("red-player-id").required(false).hasArg(true)
                .desc("Explicit red player id for mirror fairness audit").build());
        options.addOption(Option.builder().longOpt("blue-player-id").required(false).hasArg(true)
                .desc("Explicit blue player id for mirror fairness audit").build());
        options.addOption(Option.builder().longOpt("match-id").required(false).hasArg(true)
                .desc("Fixed match id for local client debugging").build());
        return options;
    }

    static void printStartupHelp(Options options) {
        HelpFormatter formatter = new HelpFormatter();
        formatter.setWidth(120);
        formatter.printHelp("java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar", options, true);
    }

    /** 根据启动参数覆盖地图配置路径。 */
    static void applyMapPathOverride(CommandLine cmd) {
        String mapPath = cmd.getOptionValue("m");
        if (mapPath == null || mapPath.trim().isEmpty()) {
            return;
        }
        String normalizedMapPath = mapPath.trim();
        System.setProperty("game.map.path", normalizedMapPath);
        log.info("game mapPath override: {}", normalizedMapPath);
    }

    /** Applies local single-client opponent mode. */
    static void applyLocalOpponentOverride(CommandLine cmd) {
        String localOpponent = cmd.getOptionValue("local-opponent");
        if (localOpponent == null || localOpponent.trim().isEmpty()) {
            return;
        }
        LocalOpponentMode mode = LocalOpponentMode.from(localOpponent);
        System.setProperty("game.localOpponent", mode.cliValue());
        log.info("game localOpponent: {}", mode.cliValue());
    }

    /** 校验服务端只允许两名玩家对战。 */
    /** Applies the clear server startup mode without changing local-opponent. */
    static void applyStartupModeOverride(CommandLine cmd) {
        String startupMode = cmd.getOptionValue("mode");
        if (startupMode == null || startupMode.trim().isEmpty()) {
            return;
        }
        ServerStartupMode mode = ServerStartupMode.from(startupMode);
        System.setProperty("game.startupMode", mode.cliValue());
        if (mode.clientDebug() && System.getProperty("game.debugVisibility") == null) {
            System.setProperty("game.debugVisibility", DebugVisibilityLevel.SUMMARY.cliValue());
        }
        log.info("game startupMode: {}", mode.cliValue());
    }

    /** Applies client debug visibility level. */
    static void applyDebugVisibilityOverride(CommandLine cmd) {
        String visibility = cmd.getOptionValue("debug-visibility");
        if (visibility == null || visibility.trim().isEmpty()) {
            return;
        }
        DebugVisibilityLevel level = DebugVisibilityLevel.from(visibility);
        System.setProperty("game.debugVisibility", level.cliValue());
        log.info("game debugVisibility: {}", level.cliValue());
    }

    /** Applies private server debug replay output switch. */
    static void applyDebugReplayOverride(CommandLine cmd) {
        String debugReplay = cmd.getOptionValue("debug-replay");
        if (debugReplay == null || debugReplay.trim().isEmpty()) {
            return;
        }
        String normalizedDebugReplay = debugReplay.trim().toLowerCase(Locale.ROOT);
        if (!"true".equals(normalizedDebugReplay) && !"false".equals(normalizedDebugReplay)) {
            throw new IllegalArgumentException("Invalid debug-replay: " + debugReplay
                    + ". Allowed values: true, false.");
        }
        System.setProperty("game.output.debugReplayEnabled", normalizedDebugReplay);
        log.info("game debugReplay: {}", normalizedDebugReplay);
    }

    /** Applies a fixed deterministic match seed. */
    static void applySeedOverride(CommandLine cmd) {
        String seed = cmd.getOptionValue("seed");
        if (seed == null || seed.trim().isEmpty()) {
            return;
        }
        try {
            long parsed = Long.parseLong(seed.trim());
            System.setProperty("game.seed", Long.toString(parsed));
            log.info("game seed: {}", parsed);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid seed: " + seed + ". Seed must be a long integer.", ex);
        }
    }

    /** Applies camp assignment policy for mirror fairness audits. */
    static void applyCampPolicyOverride(CommandLine cmd) {
        String campPolicy = cmd.getOptionValue("camp-policy");
        if (campPolicy == null || campPolicy.trim().isEmpty()) {
            return;
        }
        String normalizedCampPolicy = campPolicy.trim().toLowerCase(Locale.ROOT);
        if (!"fixed".equals(normalizedCampPolicy) && !"swap-by-seed".equals(normalizedCampPolicy)) {
            throw new IllegalArgumentException("Invalid camp-policy: " + campPolicy
                    + ". Allowed values: fixed, swap-by-seed.");
        }
        System.setProperty("game.campPolicy", normalizedCampPolicy);
        log.info("game campPolicy: {}", normalizedCampPolicy);
    }

    /** Applies explicit red/blue player ids for mirror fairness audits. */
    static void applyCampPlayerOverride(CommandLine cmd) {
        String redPlayerId = cmd.getOptionValue("red-player-id");
        String bluePlayerId = cmd.getOptionValue("blue-player-id");
        boolean hasRed = redPlayerId != null && !redPlayerId.trim().isEmpty();
        boolean hasBlue = bluePlayerId != null && !bluePlayerId.trim().isEmpty();
        if (!hasRed && !hasBlue) {
            return;
        }
        if (!hasRed || !hasBlue) {
            throw new IllegalArgumentException("red-player-id and blue-player-id must be configured together.");
        }
        int red = parsePositivePlayerId("red-player-id", redPlayerId);
        int blue = parsePositivePlayerId("blue-player-id", bluePlayerId);
        if (red == blue) {
            throw new IllegalArgumentException("red-player-id and blue-player-id must be different.");
        }
        System.setProperty("game.player.redPlayerId", Integer.toString(red));
        System.setProperty("game.player.bluePlayerId", Integer.toString(blue));
        log.info("game explicit camps: redPlayerId={}, bluePlayerId={}", red, blue);
    }

    private static int parsePositivePlayerId(String optionName, String value) {
        try {
            int playerId = Integer.parseInt(value.trim());
            if (playerId <= 0) {
                throw new NumberFormatException("non-positive");
            }
            return playerId;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + optionName + ": " + value
                    + ". Player id must be a positive integer.", ex);
        }
    }

    /** Applies a fixed match id for repeatable local debugging. */
    static void applyMatchIdOverride(CommandLine cmd) {
        String matchId = cmd.getOptionValue("match-id");
        if (matchId == null || matchId.trim().isEmpty()) {
            return;
        }
        String normalizedMatchId = matchId.trim();
        System.setProperty("game.matchId", normalizedMatchId);
        log.info("game matchId: {}", normalizedMatchId);
    }

    static String requireTwoPlayers(String playerNum) {
        if (!"2".equals(playerNum)) {
            throw new IllegalArgumentException("Lychee arena server supports exactly 2 players per match.");
        }
        return playerNum;
    }
}
