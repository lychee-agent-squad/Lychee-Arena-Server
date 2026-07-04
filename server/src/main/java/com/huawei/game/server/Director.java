package com.huawei.game.server;

import com.huawei.game.Game.CampType;
import com.huawei.game.Game.GameBattlefield;
import com.huawei.game.Game.GameContext;
import com.huawei.game.Game.GameContexts;
import com.huawei.game.Game.GameException;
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
import com.huawei.game.Game.FairResolveOrderPolicy;
import com.huawei.game.Game.GenericGameContext;
import com.huawei.game.Game.LycheeBountyState;
import com.huawei.game.Game.LycheeContestState;
import com.huawei.game.Game.LycheeGameRoleKeeper;
import com.huawei.game.Game.LycheeMatchState;
import com.huawei.game.Game.LycheeNodeState;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeRoundEvents;
import com.huawei.game.Game.LycheeScoreDetail;
import com.huawei.game.Game.LycheeScoutMarker;
import com.huawei.game.Game.LycheeTeamState;
import com.huawei.game.Game.LycheeWeatherEvent;
import com.huawei.game.Game.ResolveOrderPolicy;
import com.huawei.game.Game.ResolvePhase;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.client.LocalOpponentClient;
import com.huawei.game.client.LocalOpponentMode;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.GameConfigurer;
import com.huawei.game.config.GameMapLoader;
import com.huawei.game.config.LycheeRuleSet;
import com.huawei.game.config.MatchIdGenerator;
import com.huawei.game.config.MatchOutputPaths;
import com.huawei.game.config.MapConfig;
import com.huawei.game.config.PlayerConfig;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.message.GameInquireMessage;
import com.huawei.game.message.GameOverMessage;
import com.huawei.game.message.GameError;
import com.huawei.game.message.GameErrorMessage;
import com.huawei.game.message.GameStartMessage;
import com.huawei.game.message.Message;
import com.huawei.game.message.inquire.ActionResult;
import com.huawei.game.message.inquire.GameInquire;
import com.huawei.game.message.inquire.PlayerInquire;
import com.huawei.game.message.inquire.ProcessInquire;
import com.huawei.game.model.GameActions;
import com.huawei.game.model.GameReady;
import com.huawei.game.model.GameRegistration;
import com.huawei.game.replay.ReplayMachine;
import com.huawei.game.replay.ReplayPlayer;
import com.huawei.game.utils.BattleRecorder;
import com.huawei.game.utils.MessageUtils;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Timer;
import java.util.TimerTask;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * 负责注册、开局、每 Tick 动作收集、服务端权威结算、状态帧和 replay 输出。
 */
@Slf4j
public class Director {
    /** 常量：单例实例。 */
    public static final Director INSTANCE = new Director();

    /** 常量：对战种子序列。 */
    private static final AtomicLong MATCH_SEED_SEQUENCE = new AtomicLong();

    /** 玩家消息消费者表。 */
    private final Map<Integer, Consumer<String>> gameMessageConsumers = new HashMap<>();

    /** 会影响公平性的玩家顺序策略。 */
    private final ResolveOrderPolicy resolveOrderPolicy = new FairResolveOrderPolicy();

    /** 全局游戏上下文。 */
    @Getter
    private final GameContext gameContext = new GenericGameContext();

    /** 规则执行器列表。 */
    @Getter
    private final List<GameRoleKeeper> roleKeepers = StreamSupport.stream(
                    ServiceLoader.load(GameRoleKeeper.class).spliterator(), false)
            .sorted(Comparator.comparingInt(GameRoleKeeper::getOrder))
            .collect(Collectors.toList());

    /** 已执行回合列表。 */
    private final List<Integer> executedRounds = new ArrayList<>();

    /** 最终结算消息缓存，避免 OVER 后重复请求覆盖结算文件。 */
    private GameOverMessage finalGameOverMessage;

    /** 最终结算消息所属对局 ID。 */
    private String finalGameOverMatchId;

    /** 红方玩家 ID。 */
    private int redPlayerId = -1;

    /** 蓝方玩家 ID。 */
    private int bluePlayerId = -1;

    /** 允许接入的玩家 ID 白名单；为空表示不限制具体玩家 ID。 */
    private List<Integer> joinPlayerIds = Collections.emptyList();

    /** 创建对象实例。 */
    private Director() {
    }

    /** 重置内部运行状态。 */
    public void reset() {
        log.info("荔枝争运战服务端初始化。");
        gameMessageConsumers.clear();
        executedRounds.clear();
        finalGameOverMessage = null;
        finalGameOverMatchId = null;
        gameContext.clear();
        GameContexts.setGameContext(gameContext);

        GameConfig gameConfig = GameConfigurer.bindAndCreate("game", GameConfig.class);
        resolveMatchSeed(gameConfig);
        requireTwoPlayers(gameConfig);
        gameContext.putBean(gameConfig);
        gameContext.putBean("resolveOrderPolicy", resolveOrderPolicy);
        gameContext.putBean(new GameBattlefield());
        gameContext.putBean(new GameRoundManager());
        detectedPresetPlayersCamp(gameConfig.getPlayer());

        ReplayMachine.INSTANCE.reset();
        log.info("等待玩家接入，playerNumber={}", gameConfig.getPlayer().getNumber());
    }

    /** 结算本局对战随机种子。 */
    static long resolveMatchSeed(GameConfig gameConfig) {
        long configuredSeed = gameConfig.getSeed();
        if (configuredSeed != 0L) {
            if (shouldRegenerateSeedHash(gameConfig.getSeedHash())) {
                gameConfig.setSeedHash(seedHash(configuredSeed));
            }
            return configuredSeed;
        }
        long sequence = MATCH_SEED_SEQUENCE.incrementAndGet() & 0xFFFFL;
        long randomBits = ThreadLocalRandom.current().nextLong() & 0x0000FFFFFFFFFFFFL;
        long generatedSeed = (sequence << 48) | randomBits;
        if (generatedSeed == 0L) {
            generatedSeed = MATCH_SEED_SEQUENCE.incrementAndGet();
        }
        gameConfig.setSeed(generatedSeed);
        gameConfig.setSeedHash(seedHash(generatedSeed));
        return generatedSeed;
    }

    /** 计算随机种子摘要。 */
    private static boolean shouldRegenerateSeedHash(String configuredSeedHash) {
        return configuredSeedHash == null
                || configuredSeedHash.trim().isEmpty()
                || "sha256_dev_seed".equals(configuredSeedHash);
    }

    private static String seedHash(long seed) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hashed = digest.digest(Long.toString(seed).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hashed.length * 2);
            for (byte value : hashed) {
                hex.append(String.format("%02x", value & 0xff));
            }
            return "sha256:" + hex;
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available.", ex);
        }
    }

    /** 识别玩家白名单和显式阵营配置。 */
    private void detectedPresetPlayersCamp(PlayerConfig playerConfig) {
        joinPlayerIds = new ArrayList<>();
        if (playerConfig != null && playerConfig.getJoinIds() != null) {
            for (int joinId : playerConfig.getJoinIds()) {
                if (joinId > 0) {
                    joinPlayerIds.add(joinId);
                }
            }
        }
        if (playerConfig == null || playerConfig.getRedPlayerId() <= 0 || playerConfig.getBluePlayerId() <= 0) {
            if (playerConfig != null && (playerConfig.getRedPlayerId() > 0 || playerConfig.getBluePlayerId() > 0)) {
                throw new GameException("redPlayerId and bluePlayerId must be configured together.");
            }
            redPlayerId = -1;
            bluePlayerId = -1;
            log.info("参赛白名单：{}，阵营由 campPolicy 自动分配。", joinPlayerIds);
            return;
        }
        redPlayerId = playerConfig.getRedPlayerId();
        bluePlayerId = playerConfig.getBluePlayerId();
        if (redPlayerId == bluePlayerId) {
            throw new GameException("redPlayerId and bluePlayerId must be different.");
        }
        if (!joinPlayerIds.isEmpty()
                && (!joinPlayerIds.contains(redPlayerId) || !joinPlayerIds.contains(bluePlayerId))) {
            throw new GameException("redPlayerId and bluePlayerId must exist in joinIds whitelist.");
        }
        log.info("参赛白名单：{}，显式阵营：RED={}, BLUE={}", joinPlayerIds, redPlayerId, bluePlayerId);
    }

    /** 注册玩家配置。 */
    public synchronized void registerPlayer(GameRegistration registration, Consumer<String> startMessageConsumer) {
        int playerId = registration.getPlayerId();
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        int playerNumber = gameConfig.getPlayer().getNumber();
        if (!joinPlayerIds.isEmpty() && !joinPlayerIds.contains(playerId)) {
            log.error("玩家 {} 不在预设参赛白名单 {} 中。", playerId, joinPlayerIds);
            sendRegistrationError(playerId, startMessageConsumer, "PLAYER_NOT_ALLOWED",
                    "Player is not allowed for this match.");
            return;
        }

        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        if (battlefield.getStatus() != GameStatus.IDLE) {
            log.error("比赛已开始，不允许玩家 {} 重新注册。", playerId);
            sendRegistrationError(playerId, startMessageConsumer, "MATCH_ALREADY_STARTED",
                    "Match already started.");
            return;
        }
        Map<String, GamePlayerMetadata> registeredPlayers = gameContext.getBeansOfType(GamePlayerMetadata.class);
        if (!registeredPlayers.containsKey(String.valueOf(playerId)) && registeredPlayers.size() >= playerNumber) {
            log.error("注册人数已满，不允许玩家 {} 加入。need={}, current={}", playerId, playerNumber,
                    registeredPlayers.size());
            sendRegistrationError(playerId, startMessageConsumer, "PLAYER_LIMIT_EXCEEDED",
                    "Player limit exceeded.");
            return;
        }

        GamePlayerMetadata metadata = new GamePlayerMetadata(playerId);
        metadata.setPlayerName(trim(registration.getPlayerName(), 16));
        metadata.setVersion(trim(registration.getVersion(), 8));
        gameContext.putBean(playerId, metadata);
        gameMessageConsumers.put(playerId, startMessageConsumer);
        registerLocalOpponentIfNeeded(playerId);
        log.info("玩家注册：playerId={}, name={}, version={}", playerId, metadata.getPlayerName(), metadata.getVersion());

        if (gameContext.getBeansOfType(GamePlayerMetadata.class).size() < playerNumber) {
            log.info("当前注册人数不足，等待剩余玩家。need={}, current={}",
                    playerNumber, gameContext.getBeansOfType(GamePlayerMetadata.class).size());
            return;
        }
        if (gameContext.getBeansOfType(GamePlayerMetadata.class).size() > playerNumber) {
            throw new GameException(String.format(Locale.ENGLISH, "Only support %d players.", playerNumber));
        }
        startMatch();
    }

    private void sendRegistrationError(int playerId, Consumer<String> messageConsumer,
                                       String errorCode, String message) {
        GameError error = GameError.of(errorCode, message);
        error.setPlayerId(playerId);
        sendToPlayer(playerId, messageConsumer, new GameErrorMessage(error), 0);
    }

    /** 校验服务端只允许两名玩家对战。 */
    private void requireTwoPlayers(GameConfig gameConfig) {
        int playerNumber = Optional.ofNullable(gameConfig.getPlayer())
                .map(PlayerConfig::getNumber)
                .orElse(2);
        // 赛制固定为一服一局、红蓝两个真实客户端；这里阻断旧版单人调试/电脑补位配置。
        if (playerNumber != 2) {
            throw new GameException("Lychee arena server supports exactly 2 players per match.");
        }
    }

    /** 启动对战。 */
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
        fillStartStaticConfig(gameStart);
        replayStart(gameStart);
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        log.info("match start prepared, matchId={}, redPlayerId={}, bluePlayerId={}, replay={}, debugReplay={}, data={}",
                gameConfig.getMatchId(), gameStart.getPlayers().get(0).getPlayerId(),
                gameStart.getPlayers().get(1).getPlayerId(), gameConfig.getOutput().getReplayFilePath(),
                gameConfig.getOutput().getDebugReplayFilePath(), gameConfig.getOutput().getDataFilePath());
        ServerAuditLogger.matchStartSummary(gameConfig, gameStart);

        GameStartMessage startMessage = new GameStartMessage(gameStart);
        sendToPlayersInResolveOrder(startMessage, 0);
        gameMessageConsumers.clear();
        GameRecorder.INSTANCE.setGameStartTime(System.currentTimeMillis());
        initStartTimer();
        log.info("比赛已开始，地图和初始状态已下发。");
    }

    /** 写入开局回放数据。 */
    private void replayStart(GameStart gameStart) {
        ReplayMachine.INSTANCE.start(replayStart -> {
            GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
            replayStart.setMatchId(gameConfig.getMatchId());
            replayStart.setRulesVersion(gameConfig.getRulesVersion());
            replayStart.setSeed(gameConfig.getSeed());
            replayStart.setMap(gameStart.getMap());
            // Reply v2 把地图渲染契约拆到顶层，前端可以不解析内部 map 也能初始化场景。
            replayStart.setMapId(resolveReplayMapId(gameConfig, gameStart.getMap()));
            replayStart.setMapConfigFile(resolveMapConfigFile(gameConfig, gameStart.getMap()));
            replayStart.setNodes(gameStart.getNodes());
            replayStart.setEdges(gameStart.getEdges());
            replayStart.setRoutePaths(gameStart.getRoutePaths());
            replayStart.setResources(gameStart.getResources());
            replayStart.setTaskTemplates(gameStart.getTaskTemplates());
            replayStart.setPlayers(LycheeGameRoleKeeper.toReplayPlayers(gameContext));
            gameContext.getBean(LycheeMatchState.class)
                    .ifPresent(matchState -> {
                        replayStart.setWeatherEvents(matchState.getWeatherEvents());
                        replayStart.setWeatherSchedule(matchState.getWeatherEvents());
                    });
            Optional.ofNullable(gameConfig.getRuntimeSettings())
                    .map(RuntimeSettings::getMaxTime)
                    .ifPresent(replayStart::setDurationRound);
        }, CampType.NONE);
        replayDebugStart(gameStart);
    }

    private void replayDebugStart(GameStart gameStart) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        ReplayMachine.INSTANCE.debug(frame -> {
            frame.put("type", "debug_start");
            frame.put("matchId", gameConfig.getMatchId());
            frame.putAll(debugRuntimeMetadata(gameConfig, null));
            frame.put("rulesVersion", gameConfig.getRulesVersion());
            frame.put("mapId", resolveReplayMapId(gameConfig, gameStart.getMap()));
            frame.put("mapConfigFile", resolveMapConfigFile(gameConfig, gameStart.getMap()));
            frame.put("players", LycheeGameRoleKeeper.toReplayPlayers(gameContext));
            Map<String, Object> outputs = new LinkedHashMap<>();
            outputs.put("replay", firstNonBlank(gameConfig.getOutput().getReplayFilePath(),
                    ReplayMachine.INSTANCE.getReplayFilePath()));
            outputs.put("debugReplay", firstNonBlank(gameConfig.getOutput().getDebugReplayFilePath(),
                    ReplayMachine.INSTANCE.getDebugReplayFilePath()));
            outputs.put("clientDebugSummary", gameConfig.getOutput().getClientDebugSummaryFilePath());
            outputs.put("data", gameConfig.getOutput().getDataFilePath());
            frame.put("outputs", outputs);
        });
        writeClientDebugSummaryStart(gameStart);
    }

    private void writeClientDebugSummaryStart(GameStart gameStart) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("type", "summary_start");
        record.put("matchId", gameConfig.getMatchId());
        record.putAll(clientDebugSummaryStartMetadata(gameConfig));
        record.put("rulesVersion", gameConfig.getRulesVersion());
        record.put("mapId", resolveReplayMapId(gameConfig, gameStart.getMap()));
        record.put("mapConfigFile", resolveMapConfigFile(gameConfig, gameStart.getMap()));
        record.put("players", LycheeGameRoleKeeper.toReplayPlayers(gameContext));
        Map<String, Object> outputs = new LinkedHashMap<>();
        outputs.put("replay", firstNonBlank(gameConfig.getOutput().getReplayFilePath(),
                ReplayMachine.INSTANCE.getReplayFilePath()));
        outputs.put("clientDebugSummary", clientDebugSummaryPath(gameConfig));
        outputs.put("data", gameConfig.getOutput().getDataFilePath());
        record.put("outputs", outputs);
        ClientDebugSummaryWriter.append(clientDebugSummaryPath(gameConfig), record);
    }

    /** 结算回放地图ID。 */
    /** 补齐 start 中客户端可提前使用的静态规则数据。 */
    private void fillStartStaticConfig(GameStart gameStart) {
        LycheeRuleSet ruleSet = LycheeGameRoleKeeper.ruleSet(gameContext);
        gameStart.getResources().clear();
        gameStart.getResources().addAll(ruleSet.getResources());
        gameStart.getTaskTemplates().clear();
        gameStart.getTaskTemplates().addAll(ruleSet.getTasks().getTemplates());
    }

    private Object resolveReplayMapId(GameConfig gameConfig, GameStartMap map) {
        if (map != null && map.getMapId() != null && !map.getMapId().trim().isEmpty()) {
            return map.getMapId();
        }
        return gameConfig.getMap() == null ? 0 : gameConfig.getMap().getMapId();
    }

    /** 结算地图配置文件名。 */
    private String resolveMapConfigFile(GameConfig gameConfig, GameStartMap map) {
        if (map != null && map.getMapConfigFile() != null && !map.getMapConfigFile().trim().isEmpty()) {
            return map.getMapConfigFile();
        }
        String path = gameConfig.getMap() == null ? "" : gameConfig.getMap().getPath();
        String normalized = path == null ? "" : path;
        int slashIndex = normalized.lastIndexOf('/');
        if (slashIndex >= 0) {
            normalized = normalized.substring(slashIndex + 1);
        }
        if (normalized.startsWith("classpath:")) {
            normalized = normalized.substring("classpath:".length());
        }
        int queryIndex = normalized.indexOf('?');
        return queryIndex >= 0 ? normalized.substring(0, queryIndex) : normalized;
    }

    /** 处理玩家准备消息并下发询问信息。 */
    public synchronized void playerReady(GameReady gameReady, Consumer<String> inquireMessageConsumer) {
        int playerId = gameReady.getPlayerId();
        log.info("player ready received, playerId={}", playerId);
        String validationError = validateReadyPackage(gameReady);
        if (validationError != null) {
            log.warn("ready rejected, matchId={}, playerId={}, round={}, errorCode={}",
                    gameContext.getRequiredBean(GameConfig.class).getMatchId(), playerId,
                    gameReady.getRound(), validationError);
            sendToPlayer(playerId, inquireMessageConsumer, new GameErrorMessage(readyError(gameReady, validationError)),
                    gameReady.getRound());
            return;
        }
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> metadata.setOnline(true));
        gameContext.getBean(LycheeTeamState.class, playerId).ifPresent(state -> state.setOnline(true));
        gameMessageConsumers.putIfAbsent(playerId, inquireMessageConsumer);
        readyLocalOpponentIfNeeded(playerId);

        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        int playerNumber = gameConfig.getPlayer().getNumber();
        if (!battlefield.isPlayersOnline(playerNumber) || gameMessageConsumers.size() < playerNumber) {
            log.info("等待所有玩家 ready，need={}, current={}", playerNumber, gameMessageConsumers.size());
            return;
        }

        battlefield.setStatus(GameStatus.RUNNING);
        initTaskTimer();
        log.info("all players ready, match running, matchId={}", gameConfig.getMatchId());
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        roundManager.recordTimeStamp(1);
        playerIdsInResolveOrder(gameMessageConsumers.keySet(), 1).forEach(id -> {
            sendToPlayer(id, gameMessageConsumers.get(id), new GameInquireMessage(inquire(1, id)), 1);
            log.debug("下发第 1 回合询问帧，playerId={}", id);
        });
    }

    /** 处理玩家动作逻辑。 */
    public synchronized void playerAction(GameActions gameActions, Consumer<String> actionResultMessageConsumer) {
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        int playerId = gameActions.getPlayerId();
        if (!battlefield.getGamePlayers().containsKey(playerId)) {
            log.error("非法玩家动作：playerId={}", playerId);
            return;
        }
        if (battlefield.isGameOver()) {
            sendToPlayer(playerId, actionResultMessageConsumer, gameOverMessage(), currentRoundOrZero());
            return;
        }

        clearGameActions(gameActions);
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        String validationError = validateActionPackage(gameActions, roundManager);
        if (validationError != null) {
            log.warn("action rejected, matchId={}, playerId={}, round={}, errorCode={}, actionCount={}",
                    gameContext.getRequiredBean(GameConfig.class).getMatchId(), gameActions.getPlayerId(),
                    gameActions.getRound(), validationError, gameActions.getActions().size());
            ServerAuditLogger.actionRejected(gameContext.getRequiredBean(GameConfig.class).getMatchId(),
                    gameActions, validationError);
            sendToPlayer(playerId, actionResultMessageConsumer,
                    new GameErrorMessage(actionError(gameActions, validationError)), gameActions.getRound());
            return;
        }
        roundManager.appendActions(gameActions);
        gameMessageConsumers.putIfAbsent(playerId, actionResultMessageConsumer);
        appendLocalOpponentActionIfNeeded(roundManager, playerId);
        log.debug("action accepted, matchId={}, playerId={}, round={}, actionCount={}",
                gameContext.getRequiredBean(GameConfig.class).getMatchId(), playerId,
                gameActions.getRound(), gameActions.getActions().size());
        ServerAuditLogger.actionAccepted(gameContext.getRequiredBean(GameConfig.class).getMatchId(), gameActions);
        tryResolveRound(false);
    }

    private void registerLocalOpponentIfNeeded(int realPlayerId) {
        LocalOpponentClient.INSTANCE.registerIfNeeded(gameContext, gameMessageConsumers, realPlayerId);
    }

    private void readyLocalOpponentIfNeeded(int realPlayerId) {
        LocalOpponentClient.INSTANCE.readyIfNeeded(gameContext, gameMessageConsumers, realPlayerId);
    }

    private void appendLocalOpponentActionIfNeeded(GameRoundManager roundManager, int realPlayerId) {
        LocalOpponentClient.INSTANCE.appendActionIfNeeded(gameContext, roundManager, realPlayerId);
    }

    /** 校验客户端 action 包头。 */
    private String validateActionPackage(GameActions gameActions, GameRoundManager roundManager) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        if (gameActions.getMatchId() == null || gameActions.getMatchId().trim().isEmpty()
                || !Objects.equals(gameActions.getMatchId(), gameConfig.getMatchId())) {
            return "MATCH_ID_MISMATCH";
        }
        if (gameActions.getRound() != roundManager.getRound()) {
            return "ACTION_TOO_LATE";
        }
        if (roundManager.hasActions(gameActions.getRound(), gameActions.getPlayerId())) {
            return "DUPLICATE_ACTION";
        }
        return null;
    }

    /** 构造 action 包错误响应。 */
    private GameError actionError(GameActions gameActions, String errorCode) {
        GameError error = GameError.of(errorCode, "ACTION_REJECTED");
        error.setRound(gameActions.getRound());
        error.setPlayerId(gameActions.getPlayerId());
        return error;
    }

    /** 清理非法或过期的玩家动作。 */
    private void clearGameActions(GameActions gameActions) {
        if (gameActions.getActions() == null) {
            gameActions.setActions(new ArrayList<>());
        }
    }

    /** 初始化注册超时定时器。 */
    public void initInitiateTimer() {
        new Timer("lychee-register-timeout", true).schedule(new TimerTask() {
            /** 运行内部任务。 */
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
                                broadcastToPlayers(gameOverMessage(), currentRoundOrZero());
                                gameOver();
                            }
                        });
            }
        }, 1000, 1000);
    }

    /** 初始化准备超时定时器。 */
    private void initStartTimer() {
        new Timer("lychee-ready-timeout", true).schedule(new TimerTask() {
            /** 运行内部任务。 */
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
                broadcastToPlayers(gameOverMessage(), currentRoundOrZero());
                gameOver();
            }
        }, 1000, 1000);
    }

    /** 初始化回合推进定时器。 */
    private void initTaskTimer() {
        new Timer("lychee-round-timeout", true).schedule(new TimerTask() {
            /** 运行内部任务。 */
            @Override
            public void run() {
                GameBattlefield battlefield = gameContext.getBean(GameBattlefield.class).orElse(null);
                if (battlefield == null || battlefield.getStatus() != GameStatus.RUNNING) {
                    return;
                }
                tryResolveRound(true);
            }
        }, 1000, 200);
    }

    /** 尝试推进当前回合：全员提交时提前结算，超时时补 WAIT 后结算。 */
    private synchronized void tryResolveRound(boolean timeout) {
        GameBattlefield battlefield = gameContext.getBean(GameBattlefield.class).orElse(null);
        if (battlefield == null || battlefield.getStatus() != GameStatus.RUNNING) {
            return;
        }
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        if (timeout) {
            if (!roundManager.exceedMaxRoundTime(gameConfig)) {
                return;
            }
            appendWaitActionsForMissingPlayers(roundManager);
            directPlay();
            return;
        }
        RuntimeSettings runtimeSettings = gameConfig.getRuntimeSettings();
        if (runtimeSettings == null || !runtimeSettings.isResolveWhenAllActionsSubmitted()) {
            return;
        }
        if (!roundManager.canAction(gameConfig.getPlayer().getNumber())) {
            return;
        }
        directPlay();
    }

    /** 为缺失动作的玩家补充等待动作。 */
    private void appendWaitActionsForMissingPlayers(GameRoundManager roundManager) {
        int round = roundManager.getRound();
        Map<Integer, GameActions> currentActions = roundManager.getCurrentRoundActions();
        List<Integer> playerIds = resolveOrderPolicy.playerIdsInResolveOrder(gameContext,
                gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().keySet(),
                ResolvePhase.MISSING_ACTION_FILL, round);
        for (Integer playerId : playerIds) {
            if (currentActions.containsKey(playerId)) {
                continue;
            }
            GameActions wait = new GameActions();
            wait.setRound(round);
            wait.setPlayerId(playerId);
            wait.setServerGeneratedMissingAction(true);
            wait.getActions().add(RoleAction.builder().action(ActionType.WAIT).build());
            roundManager.appendActions(wait);
            log.info("玩家本回合未提交动作，按 WAIT 处理。round={}, playerId={}", round, playerId);
            ServerAuditLogger.missingActionFilled(gameContext.getRequiredBean(GameConfig.class).getMatchId(),
                    round, playerId, wait);
        }
    }

    /** 在无玩家调试模式下直接推进对战。 */
    private synchronized void directPlay() {
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = roundManager.getRound();
        if (executedRounds.contains(round)) {
            return;
        }
        executedRounds.add(round);
        log.debug("round resolve start, matchId={}, round={}, submittedPlayers={}",
                gameContext.getRequiredBean(GameConfig.class).getMatchId(), round,
                roundManager.getCurrentRoundActions().keySet());
        ServerAuditLogger.roundResolveStart(gameContext.getRequiredBean(GameConfig.class).getMatchId(), round,
                roundManager.getCurrentRoundActions());

        roleKeepers.forEach(roleKeeper -> roleKeeper.beforeAction(gameContext));
        roleKeepers.forEach(roleKeeper -> roleKeeper.action(gameContext));
        roleKeepers.forEach(roleKeeper -> roleKeeper.afterAction(gameContext));
        replayRound();
        log.debug("round resolve finished, matchId={}, round={}",
                gameContext.getRequiredBean(GameConfig.class).getMatchId(), round);
        String matchId = gameContext.getRequiredBean(GameConfig.class).getMatchId();
        List<LycheeReplayEvent> roundEvents = gameContext.getBean(LycheeRoundEvents.class)
                .map(LycheeRoundEvents::getEvents)
                .orElse(Collections.emptyList());
        ServerAuditLogger.roundResolveEnd(matchId, round, roundEvents);
        ServerAuditLogger.actionEffectSummary(matchId, round, roundManager.getCurrentRoundActions(), roundEvents);
        ServerAuditLogger.importantEventSummary(matchId, round, roundEvents, currentTeamStates());

        RuntimeSettings runtimeSettings = gameContext.getRequiredBean(GameConfig.class).getRuntimeSettings();
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        if (allTeamsDelivered()) {
            GameOverMessage overMessage = gameOverMessage();
            broadcastToPlayers(overMessage, round);
            battlefield.setStatus(GameStatus.OVER);
            log.info("红蓝双方均已交付，比赛结束。round={}", round);
            return;
        }
        if (hasRetiredTeam()) {
            gameOver();
            log.info("存在退赛队伍，比赛结束。round={}", round);
        }
        if (runtimeSettings.getMaxGameRound() > 0 && round >= runtimeSettings.getMaxGameRound()) {
            gameOver();
            log.info("达到最大回合，比赛结束。round={}", round);
        }

        if (battlefield.isGameOver()) {
            GameOverMessage overMessage = gameOverMessage();
            broadcastToPlayers(overMessage, round);
            return;
        }

        int nextRound = roundManager.nextRound();
        roundManager.recordTimeStamp(nextRound);
        playerIdsInResolveOrder(gameMessageConsumers.keySet(), nextRound).forEach(id -> {
            sendToPlayer(id, gameMessageConsumers.get(id), new GameInquireMessage(inquire(nextRound, id)), nextRound);
            log.debug("下发询问帧，playerId={}, round={}", id, nextRound);
        });
    }

    /** 校验 ready 包头，确保客户端确认的是当前比赛。 */
    private String validateReadyPackage(GameReady gameReady) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        if (gameReady.getMatchId() == null || gameReady.getMatchId().trim().isEmpty()
                || !Objects.equals(gameReady.getMatchId(), gameConfig.getMatchId())) {
            return "MATCH_ID_MISMATCH";
        }
        if (gameReady.getRound() != 1) {
            return "ACTION_TOO_LATE";
        }
        return null;
    }

    /** 构造 ready 包错误响应。 */
    private GameError readyError(GameReady gameReady, String errorCode) {
        GameError error = GameError.of(errorCode, "READY_REJECTED");
        error.setRound(gameReady.getRound());
        error.setPlayerId(gameReady.getPlayerId());
        return error;
    }

    /** 判断本回合是否已有队伍进入退赛状态。 */
    private boolean hasRetiredTeam() {
        return gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .anyMatch(LycheeTeamState::isRetired);
    }

    /** 判断双方是否已经全部完成交付。 */
    private List<LycheeTeamState> currentTeamStates() {
        return gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .sorted(Comparator.comparingInt(LycheeTeamState::getPlayerId))
                .collect(Collectors.toList());
    }

    private boolean allTeamsDelivered() {
        List<LycheeTeamState> states = new ArrayList<>(gameContext.getBeansOfType(LycheeTeamState.class).values());
        return !states.isEmpty() && states.stream().allMatch(LycheeTeamState::isDelivered);
    }

    /** 写入当前回合回放数据。 */
    private void replayRound() {
        int round = gameContext.getRequiredBean(GameRoundManager.class).getRound();
        List<LycheeReplayEvent> events = gameContext.getBean(LycheeRoundEvents.class)
                .map(LycheeRoundEvents::getEvents)
                .orElse(Collections.emptyList());
        ReplayMachine.INSTANCE.round(replayRound -> {
            replayRound.setRound(round);
            replayRound.setTick(round - 1);
            replayRound.setPhase(phase(round));
            replayRound.setMessages(events);
            replayRound.setPlayers(LycheeGameRoleKeeper.toReplayPlayers(gameContext));
            gameContext.getBean(LycheeMatchState.class).ifPresent(matchState -> {
                replayRound.setNodes(generateNodeView(matchState, null, round));
                replayRound.setWeather(generateWeather(round));
                replayRound.setTasks(new ArrayList<>(matchState.getTasks()));
                replayRound.setBounties(new ArrayList<>(matchState.getBounties()));
                replayRound.setContests(matchState.getActiveContests()
                        .stream()
                        .filter(contest -> !contest.isResolved())
                        .collect(Collectors.toList()));
            });
            for (ReplayPlayer player : replayRound.getPlayers()) {
                replayRound.getScores().put(player.getTeamId(), player.getTotalScore());
            }
        }, CampType.NONE);
        replayDebugRound(round, events);
    }

    /** 写入调试回合回放数据。 */
    private void replayDebugRound(int round, List<LycheeReplayEvent> events) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        List<GameActions> actions = roundManager.getCurrentRoundActions()
                .values()
                .stream()
                .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                .collect(Collectors.toList());
        ReplayMachine.INSTANCE.debug(frame -> {
            frame.put("type", "debug_round");
            frame.put("matchId", gameConfig.getMatchId());
            frame.putAll(debugRuntimeMetadata(gameConfig, null));
            frame.put("round", round);
            frame.put("tick", round - 1);
            frame.put("phase", phase(round));
            // debug_replay 是裁判审计文件，可以记录原始提交动作；公开 replay.txt 不写这些输入。
            frame.put("actions", actions);
            frame.put("events", events);
            frame.put("players", generateInquirePlayers());
            gameContext.getBean(LycheeMatchState.class).ifPresent(matchState -> {
                frame.put("nodes", generateNodeView(matchState, null, round));
                frame.put("tasks", matchState.getTasks());
                frame.put("bounties", matchState.getBounties());
                frame.put("contests", matchState.getActiveContests());
            });
            frame.put("weather", generateWeather(round));
            frame.put("scorePreview", generateScorePreview());
            frame.put("actionResults", generateActionResults(round));
        });
        writeClientDebugSummaryRound(gameConfig, round, events, actions);
    }

    /** 生成对战结算消息。 */
    public synchronized GameOverMessage gameOverMessage() {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        if (finalGameOverMessage != null && Objects.equals(finalGameOverMatchId, gameConfig.getMatchId())) {
            return finalGameOverMessage;
        }
        int overRound = gameContext.getRequiredBean(GameRoundManager.class).getRound();
        GameOver gameOver = new GameOver();
        gameOver.setMatchId(gameConfig.getMatchId());
        gameOver.setOverRound(overRound);
        Map<Integer, LycheeTeamState> stateMap = gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .collect(Collectors.toMap(LycheeTeamState::getPlayerId, state -> state));
        for (GamePlayerMetadata metadata : gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().values()) {
            LycheeTeamState state = stateMap.get(metadata.getPlayerId());
            if (state != null && !state.isDelivered()) {
                applyUnfinishedScore(state);
            }
            gameOver.addPlayer(GameOverPlayer.builder()
                    .playerId(metadata.getPlayerId())
                    .playerName(metadata.getPlayerName())
                    .online(metadata.isOnline())
                    .camp(state == null ? metadata.getCamp().getId() : state.getCamp().getId())
                    .delivered(state != null && state.isDelivered())
                    .retired(state != null && state.isRetired())
                    .deliverRound(state == null ? 0 : state.getDeliverRound())
                    .freshness(state == null ? 0.0D : state.getFreshness())
                    .goodFruit(state == null ? 0 : state.getGoodFruit())
                    .badFruit(state == null ? 0 : state.getBadFruit())
                    .taskScore(state == null ? 0 : state.getTaskScore())
                    .bountyScore(state == null ? 0 : state.getBountyScore())
                    .mainRoute(state == null ? "" : LycheeGameRoleKeeper.mainRoute(state))
                    .roadRounds(state == null ? 0 : LycheeGameRoleKeeper.routeRound(state, "ROAD"))
                    .waterRounds(state == null ? 0 : LycheeGameRoleKeeper.routeRound(state, "WATER"))
                    .mountainRounds(state == null ? 0 : LycheeGameRoleKeeper.routeRound(state, "MOUNTAIN"))
                    .branchRounds(state == null ? 0 : LycheeGameRoleKeeper.routeRound(state, "BRANCH"))
                    .routeSwitchCount(state == null ? 0 : state.getRouteSwitchCount())
                    .routeTaskScore(state == null ? "" : LycheeGameRoleKeeper.routeStatsText(state.getRouteTaskScore()))
                    .routeResourceCount(state == null ? "" : LycheeGameRoleKeeper.routeStatsText(state.getRouteResourceCount()))
                    .totalScore(state == null ? 0 : state.getTotalScore())
                    .penaltyScore(state == null ? 0 : state.getPenaltyScore())
                    .totalGold(state == null ? 0 : state.getTotalScore())
                    .scoreDetail(state == null ? null : state.getScoreDetail())
                    .build());
        }
        applyGameOverResult(gameOver);
        log.info("game over calculated, matchId={}, overRound={}, winnerPlayerId={}, players={}",
                gameOver.getMatchId(), gameOver.getOverRound(), gameOver.getWinnerPlayerId(),
                gameOver.getPlayers().stream()
                        .map(player -> "playerId=" + player.getPlayerId()
                                + ",totalScore=" + player.getTotalScore())
                        .collect(Collectors.joining("; ", "[", "]")));
        ServerAuditLogger.matchResultSummary(gameOver);
        BattleRecorder.outputResultFile(gameContext, gameOver);
        replayFinish(gameOver);
        finalGameOverMessage = new GameOverMessage(gameOver);
        finalGameOverMatchId = gameOver.getMatchId();
        return finalGameOverMessage;
    }

    /** 按退赛优先、普通比分其次的顺序确定结束类型和胜方。 */
    private void applyGameOverResult(GameOver gameOver) {
        long retiredCount = gameOver.getPlayers()
                .stream()
                .filter(GameOverPlayer::isRetired)
                .count();
        if (retiredCount > 0 && retiredCount == gameOver.getPlayers().size()) {
            gameOver.setResultType("INVALID");
            gameOver.setOverReason("BOTH_RETIRED");
            gameOver.setWinnerPlayerId(null);
            return;
        }
        if (retiredCount == 1) {
            gameOver.setResultType("FORFEIT");
            gameOver.setOverReason("SINGLE_RETIRED");
            gameOver.getPlayers()
                    .stream()
                    .filter(player -> !player.isRetired())
                    .findFirst()
                    .ifPresent(player -> gameOver.setWinnerPlayerId(player.getPlayerId()));
            return;
        }
        int topScore = gameOver.getPlayers()
                .stream()
                .mapToInt(GameOverPlayer::getTotalScore)
                .max()
                .orElse(0);
        long topCount = gameOver.getPlayers()
                .stream()
                .filter(player -> player.getTotalScore() == topScore)
                .count();
        if (topCount > 1) {
            gameOver.setResultType("DRAW");
            gameOver.setOverReason("SCORE_TIE");
            gameOver.setWinnerPlayerId(null);
            return;
        }
        gameOver.setResultType("NORMAL");
        gameOver.setOverReason(allPlayersDelivered(gameOver) ? "ALL_DELIVERED" : "TIME_LIMIT");
        gameOver.getPlayers()
                .stream()
                .filter(player -> player.getTotalScore() == topScore)
                .findFirst()
                .ifPresent(player -> gameOver.setWinnerPlayerId(player.getPlayerId()));
    }

    /** 应用未完成分数。 */
    private boolean allPlayersDelivered(GameOver gameOver) {
        return !gameOver.getPlayers().isEmpty()
                && gameOver.getPlayers().stream().allMatch(GameOverPlayer::isDelivered);
    }

    private void applyUnfinishedScore(LycheeTeamState state) {
        LycheeRuleSet.ScoringRules scoring = LycheeGameRoleKeeper.ruleSet(gameContext).getScoring();
        int taskScore = Math.min(Math.max(0, scoring.getUnfinishedTaskScoreCap()),
                Math.max(0, state.getTaskScore()));
        int bountyScore = Math.min(Math.max(0, scoring.getUnfinishedBountyScoreCap()),
                Math.max(0, state.getBountyScore()));
        LycheeScoreDetail scoreDetail = new LycheeScoreDetail();
        // 未交付时，交付、果量、鲜度、用时分全部归零，只保留封顶后的任务分和罚分。
        scoreDetail.setTasks(taskScore);
        scoreDetail.setBounty(bountyScore);
        scoreDetail.setPenalty(state.getPenaltyScore());
        scoreDetail.setTotal(Math.max(0, scoreDetail.getTasks() + scoreDetail.getBounty() - scoreDetail.getPenalty()));
        state.setScoreDetail(scoreDetail);
        state.setTotalScore(scoreDetail.getTotal());
    }

    /** 写入结算回放数据。 */
    private void replayFinish(GameOver gameOver) {
        ReplayMachine.INSTANCE.finish(replayFinish -> {
            replayFinish.setMatchId(gameOver.getMatchId());
            replayFinish.setOverRound(gameOver.getOverRound());
            replayFinish.setResultType(gameOver.getResultType());
            replayFinish.setOverReason(gameOver.getOverReason());
            replayFinish.setPlayers(gameOver.getPlayers());
            replayFinish.setWinnerPlayerId(gameOver.getWinnerPlayerId());
        }, CampType.NONE);
        replayDebugFinish(gameOver);
        writeClientDebugSummaryFinish(gameOver);
    }

    /** 写入服务端私有结算调试帧，方便直接从 debug_replay.txt 末尾定位最终结果。 */
    private void replayDebugFinish(GameOver gameOver) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        ReplayMachine.INSTANCE.debug(frame -> {
            frame.put("type", "debug_over");
            frame.put("matchId", gameOver.getMatchId());
            frame.putAll(debugRuntimeMetadata(gameConfig, null));
            frame.put("overRound", gameOver.getOverRound());
            frame.put("resultType", gameOver.getResultType());
            frame.put("overReason", gameOver.getOverReason());
            frame.put("winnerPlayerId", gameOver.getWinnerPlayerId());
            frame.put("players", gameOver.getPlayers());
        });
    }

    /** 处理询问逻辑。 */
    private GameInquire inquire(int round) {
        return inquire(round, null);
    }

    /** 处理询问逻辑。 */
    private GameInquire inquire(int round, Integer viewerPlayerId) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        LycheeMatchState matchState = gameContext.getBean(LycheeMatchState.class)
                .orElseGet(() -> staticMatchState(map));
        GameInquire gameInquire = new GameInquire();
        gameInquire.setMatchId(gameConfig.getMatchId());
        gameInquire.setRulesVersion(gameConfig.getRulesVersion());
        gameInquire.setRound(round);
        gameInquire.setTick(Math.max(0, round - 1));
        gameInquire.setPhase(phase(round));
        gameInquire.setPlayers(generateInquirePlayers());
        gameInquire.setNodes(generateNodeView(matchState, viewerPlayerId, round));
        gameInquire.setEdges(map.getEdges());
        gameInquire.setWeather(generateWeather(round));
        gameInquire.setTasks(matchState.getTasks());
        gameInquire.setBounties(generateBountyView(matchState));
        gameInquire.setContests(generateContestView(matchState, round));
        gameInquire.setEvents(gameContext.getBean(LycheeRoundEvents.class)
                .map(events -> generateEventView(events.getEvents()))
                .orElse(Collections.emptyList()));
        gameInquire.setActionResults(generateActionResults(round));
        gameInquire.setScorePreview(generateScorePreview());
        gameInquire.setDebug(generateClientDebugView(gameConfig, matchState, gameInquire, viewerPlayerId));
        return gameInquire;
    }

    /** 生成玩家可见的站点视图。 */
    /** 生成窗口争夺视图，包含进行中的窗口和处于平局冷却的对象。 */
    private List<Object> generateContestView(LycheeMatchState matchState, int round) {
        List<Object> contests = new ArrayList<>();
        contests.addAll(matchState.getActiveContests()
                .stream()
                .filter(contest -> !contest.isResolved())
                .collect(Collectors.toList()));
        matchState.getWindowDrawSuppressUntilRound().entrySet()
                .stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() > round)
                .map(entry -> suppressedContestView(entry.getKey(), entry.getValue(), round))
                .filter(Objects::nonNull)
                .forEach(contests::add);
        return contests;
    }

    /** 将平局冷却键转换为协议层 SUPPRESSED 窗口对象。 */
    private Map<String, Object> suppressedContestView(String suppressKey, int untilRound, int round) {
        String[] parts = suppressKey == null ? new String[0] : suppressKey.split(":", -1);
        if (parts.length < 4) {
            return null;
        }
        String contestType = parts[0];
        String targetNodeId = emptyToNull(parts[1]);
        String resourceType = emptyToNull(parts[2]);
        String taskId = emptyToNull(parts[3]);
        String objectKey = suppressedObjectKey(contestType, targetNodeId, resourceType, taskId);
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("contestId", "SUPPRESSED:" + objectKey);
        view.put("contestType", contestType);
        view.put("status", "SUPPRESSED");
        view.put("targetNodeId", targetNodeId);
        view.put("resourceType", resourceType);
        view.put("taskId", taskId);
        view.put("objectKey", objectKey);
        view.put("suppressUntilRound", untilRound);
        view.put("remainRound", Math.max(0, untilRound - round));
        view.put("redPlayerId", playerIdFromSuppressKey(parts, "RED"));
        view.put("bluePlayerId", playerIdFromSuppressKey(parts, "BLUE"));
        return view;
    }

    private String suppressedObjectKey(String contestType, String targetNodeId, String resourceType, String taskId) {
        if ("TASK".equals(contestType)) {
            return "TASK:" + String.valueOf(taskId);
        }
        if ("RESOURCE".equals(contestType)) {
            return "RESOURCE:" + String.valueOf(targetNodeId) + ":" + String.valueOf(resourceType);
        }
        return String.valueOf(contestType) + ":" + String.valueOf(targetNodeId);
    }

    private Integer playerIdFromSuppressKey(String[] parts, String teamId) {
        String prefix = teamId + "=";
        for (String part : parts) {
            if (part != null && part.startsWith(prefix)) {
                try {
                    return Integer.parseInt(part.substring(prefix.length()));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private String emptyToNull(String value) {
        return value == null || value.trim().isEmpty() || "null".equals(value) ? null : value;
    }

    private Map<String, Object> generateClientDebugView(GameConfig gameConfig, LycheeMatchState matchState,
                                                         GameInquire gameInquire, Integer viewerPlayerId) {
        Map<String, Object> debug = new LinkedHashMap<>();
        ServerStartupMode startupMode = startupMode(gameConfig);
        DebugVisibilityLevel visibility = debugVisibilityLevel(gameConfig);
        if (!startupMode.clientDebug() && !visibility.enabled()) {
            return debug;
        }
        debug.putAll(debugRuntimeMetadata(gameConfig, viewerPlayerId));
        debug.put("round", gameInquire.getRound());
        debug.put("tick", gameInquire.getTick());
        debug.put("phase", gameInquire.getPhase());
        debug.put("players", debugPlayerSummaries());
        if (visibility.full()) {
            debug.put("nodes", generateNodeView(matchState, null, gameInquire.getRound()));
            debug.put("actions", currentRoundActionList());
            debug.put("events", gameContext.getBean(LycheeRoundEvents.class)
                    .map(LycheeRoundEvents::getEvents)
                    .orElse(Collections.emptyList()));
            debug.put("weather", gameInquire.getWeather());
            debug.put("tasks", matchState.getTasks());
            debug.put("bounties", matchState.getBounties());
            debug.put("contests", matchState.getActiveContests());
            debug.put("actionResults", gameInquire.getActionResults());
            debug.put("scorePreview", gameInquire.getScorePreview());
        }
        return debug;
    }

    private Map<String, Object> debugRuntimeMetadata(GameConfig gameConfig, Integer viewerPlayerId) {
        Map<String, Object> debug = new LinkedHashMap<>();
        ServerStartupMode startupMode = startupMode(gameConfig);
        debug.put("startupMode", startupMode.cliValue());
        debug.put("debugVisibility", debugVisibilityLevel(gameConfig).cliValue());
        debug.put("localOpponent", LocalOpponentMode.from(gameConfig.getLocalOpponent()).cliValue());
        if (startupMode.clientDebug()) {
            debug.put("seed", gameConfig.getSeed());
        }
        debug.put("seedHash", gameConfig.getSeedHash());
        if (viewerPlayerId != null) {
            debug.put("viewerPlayerId", viewerPlayerId);
        }
        return debug;
    }

    private Map<String, Object> clientDebugSummaryMetadata(GameConfig gameConfig) {
        Map<String, Object> metadata = debugRuntimeMetadata(gameConfig, null);
        metadata.remove("seedHash");
        return metadata;
    }

    private Map<String, Object> clientDebugSummaryStartMetadata(GameConfig gameConfig) {
        Map<String, Object> metadata = clientDebugSummaryMetadata(gameConfig);
        if (startupMode(gameConfig) == ServerStartupMode.MATCH) {
            metadata.remove("startupMode");
        }
        if (LocalOpponentMode.from(gameConfig.getLocalOpponent()) == LocalOpponentMode.OFF) {
            metadata.remove("localOpponent");
        }
        return metadata;
    }

    private Map<String, Object> clientDebugSummaryRoundMetadata(GameConfig gameConfig) {
        Map<String, Object> metadata = clientDebugSummaryMetadata(gameConfig);
        metadata.remove("startupMode");
        metadata.remove("localOpponent");
        return metadata;
    }

    private String firstNonBlank(String primary, String fallback) {
        return primary == null || primary.trim().isEmpty() ? fallback : primary;
    }

    private ServerStartupMode startupMode(GameConfig gameConfig) {
        return ServerStartupMode.from(gameConfig.getStartupMode());
    }

    private DebugVisibilityLevel debugVisibilityLevel(GameConfig gameConfig) {
        DebugVisibilityLevel level = DebugVisibilityLevel.from(gameConfig.getDebugVisibility());
        if (level == DebugVisibilityLevel.NORMAL && startupMode(gameConfig).clientDebug()) {
            return DebugVisibilityLevel.SUMMARY;
        }
        return level;
    }

    private List<Map<String, Object>> debugPlayerSummaries() {
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(state -> {
                    Map<String, Object> view = new LinkedHashMap<>();
                    view.put("playerId", state.getPlayerId());
                    view.put("teamId", state.getCamp().name());
                    view.put("state", state.getState());
                    view.put("currentNodeId", state.getCurrentNodeId());
                    view.put("nextNodeId", state.getNextNodeId());
                    view.put("routeEdgeId", state.getRouteEdgeId());
                    view.put("verified", state.isVerified());
                    view.put("delivered", state.isDelivered());
                    view.put("retired", state.isRetired());
                    view.put("goodFruit", state.getGoodFruit());
                    view.put("freshness", state.getFreshness());
                    view.put("totalScore", state.getTotalScore());
                    return view;
                })
                .collect(Collectors.toList());
    }

    private List<GameActions> currentRoundActionList() {
        return gameContext.getBean(GameRoundManager.class)
                .map(GameRoundManager::getCurrentRoundActions)
                .map(actions -> actions.values()
                        .stream()
                        .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                        .collect(Collectors.toList()))
                .orElse(Collections.emptyList());
    }

    private List<LycheeNodeState> generateNodeView(LycheeMatchState matchState, Integer viewerPlayerId, int round) {
        LycheeTeamState viewer = viewerPlayerId == null ? null
                : gameContext.getBean(LycheeTeamState.class, viewerPlayerId).orElse(null);
        return matchState.getNodes().values()
                .stream()
                .map(node -> toNodeView(node, viewer, round))
                .collect(Collectors.toList());
    }

    /** 转换站点视图。 */
    private LycheeNodeState toNodeView(LycheeNodeState node, LycheeTeamState viewer, int round) {
        LycheeNodeState view = new LycheeNodeState();
        view.setNodeId(node.getNodeId());
        view.setName(node.getName());
        view.setX(node.getX());
        view.setY(node.getY());
        view.setNodeType(node.getNodeType());
        view.setProcessType(node.getProcessType());
        view.setProcessRound(node.getProcessRound());
        view.setStart(node.isStart());
        view.setTerminal(node.isTerminal());
        view.setVisible(node.isVisible());
        view.setGuard(node.getGuard());
        view.setEffectiveCombatCount(node.getEffectiveCombatCount());
        view.setGuardBlockCount(node.getGuardBlockCount());
        view.setKeyPassCombatCount(node.getKeyPassCombatCount());
        view.setHasObstacle(node.isHasObstacle());
        view.setObstacleType(node.getObstacleType());
        view.setObstacleResidue(LycheeGameRoleKeeper.obstacleResidueView(node, round));
        view.setCanWindow(node.isCanWindow());
        view.setResourceVisible(true);
        view.setResourceStock(new LinkedHashMap<>(node.getResourceStock()));
        List<LycheeScoutMarker> scoutMarkers = viewer == null ? null : viewer.getScoutMarkers().get(node.getNodeId());
        if (viewer != null && scoutMarkers != null) {
            for (LycheeScoutMarker marker : scoutMarkers) {
                if (marker == null || marker.getRemainingTriggers() <= 0
                        || (marker.getExpireRound() > 0 && round > marker.getExpireRound())) {
                    continue;
                }
                Map<String, Object> scouted = new LinkedHashMap<>();
                scouted.put("teamId", viewer.getCamp().name());
                scouted.put("remainRound", marker.getExpireRound() <= 0 ? 0
                        : Math.max(0, marker.getExpireRound() - round));
                scouted.put("processReduceRound", marker.getProcessReduceRound());
                scouted.put("remainingTriggers", marker.getRemainingTriggers());
                view.getScouted().add(scouted);
            }
        }
        return view;
    }

    /** 生成悬赏视图。 */
    private List<LycheeBountyState> generateBountyView(LycheeMatchState matchState) {
        return matchState.getBounties()
                .stream()
                .map(this::toBountyView)
                .collect(Collectors.toList());
    }

    /** 转换悬赏视图。 */
    private LycheeBountyState toBountyView(LycheeBountyState bounty) {
        LycheeBountyState view = new LycheeBountyState();
        view.setBountyId(bounty.getBountyId());
        view.setBountyType(bounty.getBountyType());
        view.setNodeId(bounty.getNodeId());
        view.setOwnerTeamId(bounty.getOwnerTeamId());
        view.setTriggerReason(bounty.getTriggerReason());
        view.setTriggerRound(bounty.getTriggerRound());
        view.setCooldownUntilRound(bounty.getCooldownUntilRound());
        view.setRewardScore(bounty.getRewardScore());
        view.setRewardResourceType(bounty.isActive() && !bounty.isCompleted() ? null : bounty.getRewardResourceType());
        view.setActive(bounty.isActive());
        view.setCompleted(bounty.isCompleted());
        view.setWinnerPlayerId(bounty.getWinnerPlayerId());
        return view;
    }

    /** 生成事件视图。 */
    private List<LycheeReplayEvent> generateEventView(List<LycheeReplayEvent> events) {
        return events.stream()
                .map(this::toEventView)
                .collect(Collectors.toList());
    }

    /** 转换事件视图。 */
    private LycheeReplayEvent toEventView(LycheeReplayEvent event) {
        LycheeReplayEvent view = new LycheeReplayEvent();
        view.setEventId(event.getEventId());
        view.setType(event.getType());
        view.setRound(event.getRound());
        view.setPayload(new LinkedHashMap<>(event.getPayload()));
        if ("BOUNTY_CREATE".equals(view.getType())) {
            view.getPayload().remove("rewardResourceType");
        }
        return view;
    }

    /** 生成静态地图状态。 */
    private LycheeMatchState staticMatchState(GameStartMap map) {
        LycheeMatchState matchState = new LycheeMatchState();
        map.getNodes().forEach(node -> matchState.getNodes().put(node.getNodeId(), LycheeNodeState.fromNode(node)));
        return matchState;
    }

    /** 生成当前回合天气视图。 */
    private Map<String, Object> generateWeather(int round) {
        Map<String, Object> weather = new LinkedHashMap<>();
        int forecastLeadRound = LycheeGameRoleKeeper.ruleSet(gameContext).getWeatherPolicy().getWindows()
                .stream()
                .mapToInt(LycheeRuleSet.WeatherWindow::getWarningRound)
                .max()
                .orElse(30);
        List<LycheeWeatherEvent> weatherEvents = gameContext.getBean(LycheeMatchState.class)
                .map(LycheeMatchState::getWeatherEvents)
                .orElse(Collections.emptyList());
        List<Map<String, Object>> active = weatherEvents
                .stream()
                .filter(event -> event.isActive(round))
                .map(event -> activeWeatherView(event, round))
                .collect(Collectors.toList());
        List<Map<String, Object>> forecast = weatherEvents
                .stream()
                .filter(event -> event.isForecastVisible(round, forecastLeadRound))
                .map(this::forecastWeatherView)
                .collect(Collectors.toList());
        weather.put("active", active);
        weather.put("forecast", forecast);
        return weather;
    }

    /** 当前天气协议视图。 */
    private Map<String, Object> activeWeatherView(LycheeWeatherEvent event, int round) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("weatherId", event.getWeatherId());
        view.put("type", event.getType());
        view.put("region", event.getRegion());
        view.put("remainRound", Math.max(0, event.getStartRound() + event.getDurationRound() - round));
        return view;
    }

    /** 预告天气协议视图。 */
    private Map<String, Object> forecastWeatherView(LycheeWeatherEvent event) {
        Map<String, Object> view = new LinkedHashMap<>();
        view.put("weatherId", event.getWeatherId());
        view.put("type", event.getType());
        view.put("region", event.getRegion());
        view.put("startRound", event.getStartRound());
        view.put("durationRound", event.getDurationRound());
        return view;
    }

    /** 计算当前对战阶段。 */
    private String phase(int round) {
        GameBattlefield battlefield = gameContext.getBean(GameBattlefield.class).orElse(null);
        if (battlefield != null && battlefield.isGameOver()) {
            return "ENDED";
        }
        return LycheeGameRoleKeeper.isRushPhase(gameContext, round) ? "RUSH" : "NORMAL";
    }

    /** 生成分数预览。 */
    private Map<String, Object> generateScorePreview() {
        Map<String, Object> scorePreview = new LinkedHashMap<>();
        for (LycheeTeamState state : LycheeGameRoleKeeper.getTeamStates(gameContext)) {
            scorePreview.put(state.getCamp().name(), LycheeGameRoleKeeper.scorePreviewScore(state));
        }
        return scorePreview;
    }

    /** 生成动作执行结果列表。 */
    private void writeClientDebugSummaryRound(GameConfig gameConfig, int round,
                                              List<LycheeReplayEvent> events,
                                              List<GameActions> actions) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("type", "summary_round");
        record.put("matchId", gameConfig.getMatchId());
        record.putAll(clientDebugSummaryRoundMetadata(gameConfig));
        record.put("round", round);
        record.put("tick", round - 1);
        record.put("phase", phase(round));
        record.put("players", debugPlayerSummaries());
        record.put("actions", clientActionSummaries(actions, events));
        record.put("eventTypes", events.stream()
                .map(LycheeReplayEvent::getType)
                .collect(Collectors.toList()));
        record.put("importantEvents", importantEventSummaries(events));
        record.put("weather", generateWeather(round));
        record.put("scorePreview", generateScorePreview());
        ClientDebugSummaryWriter.append(clientDebugSummaryPath(gameConfig), record);
    }

    private void writeClientDebugSummaryFinish(GameOver gameOver) {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("type", "summary_over");
        record.put("matchId", gameOver.getMatchId());
        record.putAll(clientDebugSummaryRoundMetadata(gameConfig));
        record.put("overRound", gameOver.getOverRound());
        record.put("resultType", gameOver.getResultType());
        record.put("overReason", gameOver.getOverReason());
        record.put("winnerPlayerId", gameOver.getWinnerPlayerId());
        record.put("players", gameOver.getPlayers());
        ClientDebugSummaryWriter.append(clientDebugSummaryPath(gameConfig), record);
    }

    private String clientDebugSummaryPath(GameConfig gameConfig) {
        if (gameConfig == null || gameConfig.getOutput() == null) {
            return "";
        }
        return gameConfig.getOutput().getClientDebugSummaryFilePath();
    }

    private List<Map<String, Object>> clientActionSummaries(List<GameActions> actions,
                                                            List<LycheeReplayEvent> events) {
        Map<Integer, LycheeReplayEvent> rejectedEvents = rejectedEventsByPlayer(events);
        return actions.stream()
                .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                .map(actionPacket -> clientActionSummary(actionPacket, rejectedEvents.get(actionPacket.getPlayerId())))
                .collect(Collectors.toList());
    }

    private Map<Integer, LycheeReplayEvent> rejectedEventsByPlayer(List<LycheeReplayEvent> events) {
        return events.stream()
                .filter(event -> "INVALID_ACTION".equals(event.getType())
                        || "ACTION_REJECTED".equals(event.getType()))
                .filter(event -> event.getPayload().get("playerId") instanceof Number)
                .collect(Collectors.toMap(
                        event -> ((Number) event.getPayload().get("playerId")).intValue(),
                        event -> event,
                        (left, right) -> left,
                        LinkedHashMap::new));
    }

    private Map<String, Object> clientActionSummary(GameActions actions, LycheeReplayEvent rejectedEvent) {
        Map<String, Object> summary = new LinkedHashMap<>();
        String action = firstActionName(actions);
        boolean serverGeneratedMissingAction = actions.isServerGeneratedMissingAction();
        String errorCode = rejectedEvent == null ? "" : Objects.toString(
                rejectedEvent.getPayload().get("errorCode"), rejectedEvent.getType());
        summary.put("playerId", actions.getPlayerId());
        summary.put("round", actions.getRound());
        summary.put("firstAction", action);
        summary.put("serverGeneratedMissingAction", serverGeneratedMissingAction);
        summary.put("actions", actions.getActions() == null ? Collections.emptyList()
                : actions.getActions()
                .stream()
                .map(this::roleActionSummary)
                .collect(Collectors.toList()));
        if (serverGeneratedMissingAction) {
            summary.put("accepted", false);
            summary.put("result", "SERVER_GENERATED_WAIT");
            summary.put("errorCode", "CLIENT_TIMEOUT");
            summary.put("suggestion", "服务端本回合没有收到客户端动作，已自动补 WAIT；检查客户端是否超时、阻塞或发送回合号错误。");
            return summary;
        }
        summary.put("accepted", rejectedEvent == null);
        if (rejectedEvent == null) {
            summary.put("result", "ACCEPTED");
        } else {
            summary.put("result", rejectedEvent.getType());
            summary.put("errorCode", errorCode);
        }
        summary.put("suggestion", suggestionFor(action, errorCode, rejectedEvent == null));
        return summary;
    }

    private Map<String, Object> roleActionSummary(RoleAction action) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("action", actionName(action));
        putIfNotBlank(summary, "targetNodeId", action == null ? null : action.getTargetNodeId());
        putIfNotBlank(summary, "resourceType", action == null ? null : action.getResourceType());
        putIfNotBlank(summary, "contestId", action == null ? null : action.getContestId());
        putIfNotBlank(summary, "card", action == null ? null : action.getCard());
        putIfNotBlank(summary, "rushTactic", action == null ? null : action.getRushTactic());
        putIfNotBlank(summary, "taskId", action == null ? null : action.getTaskId());
        if (action != null && action.getExtraGoodFruit() > 0) {
            summary.put("extraGoodFruit", action.getExtraGoodFruit());
        }
        if (action != null && action.getGoodFruit() > 0) {
            summary.put("goodFruit", action.getGoodFruit());
        }
        if (action != null && action.getBadFruit() > 0) {
            summary.put("badFruit", action.getBadFruit());
        }
        if (action != null && action.isSystemGenerated()) {
            summary.put("systemGenerated", true);
        }
        return summary;
    }

    private void putIfNotBlank(Map<String, Object> target, String key, String value) {
        if (value != null && !value.trim().isEmpty()) {
            target.put(key, value);
        }
    }

    private String actionName(RoleAction action) {
        if (action == null || action.getAction() == null) {
            return ActionType.WAIT.name();
        }
        return action.getAction().name();
    }

    private List<Map<String, Object>> importantEventSummaries(List<LycheeReplayEvent> events) {
        return events.stream()
                .map(this::importantEventSummary)
                .collect(Collectors.toList());
    }

    private Map<String, Object> importantEventSummary(LycheeReplayEvent event) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("eventId", event.getEventId());
        summary.put("type", event.getType());
        summary.put("round", event.getRound());
        String[] keys = {
                "playerId", "teamId", "fromNodeId", "toNodeId", "targetNodeId",
                "resourceType", "taskId", "contestId", "windowType", "winnerTeamId",
                "redPoint", "bluePoint", "errorCode", "objectKey", "ownerPlayerId",
                "processType", "score", "scoreDelta", "reason", "weatherId", "region",
                "startRound", "durationRound", "remainRound", "routeType", "tactic"
        };
        for (String key : keys) {
            if (event.getPayload().containsKey(key)) {
                summary.put(key, event.getPayload().get(key));
            }
        }
        return summary;
    }

    private String suggestionFor(String action, String errorCode, boolean accepted) {
        if (accepted) {
            if (ActionType.WAIT.name().equals(action)) {
                return "本回合等待；如果连续等待，请检查客户端状态机是否卡住。";
            }
            if (ActionType.MOVE.name().equals(action)) {
                return "动作已接收，下一回合查看 NODE_ENTER/MOVE_PROGRESS 确认移动是否推进。";
            }
            if (ActionType.CLAIM_TASK.name().equals(action)) {
                return "动作已接收，继续查看 TASK_COMPLETE、OBJECT_BUSY 或 ACTION_REJECTED。";
            }
            if (ActionType.DELIVER.name().equals(action)) {
                return "动作已接收，继续查看 DELIVER_SUCCESS 与结算结果。";
            }
            return "动作已接收，查看本回合 importantEvents 确认实际效果。";
        }
        if ("PROCESS_REQUIRED".equals(errorCode)) {
            return "当前节点需要先 PROCESS 或 dock 完成读条，再继续移动或交互。";
        }
        if ("OBJECT_BUSY".equals(errorCode)) {
            return "目标对象被占用，等待、换目标或切换路线，避免连续撞同一资源/任务。";
        }
        if ("RESOURCE_NOT_ENOUGH".equals(errorCode) || "NOT_ENOUGH_GOOD_FRUIT".equals(errorCode)) {
            return "资源不足，减少消耗动作，或先 CLAIM_RESOURCE/完成任务补充好果。";
        }
        if ("INVALID_ACTION_TYPE".equals(errorCode) || "INVALID_ACTION_CONFLICT".equals(errorCode)) {
            return "动作类型或组合不符合协议，检查是否同回合提交了互斥动作。";
        }
        if ("TASK_NOT_AVAILABLE".equals(errorCode)) {
            return "任务不可接取，检查任务是否过期、已完成、被占用或当前位置不匹配。";
        }
        if ("RESOURCE_NOT_AVAILABLE".equals(errorCode)) {
            return "资源不可领取，检查节点库存、资源类型和当前位置。";
        }
        if ("CLIENT_TIMEOUT".equals(errorCode)) {
            return "客户端动作超时，检查计算耗时、网络连接和 round 字段。";
        }
        return "动作被拒绝，查看 errorCode、importantEvents 和 debug_replay.txt 原始 payload。";
    }

    private List<ActionResult> generateActionResults(int round) {
        int settledRound = round - 1;
        if (settledRound <= 0) {
            return Collections.emptyList();
        }
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        Map<Integer, GameActions> actionsByPlayer = roundManager.getPlayerGameActions()
                .getOrDefault(settledRound, Collections.emptyMap());
        if (actionsByPlayer.isEmpty()) {
            return Collections.emptyList();
        }

        Map<Integer, LycheeReplayEvent> rejectedEvents = gameContext.getBean(LycheeRoundEvents.class)
                .map(LycheeRoundEvents::getEvents)
                .orElse(Collections.emptyList())
                .stream()
                .filter(event -> "INVALID_ACTION".equals(event.getType())
                        || "ACTION_REJECTED".equals(event.getType()))
                // actionResults 是“上一 Tick”结算，历史非法动作不能污染当前轮反馈。
                .filter(event -> event.getRound() == settledRound)
                .filter(event -> event.getPayload().get("playerId") instanceof Number)
                .collect(Collectors.toMap(
                        event -> ((Number) event.getPayload().get("playerId")).intValue(),
                        event -> event,
                        (left, right) -> left,
                        LinkedHashMap::new));

        return actionsByPlayer.values()
                .stream()
                .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                .map(actions -> toActionResult(settledRound, actions, rejectedEvents.get(actions.getPlayerId())))
                .collect(Collectors.toList());
    }

    /** 转换动作结果。 */
    private ActionResult toActionResult(int round, GameActions actions, LycheeReplayEvent rejectedEvent) {
        ActionResult result = new ActionResult();
        result.setRound(round);
        result.setPlayerId(actions.getPlayerId());
        result.setAction(firstActionName(actions));
        result.setAccepted(rejectedEvent == null);
        if (rejectedEvent == null) {
            result.setResult("ACCEPTED");
        } else {
            result.setResult(rejectedEvent.getType());
            result.setErrorCode(Objects.toString(rejectedEvent.getPayload().get("errorCode"),
                    rejectedEvent.getType()));
            result.setMessage(rejectedEvent.getType());
        }
        return result;
    }

    /** 获取首个动作名称。 */
    private String firstActionName(GameActions actions) {
        if (actions.getActions() == null || actions.getActions().isEmpty()
                || actions.getActions().get(0).getAction() == null) {
            return ActionType.WAIT.name();
        }
        return actions.getActions().get(0).getAction().name();
    }

    /** 生成玩家询问视图。 */
    private List<PlayerInquire> generateInquirePlayers() {
        return LycheeGameRoleKeeper.getTeamStates(gameContext)
                .stream()
                .map(this::toPlayerInquire)
                .collect(Collectors.toList());
    }

    /** 转换玩家询问。 */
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
        inquire.setRouteType(state.getRouteType());
        inquire.setMoveDirection(moveDirection(state));
        inquire.setMoveProgress(state.getMoveProgress());
        inquire.setMoveProgressRound(state.getMoveProgressRound());
        inquire.setCurrentEdgeCost(state.getCurrentEdgeCost());
        inquire.setEdgeProgressPermille(state.getEdgeProgressPermille());
        inquire.setEdgeProgressMs(state.getEdgeProgressMs());
        inquire.setEdgeTotalMs(state.getEdgeTotalMs());
        inquire.setFreshness(state.getFreshness());
        inquire.setGoodFruit(state.getGoodFruit());
        inquire.setBadFruit(state.getBadFruit());
        inquire.setVerified(state.isVerified());
        inquire.setDelivered(state.isDelivered());
        inquire.setRetired(state.isRetired());
        inquire.setRetiredRound(state.getRetiredRound());
        inquire.setMissingActionRounds(state.getMissingActionRounds());
        inquire.setIllegalActionCount(state.getIllegalActionCount());
        inquire.setPenaltyScore(state.getPenaltyScore());
        inquire.setBreakOrderReady(state.isBreakOrderReady());
        inquire.setRushTacticUsedCount(state.getRushTacticUsedCount());
        inquire.setCurrentProcess(toProcessInquire(state));
        inquire.setFrozenGoodFruit(state.getFrozenGoodFruit());
        inquire.setSquadAvailable(state.getSquadAvailable());
        inquire.setSquadInFlight(state.getSquadInFlight());
        inquire.setGuardActionPoint(state.getGuardActionPoint());
        inquire.setResources(state.getResources());
        inquire.setBuffs(state.getBuffs());
        inquire.setTotalScore(state.getTotalScore());
        inquire.setTaskScore(state.getTaskScore());
        inquire.setBountyScore(state.getBountyScore());
        inquire.setScoreDetail(state.getScoreDetail());
        return inquire;
    }

    /** 生成主车队在当前路线边上的推进方向。 */
    private String moveDirection(LycheeTeamState state) {
        if (state.getRouteEdgeId() == null || state.getNextNodeId() == null || state.getEdgeTotalMs() <= 0) {
            return "NONE";
        }
        if ("MOVING".equals(state.getState())) {
            return "FORWARD";
        }
        return "PAUSED";
    }

    /** 转换处理询问。 */
    private ProcessInquire toProcessInquire(LycheeTeamState state) {
        if (state.getCurrentProcessType() == null) {
            return null;
        }
        ProcessInquire process = new ProcessInquire();
        process.setAction(state.getCurrentProcessType());
        process.setType(state.getCurrentProcessType());
        process.setObjectKey(processObjectKey(state));
        process.setTargetNodeId(state.getProcessTargetNodeId());
        process.setTaskId(state.getProcessTaskId());
        process.setResourceType(state.getProcessResourceType());
        process.setStartedRound(state.getProcessStartedRound());
        process.setRemainingRound(state.getProcessRemainingRound());
        process.setRemainRound(state.getProcessRemainingRound());
        process.setTotalRound(state.getProcessTotalRound());
        if (state.getProcessTotalRound() <= 0) {
            process.setProgress(0.0D);
        } else {
            process.setProgress(1.0D - state.getProcessRemainingRound() / (double) state.getProcessTotalRound());
        }
        return process;
    }

    /** 根据当前读条生成协议层公共对象 key。 */
    private String processObjectKey(LycheeTeamState state) {
        String processType = state.getCurrentProcessType();
        if ("CLAIM_TASK".equals(processType)) {
            return "TASK:" + state.getProcessTaskId();
        }
        if ("CLAIM_RESOURCE".equals(processType)) {
            return "RESOURCE:" + state.getProcessTargetNodeId() + ":" + state.getProcessResourceType();
        }
        if ("VERIFY_GATE".equals(processType)) {
            return "GATE:" + state.getProcessTargetNodeId();
        }
        if ("CLEAR_OBSTACLE".equals(processType)) {
            return "OBSTACLE:" + state.getProcessTargetNodeId();
        }
        if ("FORCED_PASS".equals(processType)) {
            return "PASS:" + state.getProcessTargetNodeId();
        }
        if ("SET_GUARD".equals(processType) || "BREAK_GUARD".equals(processType)) {
            return "GUARD:" + state.getProcessTargetNodeId();
        }
        if (state.getProcessTargetNodeId() == null) {
            return null;
        }
        return "PROCESS:" + state.getProcessTargetNodeId() + ":" + processType;
    }

    /** 创建本局开局数据。 */
    private GameStart startGame() {
        GameConfig gameConfig = gameContext.getRequiredBean(GameConfig.class);
        MapConfig mapConfig = gameConfig.getMap();
        GameStartMap gameStartMap = GameMapLoader.load(mapConfig.getPath());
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
        int[] assignedPlayerIds = resolveCampAssignment(gameConfig, ids);
        GameStartPlayer red = bindCampAndCreateStartPlayer(CampType.RED, assignedPlayerIds[0]);
        GameStartPlayer blue = bindCampAndCreateStartPlayer(CampType.BLUE, assignedPlayerIds[1]);
        gameConfig.setMatchId(resolveMatchId(gameConfig, red.getPlayerId(), blue.getPlayerId()));
        configureMatchOutputPaths(gameConfig, red.getPlayerId(), blue.getPlayerId());
        GameStart gameStart = GameStart.withPlayers(red, blue).playOnMap(gameStartMap);
        gameStart.setMatchId(gameConfig.getMatchId());
        gameStart.setRulesVersion(gameConfig.getRulesVersion());
        gameStart.setSeedHash(gameConfig.getSeedHash());
        Optional.ofNullable(gameConfig.getRuntimeSettings())
                .map(RuntimeSettings::getMaxTime)
                .ifPresent(gameStart::setDurationRound);
        // 实时 start 下发公开静态配置；完整 seed 和天气排期仍只进入权威状态与 replay。
        return gameStart;
    }

    private int[] resolveCampAssignment(GameConfig gameConfig, List<Integer> ids) {
        if (redPlayerId > 0 && bluePlayerId > 0) {
            return new int[]{redPlayerId, bluePlayerId};
        }
        int configuredRedPlayerId = redPlayerId == -1 ? ids.get(0) : redPlayerId;
        int configuredBluePlayerId = bluePlayerId == -1 ? ids.get(ids.size() - 1) : bluePlayerId;
        if (!shouldSwapCamps(gameConfig)) {
            return new int[]{configuredRedPlayerId, configuredBluePlayerId};
        }
        log.info("camp assignment swapped by seed, seed={}, configuredRed={}, configuredBlue={}",
                gameConfig.getSeed(), configuredRedPlayerId, configuredBluePlayerId);
        return new int[]{configuredBluePlayerId, configuredRedPlayerId};
    }

    private boolean shouldSwapCamps(GameConfig gameConfig) {
        String campPolicy = Optional.ofNullable(gameConfig.getCampPolicy())
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .orElse("fixed")
                .toLowerCase(Locale.ROOT);
        if ("fixed".equals(campPolicy)) {
            return false;
        }
        if ("swap-by-seed".equals(campPolicy)) {
            return Math.floorMod(gameConfig.getSeed(), 2L) == 1L;
        }
        throw new GameException("Invalid campPolicy: " + gameConfig.getCampPolicy()
                + ". Allowed values: fixed, swap-by-seed.");
    }

    private String resolveMatchId(GameConfig gameConfig, int redPlayerId, int bluePlayerId) {
        String configuredMatchId = gameConfig.getMatchId();
        if (configuredMatchId != null && !configuredMatchId.trim().isEmpty()) {
            return configuredMatchId.trim();
        }
        return MatchIdGenerator.create(redPlayerId, bluePlayerId);
    }

    private void configureMatchOutputPaths(GameConfig gameConfig, int redPlayerId, int bluePlayerId) {
        boolean clientDebugSummaryEnabled = startupMode(gameConfig).clientDebug();
        MatchOutputPaths paths = MatchOutputPaths.create(gameConfig.getOutput(), redPlayerId, bluePlayerId,
                clientDebugSummaryEnabled, LocalDateTime.now());
        paths.applyTo(gameConfig.getOutput());
        ReplayMachine.INSTANCE.setReplayFilePath(paths.getReplayFilePath());
        ReplayMachine.INSTANCE.setDebugReplayFilePath(paths.getDebugReplayFilePath());
        ClientDebugSummaryWriter.reset(paths.getClientDebugSummaryFilePath());
        log.info("match output paths configured, replay={}, debugReplay={}, clientDebugSummary={}, data={}",
                paths.getReplayFilePath(), paths.getDebugReplayFilePath(),
                paths.getClientDebugSummaryFilePath(), paths.getDataFilePath());
    }

    /** 绑定阵营并创建开局玩家。 */
    private GameStartPlayer bindCampAndCreateStartPlayer(CampType campType, int playerId) {
        GameStartPlayer startPlayer = new GameStartPlayer();
        startPlayer.setCamp(campType.getId());
        startPlayer.setPlayerId(playerId);
        startPlayer.setTeamId(campType.name());
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> {
            metadata.setCamp(campType);
            startPlayer.setName(metadata.getPlayerName());
        });
        return startPlayer;
    }

    /** 处理玩家连接断开后的离线状态。 */
    public synchronized void breakDown(Integer playerId) {
        log.warn("玩家断线，标记为离线并等待失联退赛判定。playerId={}", playerId);
        gameContext.getBean(GamePlayerMetadata.class, playerId).ifPresent(metadata -> metadata.setOnline(false));
        gameContext.getBean(LycheeTeamState.class, playerId).ifPresent(state -> state.setOnline(false));
    }

    /** 判断当前对战是否已经结束。 */
    public boolean isGameOver() {
        return gameContext.getBean(GameBattlefield.class).map(GameBattlefield::isGameOver).orElse(false);
    }

    /** 将对战切换为结束状态并写出结算数据。 */
    public synchronized void gameOver() {
        if (isGameOver()) {
            return;
        }
        gameOverMessage();
        gameContext.getBean(GameBattlefield.class).ifPresent(battlefield -> battlefield.setStatus(GameStatus.OVER));
    }

    /** 向单个玩家发送协议消息，并写入服务端审计日志。 */
    private void sendToPlayer(Integer playerId, Consumer<String> consumer, Message<?> message, int round) {
        String frame = MessageUtils.format(message);
        ServerAuditLogger.sent(currentMatchId(), round, playerId, message.getMsg_name(), frame);
        consumer.accept(frame);
    }

    /** 向当前已登记连接的玩家广播协议消息，并写入服务端审计日志。 */
    private void broadcastToPlayers(Message<?> message, int round) {
        sendToPlayersInResolveOrder(message, round);
    }

    /** 按公平顺序向当前已登记连接的玩家发送协议消息。 */
    private void sendToPlayersInResolveOrder(Message<?> message, int round) {
        playerIdsInResolveOrder(gameMessageConsumers.keySet(), round)
                .forEach(playerId -> sendToPlayer(playerId, gameMessageConsumers.get(playerId), message, round));
    }

    /** 获取公平玩家顺序，避免网络广播顺序被 Map/ID 迭代决定。 */
    private List<Integer> playerIdsInResolveOrder(Iterable<Integer> playerIds, int round) {
        List<Integer> ids = new ArrayList<>();
        playerIds.forEach(ids::add);
        return resolveOrderPolicy.playerIdsInResolveOrder(gameContext, ids, ResolvePhase.MESSAGE_DISPATCH, round);
    }

    /** 获取当前对战 ID；未完成开局前返回空字符串，便于注册/超时日志保持统一格式。 */
    private String currentMatchId() {
        return gameContext.getBean(GameConfig.class)
                .map(GameConfig::getMatchId)
                .orElse("");
    }

    /** 获取当前回合；服务端尚未初始化回合管理器时返回 0。 */
    private int currentRoundOrZero() {
        return gameContext.getBean(GameRoundManager.class)
                .map(GameRoundManager::getRound)
                .orElse(0);
    }

    /** 裁剪客户端上报文本长度。 */
    private String trim(String value, int maxLength) {
        String safe = Objects.toString(value, "");
        return safe.length() <= maxLength ? safe : safe.substring(0, maxLength);
    }
}
