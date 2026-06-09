package com.huawei.game.server;
import com.huawei.game.Game.GameRecorder;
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

@Slf4j
public class Application {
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

        String roundMaxTimeout = cmd.getOptionValue("a", "500");
        System.setProperty("game.runtimeSettings.roundMaxTimeout", roundMaxTimeout);
        log.info("game roundMaxTimeout: {}", roundMaxTimeout);

        String replayFilePath = cmd.getOptionValue("r", "./replay.txt");
        System.setProperty("game.output.replayFilePath", replayFilePath);
        log.info("game replayFilePath: {}", replayFilePath);

        String playerNum = cmd.getOptionValue("n", "2");
        System.setProperty("game.player.number", playerNum);
        if (!"1".equals(playerNum) && !"2".equals(playerNum)) {
            log.error("error parameter -n : {}", playerNum);
        }
        log.info("game playerNum: {}", playerNum);

        String maxTimeoutRound = cmd.getOptionValue("e", "10");
        System.setProperty("game.runtimeSettings.maxTimeoutRound", maxTimeoutRound);
        log.info("game maxTimeoutRound: {}", maxTimeoutRound);

        String maxRegisterTimeout = cmd.getOptionValue("c", "30000");
        System.setProperty("game.runtimeSettings.maxRegisterTimeout", maxRegisterTimeout);
        log.info("game maxRegisterTimeout: {}", maxRegisterTimeout);

        String maxReadyTimeout = cmd.getOptionValue("d", "500");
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
//        调试模式，先关闭
//        if (Boolean.parseBoolean(System.getProperty("game.debugWithoutPlayers"))) {
//            GameClient redClient = GameClient.connect(ip, port).withPlayer(1111, "Player_1", "1.0");
//            redClient.start();
//            GameClient blueClient = GameClient.connect(ip, port)
//                    .withPlayer(Director.COMPUTER_PLAYER_ID, "Player_2", "1.0");
//            blueClient.start();
//        }

        boolean deleteStatus = new File(replayFilePath).delete();
        log.info("application start. deleteStatus : {}", deleteStatus);
        File parentFile = new File(replayFilePath).getParentFile();
        if (parentFile != null && !parentFile.exists()) {
            boolean createDir = parentFile.mkdirs();
            log.info("replay dir not exist. create result : {}", createDir);
        }

        if (!new File(replayFilePath).exists()) {
            boolean createReplayFile = new File(replayFilePath).createNewFile();
            log.info("replay file not exist. create result : {}", createReplayFile);
        }
        GameRecorder.INSTANCE.setGameInitiateTime(System.currentTimeMillis());
        Director.INSTANCE.initInitiateTimer();
        GameServer.listen(ip, port).start();
    }
}
