package com.huawei.game.server;
import com.huawei.game.Game.GameRecorder;
import com.huawei.game.config.OutputDirectoryResolver;
import lombok.extern.slf4j.Slf4j;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

@Slf4j
public class Application {
    /** 常量：默认回放文件路径。 */
    static final String DEFAULT_OUTPUT_DIRECTORY = OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY;

    /** 服务端启动入口。 */
    public static void main(String[] args) throws ParseException, IOException {
        Path logFilePath = LogFileConfigurer.configureProjectRootLogFile();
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
        options.addOption(Option.builder().option("o").required(false).hasArg(true).desc("Debug Mode").build());
        options.addOption(Option.builder().option("C").required(false).hasArg(true).desc("Player Info").build());
        options.addOption(
                Option.builder().option("v").required(false).hasArg(true).desc("Output View Range Replay").build());
        options.addOption(Option.builder().option("l").required(false).hasArg(true).desc("log level").build());
        options.addOption(Option.builder().option("m").longOpt("map").required(false).hasArg(true)
                .desc("External map config file path").build());
        options.addOption(Option.builder().longOpt("local-opponent").required(false).hasArg(true)
                .desc("Local single-client opponent mode: off, wait, baseline").build());

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);

        String joinIds = cmd.getOptionValue("C", "");
        log.info("game joinIds: {}", joinIds);
        System.setProperty("game.player.joinIds", joinIds);

        String ip = cmd.getOptionValue("h", "127.0.0.1");
        log.info("game ip: {}", ip);
        int port = Integer.parseInt(cmd.getOptionValue("p", "30000"));
        log.info("game port: {}", port);

        String roundMaxTimeout = cmd.getOptionValue("a", "1000");
        System.setProperty("game.runtimeSettings.roundMaxTimeout", roundMaxTimeout);
        log.info("game roundMaxTimeout: {}", roundMaxTimeout);

        String outputDirectory = cmd.getOptionValue("r", DEFAULT_OUTPUT_DIRECTORY);
        Path resolvedOutputDirectory = OutputDirectoryResolver.resolve(outputDirectory);
        System.setProperty("game.output.directory", resolvedOutputDirectory.toString());
        log.info("game outputDirectory: {}", resolvedOutputDirectory);
        applyMapPathOverride(cmd);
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

        String debug = cmd.getOptionValue("o", "false");
        System.setProperty("game.debugWithoutPlayers", debug);
        log.info("game debugWithoutPlayers: {}", debug);

        String debugWithViewRange = cmd.getOptionValue("v", "false");
        System.setProperty("game.debugWithViewRange", debugWithViewRange);
        log.info("game debugWithViewRange: {}", debugWithViewRange);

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
        System.setProperty("game.localOpponent", mode.name().toLowerCase(java.util.Locale.ROOT));
        log.info("game localOpponent: {}", mode.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** 校验服务端只允许两名玩家对战。 */
    static String requireTwoPlayers(String playerNum) {
        if (!"2".equals(playerNum)) {
            throw new IllegalArgumentException("Lychee arena server supports exactly 2 players per match.");
        }
        return playerNum;
    }
}
