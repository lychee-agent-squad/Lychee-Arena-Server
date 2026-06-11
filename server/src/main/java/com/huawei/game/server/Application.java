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
    static final String DEFAULT_OUTPUT_DIRECTORY = OutputDirectoryResolver.DEFAULT_OUTPUT_DIRECTORY;

    public static void main(String[] args) throws ParseException, IOException {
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
        options.addOption(Option.builder().option("e").required(false).hasArg(true).desc("Max Error Round").build());
        options.addOption(
                Option.builder().option("d").required(false).hasArg(true).desc("Client ready timeout").build());
        options.addOption(Option.builder().option("o").required(false).hasArg(true).desc("Debug Mode").build());
        options.addOption(Option.builder().option("C").required(false).hasArg(true).desc("Player Info").build());
        options.addOption(
                Option.builder().option("v").required(false).hasArg(true).desc("Output View Range Replay").build());
        options.addOption(Option.builder().option("l").required(false).hasArg(true).desc("log level").build());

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

        String playerNum = requireTwoPlayers(cmd.getOptionValue("n", "2"));
        System.setProperty("game.player.number", playerNum);
        log.info("game playerNum: {}", playerNum);

        String maxTimeoutRound = cmd.getOptionValue("e", "10");
        System.setProperty("game.runtimeSettings.maxTimeoutRound", maxTimeoutRound);
        log.info("game maxTimeoutRound: {}", maxTimeoutRound);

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

    static String requireTwoPlayers(String playerNum) {
        if (!"2".equals(playerNum)) {
            throw new IllegalArgumentException("Lychee arena server supports exactly 2 players per match.");
        }
        return playerNum;
    }
}
