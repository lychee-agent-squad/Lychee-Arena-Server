package com.huawei.game.server;

import static java.util.stream.Collectors.toMap;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.huawei.game.Game.*;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.*;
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
import com.huawei.game.utils.BattleRecorder;
import com.huawei.game.utils.JsonUtils;
import com.huawei.game.utils.MessageUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * @Description
 * @Author ThreeStone
 **/
@Slf4j
public class Director {
    /**
     * 单例
     */
    public static final Director INSTANCE = new Director();

    private static final int NEUTRAL_PLAYER_ID = -1;

    public static final int COMPUTER_PLAYER_ID = Integer.MAX_VALUE;

    private static final String SIMPLE_COMPUTER = "Computer";

    private final Map<Integer, Consumer<String>> gameMessageConsumers = new HashMap<>();

    @Getter
    private final GameContext gameContext = new GenericGameContext();

    @Getter
    private final List<GameRoleKeeper> roleKeepers = StreamSupport.stream(
                    ServiceLoader.load(GameRoleKeeper.class).spliterator(), false)
            // 执行顺序加载
            .sorted(Comparator.comparingInt(GameRoleKeeper::getOrder))
            .collect(Collectors.toList());

    private int redPlayerId = -1;

    private int bluePlayerId = -1;

    private final List<Integer> executedRounds = new ArrayList<>();

    private Director() {
    }

    /**
     * 游戏重置
     */
    public void reset() {
        log.info("Welcome to Game Server!");
        gameMessageConsumers.clear();
        gameContext.clear();
        GameContexts.setGameContext(gameContext);
        GameConfig gameConfig = GameConfigurer.bindAndCreate("game", GameConfig.class);
        // 初始化游戏配置
        gameContext.putBean(gameConfig);
        // 初始化游戏战场
        gameContext.putBean(new GameBattlefield());
        // 初始化游戏回合管理器
        gameContext.putBean(new GameRoundManager());
        detectedPresetPlayersCamp(gameConfig.getPlayer());
        // todo 重置回放 replay.txt文件
//        ReplayMachine.INSTANCE.reset();
//        String replayFilePath = gameConfig.getOutput().getReplayFilePath();
//        if (StringUtils.isNotEmpty(replayFilePath)) {
//            ReplayMachine.INSTANCE.setReplayFilePath(replayFilePath);
//            log.info("Detected preset replay file path: {}", replayFilePath);
//        }
        log.info("The Game Server is waiting for players...");
    }

    private void detectedPresetPlayersCamp(PlayerConfig playerConfig) {
        int[] joinIds = playerConfig.getJoinIds();
        if (joinIds != null && joinIds.length == 2) {
            this.redPlayerId = joinIds[0];
            this.bluePlayerId = joinIds[1];
            log.info("Detected join players: {} choose red camp, {} choose blue camp!", redPlayerId, bluePlayerId);
        }
    }

    /**
     * 注册玩家
     * <p>
     * 不同的玩家在不同的线程中注册，需要保持同步
     *
     * @param registration 注册信息
     * @param startMessageConsumer 游戏开始消息消费者
     */
    public synchronized void registerPlayer(GameRegistration registration, Consumer<String> startMessageConsumer) {
        int playerId = registration.getPlayerId();
        if (redPlayerId != -1 && bluePlayerId != -1 && redPlayerId != playerId && bluePlayerId != playerId) {
            log.error("Unexpected player {} join the game, must is one of [{}, {}]!", playerId, redPlayerId,
                    bluePlayerId);
            return;
        }
        GameBattlefield gameBattlefield = gameContext.getRequiredBean(GameBattlefield.class);
        if (gameBattlefield.getStatus() != GameStatus.IDLE) {
            log.error("Not allow register player {} on running game!", playerId);
            return;
        }
        String playerName = registration.getPlayerName();
        log.info("Welcome player {}-{} join the game!", playerId, playerName);
        // 游戏配置
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        PlayerConfig playerConfig = gameConfig.getPlayer();
        int playerNumber = playerConfig.getNumber();
        // 注册玩家元数据
        GamePlayerMetadata playerMetadata = new GamePlayerMetadata(playerId);
        gameContext.putBean(playerId, playerMetadata);
        playerMetadata.setPlayerName(playerName);
        playerMetadata.setVersion(registration.getVersion());
        gameMessageConsumers.put(playerId, startMessageConsumer);
        Collection<GamePlayerMetadata> players = gameContext.getBeansOfType(GamePlayerMetadata.class).values();
        if (players.size() < playerNumber) {
            log.warn("The game need {} players join, waiting for players...", playerNumber);
        } else if (players.size() == playerNumber) {
            if (playerNumber == 1) {
                GamePlayerMetadata computer = new GamePlayerMetadata(COMPUTER_PLAYER_ID);
                computer.setPlayerName(SIMPLE_COMPUTER);
                computer.setOnline(true);
                computer.setVersion("v1.0");
                gameContext.putBean(COMPUTER_PLAYER_ID, computer);

                GameRoundManager gameRoundManager = gameContext.getRequiredBean(GameRoundManager.class);
                gameRoundManager.reset();
                log.info("Current player number is only one, the computer {} will join the game!", SIMPLE_COMPUTER);
            }
            GameStart gameStart = startGame();
            // 初始化游戏战场
            gameBattlefield.setStatus(GameStatus.STATING);
            // 上下文加载游戏地图
            gameBattlefield.getGameMap().loadMap(gameStart.getMap());
            gameBattlefield.setGamePlayers(gameContext.getBeansOfType(GamePlayerMetadata.class)
                    .values()
                    .stream()
                    .collect(toMap(GamePlayerMetadata::getPlayerId, gp -> gp)));
            // 游戏开始，各角色管理者完成 Round 0 的初始化操作（这里只有地图上的城寨、基地等角色可以初始化）
            roleKeepers.forEach(gameRoleKeeper -> gameRoleKeeper.init(gameContext));
            // 追加start回放信息
            replayStart(gameStart);
            // 响应客户端
            String gameStartMessage = MessageUtils.format(new GameStartMessage(gameStart));
            gameMessageConsumers.values().forEach(consumer -> consumer.accept(gameStartMessage));
            gameMessageConsumers.clear();
            GameRecorder.INSTANCE.setGameStartTime(System.currentTimeMillis());
            initStartTimer();
        } else {
            log.error("The game only support {} players join!", playerNumber);
            throw new GameException(
                    String.format(Locale.ENGLISH, "The game only support %d players join!", playerNumber));
        }
    }

    private void replayStart(GameStart gameStart) {

    }

    public synchronized void playerReady(GameReady gameReady, Consumer<String> inquireMessageConsumer) {
        int playerId = gameReady.getPlayerId();
        gameContext.getBean(GamePlayerMetadata.class, String.valueOf(playerId))
                .ifPresent(metadata -> metadata.setOnline(true));
        gameMessageConsumers.putIfAbsent(playerId, inquireMessageConsumer);
        GameBattlefield gameBattlefield = gameContext.getRequiredBean(GameBattlefield.class);
        int playerNumber = gameContext.getRequiredBean(GameConfig.class).getPlayer().getNumber();
        if (gameBattlefield.isPlayersOnline(playerNumber) && gameMessageConsumers.size() == playerNumber) {
            gameBattlefield.setStatus(GameStatus.RUNNING);

            initTaskTimer();
            // 导演开始
            for (Map.Entry<Integer, Consumer<String>> entry : gameMessageConsumers.entrySet()) {
                Integer id = entry.getKey();

                entry.getValue().accept(MessageUtils.format(new GameInquireMessage(inquire(1))));

                gameContext.getRequiredBean(GameRoundManager.class).recordTimeStamp(1);
                log.info("Inquire player {} and waiting for actions with round {}!", id, 1);
            }
        } else {
            log.info("The {} online players not all ready with 3 heroes!", playerNumber);
        }
    }

    public synchronized void playerAction(GameActions gameActions, Consumer<String> actionResultMessageConsumer) {
        GameBattlefield gameBattlefield = gameContext.getRequiredBean(GameBattlefield.class);
        int round = gameActions.getRound();
        int playerId = gameActions.getPlayerId();

        if (round == 1) {
            if (!gameActions.getActions()
                    .stream()
                    .map(RoleAction::getAction)
                    .collect(Collectors.toSet())
                    .contains(ActionType.PICK)) {
                log.error("in round 1, must chose heroes!, player{} not chose", playerId);
                return;
            }
            // 第一回合必须选择主车队，各角色管理者完成start操作
            roleKeepers.forEach(gameRoleKeeper -> gameRoleKeeper.start(gameContext, gameActions));
        }

        GamePlayerMetadata playerMetadata = gameBattlefield.getGamePlayers().get(playerId);
        if (playerMetadata == null) {
            log.error("The player {} is not valid!", playerId);
            return;
        }
        if (gameBattlefield.isGameOver()) {
            log.error("----------------over 1111111:{}", MessageUtils.format(gameOverMessage()));
            actionResultMessageConsumer.accept(MessageUtils.format(gameOverMessage()));
            log.info("Inquire player {} game is over at round {}!", playerId, round);
            return;
        }

        // 清理客户端的动作
        clearGameActions(gameActions);

        // 追加，添加玩家的动作到当前回合
        GameRoundManager gameRoundManager = gameContext.getRequiredBean(GameRoundManager.class);
        gameRoundManager.appendActions(gameActions);
        gameRoundManager.recordClientActionInfo(round, playerId);
        gameMessageConsumers.putIfAbsent(playerId, actionResultMessageConsumer);
        int playerNumber = gameContext.getRequiredBean(GameConfig.class).getPlayer().getNumber();
        if (!gameBattlefield.isPlayersOnline(playerNumber)) {
            log.error("The player is not online!");
            return;
        }
        if (gameRoundManager.canAction(playerNumber)) {
            directPlay();
        } else if (log.isDebugEnabled()) {
            gameBattlefield.getGamePlayers()
                    .keySet()
                    .stream()
                    .filter(id -> id != playerId)
                    .findFirst()
                    .ifPresent(
                            anotherId -> log.debug("Waiting for another player {} actions on round {}", anotherId, round));
        }
    }

    private void clearGameActions(GameActions gameActions) {

    }

    public void initInitiateTimer() {
        new Timer().schedule(new TimerTask() {
            @Override
            public void run() {
                try {
                    if (gameContext.getBean(GameBattlefield.class)
                            .map(gb -> gb.getStatus() == GameStatus.IDLE)
                            .orElse(false)) {
                        GameConfig gameConfig = gameContext.getBean(GameConfig.class).orElse(null);
                        if (gameConfig == null) {
                            return;
                        }
                        log.debug("Max Register Timeout: {}", gameConfig.getRuntimeSettings().getMaxRegisterTimeout());
                        log.debug("Register Check: {}",
                                System.currentTimeMillis() - GameRecorder.INSTANCE.getGameInitiateTime());
                        if (System.currentTimeMillis() - GameRecorder.INSTANCE.getGameInitiateTime()
                                > gameConfig.getRuntimeSettings().getMaxRegisterTimeout()) {
                            int playerNumber = gameConfig.getPlayer().getNumber();
                            log.debug("Game Config playerNumber: {}", playerNumber);
                            Collection<GamePlayerMetadata> players = gameContext.getBeansOfType(
                                    GamePlayerMetadata.class).values();
                            log.debug("Register playerNumber: {}", players.size());
                            if (players.size() < playerNumber) {
                                List<Integer> registerPlayers = players.stream()
                                        .map(GamePlayerMetadata::getPlayerId)
                                        .collect(Collectors.toList());
                                gameMessageConsumers.values()
                                        .forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
                                log.warn("only player {} register, game over.", JSONArray.toJSON(registerPlayers));
                                gameOver();
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Initiate Timer Starting : {}" + e.getMessage());
                }
            }
        }, 1000, 10);
    }

    private void initStartTimer() {
        new Timer().schedule(new TimerTask() {
            @Override
            public void run() {
                try {
                    if (gameContext.getRequiredBean(GameBattlefield.class).getStatus() == GameStatus.STATING) {
                        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
                        if (System.currentTimeMillis() - GameRecorder.INSTANCE.getGameStartTime()
                                > gameConfig.getRuntimeSettings().getMaxReadyTimeout()) {
                            log.debug("Max Ready Timeout: {}", gameConfig.getRuntimeSettings().getMaxReadyTimeout());
                            int playerNumber = gameConfig.getPlayer().getNumber();
                            log.debug("Game Config playerNumber: {}", playerNumber);
                            Collection<GamePlayerMetadata> players = gameContext.getBeansOfType(
                                    GamePlayerMetadata.class).values();
                            List<Integer> readyPlayers = players.stream()
                                    .filter(GamePlayerMetadata::isOnline)
                                    .map(GamePlayerMetadata::getPlayerId)
                                    .collect(Collectors.toList());
                            log.debug("Ready playerNumber: {}", readyPlayers.size());
                            if (readyPlayers.size() < 2) {
                                gameMessageConsumers.values()
                                        .forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
                                log.debug("only player {} ready, game over.", JSONArray.toJSON(readyPlayers));
                                gameOver();
                            }
                        }
                    }
                } catch (Exception e) {
                    log.warn("Start Timer Starting : {}", e.getMessage());
                }
            }
        }, 0, 10);
    }

    private void initTaskTimer() {
        new Timer().schedule(new TimerTask() {
            @Override
            public void run() {
                if (gameContext.getRequiredBean(GameBattlefield.class).getStatus() == GameStatus.RUNNING) {
                    GameRoundManager gameRoundManager = gameContext.getRequiredBean(GameRoundManager.class);
                    // 判断当前回合时间是否超时（超过50ms）
                    GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
                    if (gameRoundManager.exceedMaxRoundTime(gameConfig)) {
                        recordTimeout(gameRoundManager);
                        log.debug("round {} exceed max timeout. info : {}", gameRoundManager.getRound(),
                                JSONObject.toJSON(gameRoundManager.getTimeoutRoundCounter()));
                        // 判断是否有客户端超时次数超过10次
                        List<Integer> players = gameRoundManager.reachMaxTimeoutRoundPlayers(gameConfig);
                        if (!players.isEmpty()) {
                            players.forEach(playerId -> gameContext.getBean(GamePlayerMetadata.class, playerId)
                                    .ifPresent(gamePlayerMetadata -> gamePlayerMetadata.setOnline(false)));
                            gameMessageConsumers.values()
                                    .forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
                            log.warn("play {} reach max timeout round, game over.", JSONArray.toJSON(players));
                            gameOver();
                            return;
                        }
                        Executors.newSingleThreadExecutor().submit(() -> directPlay());
                    }
                }
            }
        }, 0, 50);
    }

    private void recordTimeout(GameRoundManager gameRoundManager) {
        GameBattlefield gameBattlefield = gameContext.getRequiredBean(GameBattlefield.class);

        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        PlayerConfig playerConfig = gameConfig.getPlayer();
        int playerNumber = playerConfig.getNumber();
        List<Integer> actionPlayers = gameRoundManager.getClientRoundActionInfos().get(gameRoundManager.getRound());
        Set<Integer> allPlayers = new HashSet<>(gameBattlefield.getGamePlayers().keySet());
        log.debug("recordTimeout. allPlayers: {}, actionPlayers :{}", allPlayers, actionPlayers);
        if (playerNumber == 1) {
            allPlayers.remove(COMPUTER_PLAYER_ID);
        }

        if (actionPlayers != null) {
            actionPlayers.forEach(allPlayers::remove);
        }
        allPlayers.forEach(gameRoundManager::recordTimeout);
    }

    private void directPlay() {
        GameRoundManager gameRoundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = gameRoundManager.getRound();
        if (executedRounds.contains(round)) {
            log.debug("round {} has execute.", round);
            return;
        }
        executedRounds.add(round);

        // 询问角色当前回合的行动计划，客户端已经反馈到RoundManager，对于服务端的NPC需要实现该接口
        // 如果后续有单一模式，玩家的角色持有者也可以在该接口反馈行动
        roleKeepers.stream()
                .map(roleKeeper -> roleKeeper.inquire(gameContext))
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .forEach(gameRoundManager::appendActions);
        // 所有角色行动开始前：buff效果结算，技能实施效果结算
        roleKeepers.forEach(roleKeeper -> roleKeeper.beforeAction(gameContext));
        // 所有角色行动的数据结算：伤害
        roleKeepers.forEach(roleKeeper -> roleKeeper.action(gameContext));
        /*
         * 所有角色行动结束后的数据结算：
         * 1、状态结算
         * 2、状态后处理
         * 3、计时递减：持续施法回合、状态回合
         * 4、荔枝结算：城寨击杀粮草结算
         * .........
         */
        roleKeepers.forEach(roleKeeper -> roleKeeper.afterAction(gameContext));
        // 生成当前回合的replay
        replayRound();
        // 打扫战场
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        battlefield.sweep();

        // TODO 游戏是否结束判定, 如果超过总时间：600秒，则游戏结束
        int maxTime = gameContext.getRequiredBean(GameConfig.class).getRuntimeSettings().getMaxTime();

        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        RuntimeSettings runtimeSettings = gameConfig.getRuntimeSettings();
        int maxGameRound = runtimeSettings.getMaxGameRound();
        if (maxGameRound > 0 && round >= maxGameRound) {
            gameOver();
            log.info("The game will over at the max round {}!", round);
        }

        if (battlefield.isGameOver()) {
            for (Map.Entry<Integer, Consumer<String>> entry : gameMessageConsumers.entrySet()) {
                Integer id = entry.getKey();
                entry.getValue().accept(MessageUtils.format(gameOverMessage()));
                log.error("----------------over 22222:{}", MessageUtils.format(gameOverMessage()));
                log.info("Inquire player {} game is over at round {}!", id, round);
            }
            return;
        }

        // 游戏进入下一回合
        int nextRound = gameRoundManager.nextRound();
        // 询问下个回合行动
        for (Map.Entry<Integer, Consumer<String>> entry : gameMessageConsumers.entrySet()) {
            Integer id = entry.getKey();
            entry.getValue().accept(MessageUtils.format(new GameInquireMessage(inquire(nextRound))));
            gameRoundManager.recordTimeStamp(nextRound);
            log.info("Inquire player {} and waiting for actions with round {}!", id, nextRound);
        }
    }

    private void replayRound() {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        GameRoundManager gameRoundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = gameRoundManager.getRound();
        for (CampType campType : CampType.values()) {
            if (campType == CampType.NEUTRAL) {
                continue;
            }
            // 如果不进行视野调测，则不生成双方阵营的Replay
            if (!gameConfig.isDebugWithViewRange() && campType != CampType.NONE) {
                continue;
            }
            //TODO 生成双方阵营的Replay文件
        }
    }

    public GameOverMessage gameOverMessage() {
        GameOver gameOver = new GameOver();
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        for (Map.Entry<Integer, GamePlayerMetadata> entry : battlefield.getGamePlayers().entrySet()) {
            Integer playerId = entry.getKey();
            GamePlayerMetadata playerMetadata = entry.getValue();
            gameOver.addPlayer(GameOverPlayer.builder()
                    .playerId(playerId)
                    .playerName(playerMetadata.getPlayerName())
                    .online(playerMetadata.isOnline())
                    .totalGold(playerMetadata.getSupplies())
                    .build());
        }
        //TODO 游戏结束消息
        replayFinish(gameOver);
        return new GameOverMessage(gameOver);
    }

    private void replayFinish(GameOver gameOver) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        for (CampType campType : CampType.values()) {
            if (campType == CampType.NEUTRAL) {
                continue;
            }
            // 如果不进行视野调测，则不生成双方阵营的Replay
            if (!gameConfig.isDebugWithViewRange() && campType != CampType.NONE) {
                continue;
            }
            ReplayMachine.INSTANCE.finish(replayFinish -> replayFinish.setPlayers(gameOver.getPlayers()), campType);
        }
    }

    private GameInquire inquire(int round) {
        GameInquire gameInquire = new GameInquire();
        gameInquire.setRound(round);
        gameInquire.setPlayers(generateInquirePlayers());
        //TODO 设置 地图上 关隘，驿站等信息
        gameInquire.setPostStationInquires(generatePostStation());
        return gameInquire;
    }

    // 返回建筑物信息（关隘，驿站等信息）
    private List<PostStationInquire> generatePostStation() {
        return null;
    }

    // 获取玩家信息并返回
    private List<PlayerInquire> generateInquirePlayers() {
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        return null;
    }

    private GameStart startGame() {
        // 加载游戏启动的地图
        MapConfig mapConfig = gameContext.getRequiredBean(GameConfig.class).getMap();
        // "path": "classpath:game-start-map.json"
        GameStartMap gameStartMap = JsonUtils.readObject(mapConfig.getPath(), GameStartMap.class);
        // 获取所有已经注册的玩家ID
        List<Integer> registeredPlayerIdList = gameContext.getBeansOfType(GamePlayerMetadata.class)
                .values()
                .stream()
                .map(GamePlayerMetadata::getPlayerId)
                .collect(Collectors.toList());
        int minId = registeredPlayerIdList.stream()
                .mapToInt(Integer::intValue)
                .min()
                .orElseThrow(() -> new GameException("Not found any player id!"));
        int maxId = registeredPlayerIdList.stream()
                .mapToInt(Integer::intValue)
                .max()
                .orElseThrow(() -> new GameException("Not found any player id!"));
        // 构造游戏开始消息体
        return GameStart.withPlayers(bindCampAndCreateStartPlayer(CampType.RED, redPlayerId, minId),
                bindCampAndCreateStartPlayer(CampType.BLUE, bluePlayerId, maxId)).playOnMap(gameStartMap);
    }

    private GameStartPlayer bindCampAndCreateStartPlayer(CampType campType, int playerId, int defaultPlayerId) {
        GameStartPlayer startPlayer = new GameStartPlayer();
        startPlayer.setCamp(campType.getId());
        startPlayer.setPlayerId(playerId == -1 ? defaultPlayerId : playerId);
        if (defaultPlayerId != playerId) {
            log.error("Please check playerId in start.bat({}) or registration message({}).", playerId, defaultPlayerId);
        }
        // 更新上下文中玩家阵营
        gameContext.getBean(GamePlayerMetadata.class, startPlayer.getPlayerId())
                .ifPresent(metadata -> metadata.setCamp(campType));
        return startPlayer;
    }

    /**
     * 玩家掉线
     *
     * @param playerId 玩家ID
     */
    public synchronized void breakDown(Integer playerId) {
        log.info("The player {} is break down!", playerId);
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> metadata.setOnline(false));
        gameOver();
        gameMessageConsumers.values().forEach(consumer -> consumer.accept(MessageUtils.format(gameOverMessage())));
        gameContext.removeBean(playerId, GamePlayerMetadata.class);
        gameContext.removeBean(COMPUTER_PLAYER_ID, GamePlayerMetadata.class);
        gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().remove(playerId);
        gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().remove(COMPUTER_PLAYER_ID);
        log.info("Game is over at round {}!", gameContext.getRequiredBean(GameRoundManager.class).getRound());
    }

    /**
     * 游戏是否结束
     *
     * @return 结束返回{@code true}，未结束返回{@code false}
     */
    public boolean isGameOver() {
        return gameContext.getBean(GameBattlefield.class).map(GameBattlefield::isGameOver).orElse(false);
    }

    public synchronized void gameOver() {
        if (isGameOver()) {
            return;
        }
        BattleRecorder.outputResultFile(gameContext);
        gameContext.getBean(GameBattlefield.class)
                .ifPresent(gameBattlefield -> gameBattlefield.setStatus(GameStatus.OVER));
    }
}
