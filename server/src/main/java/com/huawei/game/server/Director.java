package com.huawei.game.server;

import com.huawei.game.Game.CampType;
import com.huawei.game.Game.GameBattlefield;
import com.huawei.game.Game.GameContext;
import com.huawei.game.Game.GameContexts;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GameOver;
import com.huawei.game.Game.GameOverPlayer;
import com.huawei.game.Game.GamePlayerMetadata;
import com.huawei.game.Game.GameRecorder;
import com.huawei.game.Game.GameRoleKeeper;
import com.huawei.game.Game.GameRoundManager;
import com.huawei.game.Game.GameStart;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GameStartPlayer;
import com.huawei.game.Game.GameStatus;
import com.huawei.game.Game.GenericGameContext;
import com.huawei.game.Game.LycheeGameRoleKeeper;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeRoundEvents;
import com.huawei.game.Game.LycheeTeamState;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.GameConfigurer;
import com.huawei.game.config.MapConfig;
import com.huawei.game.config.PlayerConfig;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.message.GameInquireMessage;
import com.huawei.game.message.GameOverMessage;
import com.huawei.game.message.GameStartMessage;
import com.huawei.game.message.inquire.GameInquire;
import com.huawei.game.message.inquire.PlayerInquire;
import com.huawei.game.message.inquire.PostStationInquire;
import com.huawei.game.model.GameActions;
import com.huawei.game.model.GameReady;
import com.huawei.game.model.GameRegistration;
import com.huawei.game.replay.ReplayMachine;
import com.huawei.game.replay.ReplayPlayer;
import com.huawei.game.utils.BattleRecorder;
import com.huawei.game.utils.JsonUtils;
import com.huawei.game.utils.MessageUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Timer;
import java.util.TimerTask;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * 荔枝争运战第一版导演。
 * 负责注册、开局、每 Tick 动作收集、服务端权威结算、状态帧和 replay 输出。
 */
@Slf4j
public class Director {
    public static final Director INSTANCE = new Director();

    public static final int COMPUTER_PLAYER_ID = Integer.MAX_VALUE;

    private static final String SIMPLE_COMPUTER = "Computer";

    private final Map<Integer, Consumer<String>> gameMessageConsumers = new HashMap<>();

    @Getter
    private final GameContext gameContext = new GenericGameContext();

    @Getter
    private final List<GameRoleKeeper> roleKeepers = StreamSupport.stream(
                    ServiceLoader.load(GameRoleKeeper.class).spliterator(), false)
            .sorted(Comparator.comparingInt(GameRoleKeeper::getOrder))
            .collect(Collectors.toList());

    private final List<Integer> executedRounds = new ArrayList<>();

    private int redPlayerId = -1;

    private int bluePlayerId = -1;

    private Director() {
    }

    public void reset() {
        log.info("荔枝争运战服务端初始化。");
        gameMessageConsumers.clear();
        executedRounds.clear();
        gameContext.clear();
        GameContexts.setGameContext(gameContext);

        GameConfig gameConfig = GameConfigurer.bindAndCreate("game", GameConfig.class);
        gameContext.putBean(gameConfig);
        gameContext.putBean(new GameBattlefield());
        gameContext.putBean(new GameRoundManager());
        detectedPresetPlayersCamp(gameConfig.getPlayer());

        Optional.ofNullable(gameConfig.getOutput())
                .map(output -> output.getReplayFilePath())
                .ifPresent(ReplayMachine.INSTANCE::setReplayFilePath);
        ReplayMachine.INSTANCE.reset();
        log.info("等待玩家接入，playerNumber={}", gameConfig.getPlayer().getNumber());
    }

    private void detectedPresetPlayersCamp(PlayerConfig playerConfig) {
        if (playerConfig == null || playerConfig.getJoinIds() == null || playerConfig.getJoinIds().length != 2) {
            redPlayerId = -1;
            bluePlayerId = -1;
            return;
        }
        redPlayerId = playerConfig.getJoinIds()[0];
        bluePlayerId = playerConfig.getJoinIds()[1];
        log.info("预设阵营：RED={}, BLUE={}", redPlayerId, bluePlayerId);
    }

    public synchronized void registerPlayer(GameRegistration registration, Consumer<String> startMessageConsumer) {
        int playerId = registration.getPlayerId();
        if (redPlayerId != -1 && bluePlayerId != -1 && redPlayerId != playerId && bluePlayerId != playerId) {
            log.error("玩家 {} 不在预设参赛列表 [{}, {}] 中。", playerId, redPlayerId, bluePlayerId);
            return;
        }

        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        if (battlefield.getStatus() != GameStatus.IDLE) {
            log.error("比赛已开始，不允许玩家 {} 重新注册。", playerId);
            return;
        }

        GamePlayerMetadata metadata = new GamePlayerMetadata(playerId);
        metadata.setPlayerName(trim(registration.getPlayerName(), 16));
        metadata.setVersion(trim(registration.getVersion(), 8));
        gameContext.putBean(playerId, metadata);
        gameMessageConsumers.put(playerId, startMessageConsumer);
        log.info("玩家注册：playerId={}, name={}, version={}", playerId, metadata.getPlayerName(), metadata.getVersion());

        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        int playerNumber = gameConfig.getPlayer().getNumber();
        if (gameContext.getBeansOfType(GamePlayerMetadata.class).size() < playerNumber) {
            log.info("当前注册人数不足，等待剩余玩家。need={}, current={}",
                    playerNumber, gameContext.getBeansOfType(GamePlayerMetadata.class).size());
            return;
        }
        if (gameContext.getBeansOfType(GamePlayerMetadata.class).size() > playerNumber) {
            throw new GameException(String.format(Locale.ENGLISH, "Only support %d players.", playerNumber));
        }
        if (playerNumber == 1) {
            addComputerPlayer();
        }
        startMatch();
    }

    private void addComputerPlayer() {
        GamePlayerMetadata computer = new GamePlayerMetadata(COMPUTER_PLAYER_ID);
        computer.setPlayerName(SIMPLE_COMPUTER);
        computer.setVersion("v1.0");
        computer.setOnline(true);
        gameContext.putBean(COMPUTER_PLAYER_ID, computer);
        log.info("单玩家模式补充电脑蓝方。");
    }

    private void startMatch() {
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        GameStart gameStart = startGame();
        battlefield.setStatus(GameStatus.STATING);
        battlefield.getGameMap().loadMap(gameStart.getMap());
        battlefield.setGamePlayers(gameContext.getBeansOfType(GamePlayerMetadata.class)
                .values()
                .stream()
                .collect(Collectors.toMap(GamePlayerMetadata::getPlayerId, gp -> gp)));

        roleKeepers.forEach(roleKeeper -> roleKeeper.init(gameContext));
        replayStart(gameStart);

        String startMessage = MessageUtils.format(new GameStartMessage(gameStart));
        gameMessageConsumers.values().forEach(consumer -> consumer.accept(startMessage));
        gameMessageConsumers.clear();
        GameRecorder.INSTANCE.setGameStartTime(System.currentTimeMillis());
        initStartTimer();
        log.info("比赛已开始，地图和初始状态已下发。");
    }

    private void replayStart(GameStart gameStart) {
        ReplayMachine.INSTANCE.start(replayStart -> {
            GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
            replayStart.setMap(gameStart.getMap());
            replayStart.setMapId(gameConfig.getMap() == null ? 0 : gameConfig.getMap().getMapId());
            replayStart.setPlayers(LycheeGameRoleKeeper.toReplayPlayers(gameContext));
            Optional.ofNullable(gameConfig.getRuntimeSettings())
                    .map(RuntimeSettings::getMaxTime)
                    .ifPresent(replayStart::setDurationRound);
        }, CampType.NONE);
    }

    public synchronized void playerReady(GameReady gameReady, Consumer<String> inquireMessageConsumer) {
        int playerId = gameReady.getPlayerId();
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> metadata.setOnline(true));
        gameMessageConsumers.putIfAbsent(playerId, inquireMessageConsumer);

        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        int playerNumber = gameConfig.getPlayer().getNumber();
        if (!battlefield.isPlayersOnline(playerNumber) || gameMessageConsumers.size() < playerNumber) {
            log.info("等待所有玩家 ready，need={}, current={}", playerNumber, gameMessageConsumers.size());
            return;
        }

        battlefield.setStatus(GameStatus.RUNNING);
        initTaskTimer();
        gameMessageConsumers.forEach((id, consumer) -> {
            consumer.accept(MessageUtils.format(new GameInquireMessage(inquire(1))));
            gameContext.getRequiredBean(GameRoundManager.class).recordTimeStamp(1);
            log.info("下发第 1 回合询问帧，playerId={}", id);
        });
    }

    public synchronized void playerAction(GameActions gameActions, Consumer<String> actionResultMessageConsumer) {
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        int playerId = gameActions.getPlayerId();
        if (!battlefield.getGamePlayers().containsKey(playerId)) {
            log.error("非法玩家动作：playerId={}", playerId);
            return;
        }
        if (battlefield.isGameOver()) {
            actionResultMessageConsumer.accept(MessageUtils.format(gameOverMessage()));
            return;
        }

        clearGameActions(gameActions);
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        roundManager.appendActions(gameActions);
        roundManager.recordClientActionInfo(gameActions.getRound(), playerId);
        gameMessageConsumers.putIfAbsent(playerId, actionResultMessageConsumer);

        int playerNumber = gameContext.getRequiredBean(GameConfig.class).getPlayer().getNumber();
        if (roundManager.canAction(playerNumber)) {
            directPlay();
        }
    }

    private void clearGameActions(GameActions gameActions) {
        if (gameActions.getActions() == null) {
            gameActions.setActions(new ArrayList<>());
        }
        if (gameActions.getActions().isEmpty()) {
            gameActions.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
        }
    }

    public void initInitiateTimer() {
        new Timer("lychee-register-timeout", true).schedule(new TimerTask() {
            @Override
            public void run() {
                gameContext.getBean(GameBattlefield.class)
                        .filter(battlefield -> battlefield.getStatus() == GameStatus.IDLE)
                        .ifPresent(battlefield -> {
                            GameConfig gameConfig = gameContext.getBean(GameConfig.class).orElse(null);
                            if (gameConfig == null) {
                                return;
                            }
                            long elapsed = System.currentTimeMillis() - GameRecorder.INSTANCE.getGameInitiateTime();
                            if (elapsed > gameConfig.getRuntimeSettings().getMaxRegisterTimeout()) {
                                log.warn("注册超时，比赛结束。registered={}",
                                        gameContext.getBeansOfType(GamePlayerMetadata.class).keySet());
                                gameMessageConsumers.values()
                                        .forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
                                gameOver();
                            }
                        });
            }
        }, 1000, 1000);
    }

    private void initStartTimer() {
        new Timer("lychee-ready-timeout", true).schedule(new TimerTask() {
            @Override
            public void run() {
                GameBattlefield battlefield = gameContext.getBean(GameBattlefield.class).orElse(null);
                if (battlefield == null || battlefield.getStatus() != GameStatus.STATING) {
                    return;
                }
                GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
                long elapsed = System.currentTimeMillis() - GameRecorder.INSTANCE.getGameStartTime();
                if (elapsed <= gameConfig.getRuntimeSettings().getMaxReadyTimeout()) {
                    return;
                }
                log.warn("ready 超时，比赛结束。");
                gameMessageConsumers.values().forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
                gameOver();
            }
        }, 1000, 1000);
    }

    private void initTaskTimer() {
        new Timer("lychee-round-timeout", true).schedule(new TimerTask() {
            @Override
            public void run() {
                GameBattlefield battlefield = gameContext.getBean(GameBattlefield.class).orElse(null);
                if (battlefield == null || battlefield.getStatus() != GameStatus.RUNNING) {
                    return;
                }
                GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
                if (roundManager.exceedMaxRoundTime(gameContext.getRequiredBean(GameConfig.class))) {
                    appendWaitActionsForMissingPlayers(roundManager);
                    directPlay();
                }
            }
        }, 1000, 200);
    }

    private void appendWaitActionsForMissingPlayers(GameRoundManager roundManager) {
        int round = roundManager.getRound();
        Map<Integer, GameActions> currentActions = roundManager.getCurrentRoundActions();
        for (Integer playerId : gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().keySet()) {
            if (currentActions.containsKey(playerId)) {
                continue;
            }
            GameActions wait = new GameActions();
            wait.setRound(round);
            wait.setPlayerId(playerId);
            wait.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
            roundManager.appendActions(wait);
            log.info("玩家本回合未提交动作，按 WAIT 处理。round={}, playerId={}", round, playerId);
        }
    }

    private void directPlay() {
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = roundManager.getRound();
        if (executedRounds.contains(round)) {
            return;
        }
        executedRounds.add(round);

        roleKeepers.stream()
                .map(roleKeeper -> roleKeeper.inquire(gameContext))
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .forEach(roundManager::appendActions);
        roleKeepers.forEach(roleKeeper -> roleKeeper.beforeAction(gameContext));
        roleKeepers.forEach(roleKeeper -> roleKeeper.action(gameContext));
        roleKeepers.forEach(roleKeeper -> roleKeeper.afterAction(gameContext));
        replayRound();

        RuntimeSettings runtimeSettings = gameContext.getRequiredBean(GameConfig.class).getRuntimeSettings();
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        if (runtimeSettings.getMaxGameRound() > 0 && round >= runtimeSettings.getMaxGameRound()) {
            gameOver();
            log.info("达到最大回合，比赛结束。round={}", round);
        }

        if (battlefield.isGameOver()) {
            GameOverMessage overMessage = gameOverMessage();
            gameMessageConsumers.values().forEach(consumer -> consumer.accept(MessageUtils.format(overMessage)));
            return;
        }

        int nextRound = roundManager.nextRound();
        gameMessageConsumers.forEach((id, consumer) -> {
            consumer.accept(MessageUtils.format(new GameInquireMessage(inquire(nextRound))));
            roundManager.recordTimeStamp(nextRound);
            log.info("下发询问帧，playerId={}, round={}", id, nextRound);
        });
    }

    private void replayRound() {
        int round = gameContext.getRequiredBean(GameRoundManager.class).getRound();
        List<LycheeReplayEvent> events = gameContext.getBean(LycheeRoundEvents.class)
                .map(LycheeRoundEvents::getEvents)
                .orElse(Collections.emptyList());
        ReplayMachine.INSTANCE.round(replayRound -> {
            replayRound.setRound(round);
            replayRound.setTick(round - 1);
            replayRound.setMessages(events);
            replayRound.setPlayers(LycheeGameRoleKeeper.toReplayPlayers(gameContext));
            for (ReplayPlayer player : replayRound.getPlayers()) {
                replayRound.getScores().put(player.getTeamId(), player.getTotalScore());
            }
        }, CampType.NONE);
    }

    public GameOverMessage gameOverMessage() {
        GameOver gameOver = new GameOver();
        Map<Integer, LycheeTeamState> stateMap = gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .collect(Collectors.toMap(LycheeTeamState::getPlayerId, state -> state));
        for (GamePlayerMetadata metadata : gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().values()) {
            LycheeTeamState state = stateMap.get(metadata.getPlayerId());
            gameOver.addPlayer(GameOverPlayer.builder()
                    .playerId(metadata.getPlayerId())
                    .playerName(metadata.getPlayerName())
                    .online(metadata.isOnline())
                    .camp(state == null ? metadata.getCamp().getId() : state.getCamp().getId())
                    .delivered(state != null && state.isDelivered())
                    .deliverRound(state == null ? 0 : state.getDeliverRound())
                    .freshness(state == null ? 0.0D : state.getFreshness())
                    .goodFruit(state == null ? 0 : state.getGoodFruit())
                    .badFruit(state == null ? 0 : state.getBadFruit())
                    .totalScore(state == null ? 0 : state.getTotalScore())
                    .totalGold(state == null ? 0 : state.getTotalScore())
                    .scoreDetail(state == null ? null : state.getScoreDetail())
                    .build());
        }
        replayFinish(gameOver);
        return new GameOverMessage(gameOver);
    }

    private void replayFinish(GameOver gameOver) {
        ReplayMachine.INSTANCE.finish(replayFinish -> {
            replayFinish.setOverRound(gameContext.getRequiredBean(GameRoundManager.class).getRound());
            replayFinish.setPlayers(gameOver.getPlayers());
            gameOver.getPlayers()
                    .stream()
                    .max(Comparator.comparingInt(GameOverPlayer::getTotalScore))
                    .ifPresent(player -> replayFinish.setWinnerPlayerId(player.getPlayerId()));
        }, CampType.NONE);
    }

    private GameInquire inquire(int round) {
        GameInquire gameInquire = new GameInquire();
        gameInquire.setRound(round);
        gameInquire.setPlayers(generateInquirePlayers());
        gameInquire.setPostStationInquires(generatePostStation());
        return gameInquire;
    }

    private List<PostStationInquire> generatePostStation() {
        return Collections.emptyList();
    }

    private List<PlayerInquire> generateInquirePlayers() {
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(this::toPlayerInquire)
                .collect(Collectors.toList());
    }

    private PlayerInquire toPlayerInquire(LycheeTeamState state) {
        PlayerInquire inquire = new PlayerInquire();
        inquire.setPlayerId(state.getPlayerId());
        inquire.setCamp(state.getCamp().getId());
        inquire.setTeamId(state.getCamp().name());
        inquire.setPlayerName(state.getPlayerName());
        inquire.setOnline(state.isOnline());
        inquire.setState(state.getState());
        inquire.setCurrentNodeId(state.getCurrentNodeId());
        inquire.setNextNodeId(state.getNextNodeId());
        inquire.setRouteEdgeId(state.getRouteEdgeId());
        inquire.setMoveProgress(state.getMoveProgress());
        inquire.setFreshness(state.getFreshness());
        inquire.setGoodFruit(state.getGoodFruit());
        inquire.setBadFruit(state.getBadFruit());
        inquire.setVerified(state.isVerified());
        inquire.setDelivered(state.isDelivered());
        inquire.setTotalScore(state.getTotalScore());
        inquire.setScoreDetail(state.getScoreDetail());
        inquire.setSupplies(state.getTotalScore());
        inquire.setMorale(state.getGoodFruit());
        return inquire;
    }

    private GameStart startGame() {
        MapConfig mapConfig = gameContext.getRequiredBean(GameConfig.class).getMap();
        GameStartMap gameStartMap = JsonUtils.readObject(mapConfig.getPath(), GameStartMap.class);
        if (gameStartMap == null) {
            throw new GameException("Failed to load map: " + mapConfig.getPath());
        }

        List<Integer> ids = gameContext.getBeansOfType(GamePlayerMetadata.class)
                .values()
                .stream()
                .map(GamePlayerMetadata::getPlayerId)
                .sorted()
                .collect(Collectors.toList());
        if (ids.isEmpty()) {
            throw new GameException("Not found any player id.");
        }
        GameStartPlayer red = bindCampAndCreateStartPlayer(CampType.RED, redPlayerId, ids.get(0));
        GameStartPlayer blue = bindCampAndCreateStartPlayer(CampType.BLUE, bluePlayerId, ids.get(ids.size() - 1));
        return GameStart.withPlayers(red, blue).playOnMap(gameStartMap);
    }

    private GameStartPlayer bindCampAndCreateStartPlayer(CampType campType, int presetPlayerId, int defaultPlayerId) {
        int playerId = presetPlayerId == -1 ? defaultPlayerId : presetPlayerId;
        GameStartPlayer startPlayer = new GameStartPlayer();
        startPlayer.setCamp(campType.getId());
        startPlayer.setPlayerId(playerId);
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> metadata.setCamp(campType));
        return startPlayer;
    }

    public synchronized void breakDown(Integer playerId) {
        log.warn("玩家断线，比赛进入结束流程。playerId={}", playerId);
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> metadata.setOnline(false));
        gameContext.getBean(LycheeTeamState.class, playerId).ifPresent(state -> state.setOnline(false));
        gameOver();
        gameMessageConsumers.values().forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
    }

    public boolean isGameOver() {
        return gameContext.getBean(GameBattlefield.class).map(GameBattlefield::isGameOver).orElse(false);
    }

    public synchronized void gameOver() {
        if (isGameOver()) {
            return;
        }
        BattleRecorder.outputResultFile(gameContext);
        gameContext.getBean(GameBattlefield.class).ifPresent(battlefield -> battlefield.setStatus(GameStatus.OVER));
    }

    private String trim(String value, int maxLength) {
        String safe = Objects.toString(value, "");
        return safe.length() <= maxLength ? safe : safe.substring(0, maxLength);
    }
}
