package com.huawei.game.Game;

import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.LycheeRuleConfig;
import com.huawei.game.config.RuntimeSettings;
import com.huawei.game.model.GameActions;
import com.huawei.game.replay.ReplayPlayer;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 荔枝争运战第一版规则：
 * 红蓝双方、路线移动、鲜度损耗、好果转坏果、终点交付和基础得分。
 */
@Slf4j
public class LycheeGameRoleKeeper implements GameRoleKeeper {
    @Override
    public void init(GameContext gameContext) {
        LycheeRuleConfig ruleConfig = ruleConfig(gameContext);
        GameStartMap map = getStartMap(gameContext);
        GameMapNode startNode = findStartNode(map);
        GameBattlefield battlefield = gameContext.getRequiredBean(GameBattlefield.class);
        Collection<GamePlayerMetadata> players = battlefield.getGamePlayers().isEmpty()
                ? gameContext.getBeansOfType(GamePlayerMetadata.class).values()
                : battlefield.getGamePlayers().values();
        for (GamePlayerMetadata player : players) {
            LycheeTeamState state = new LycheeTeamState();
            state.setPlayerId(player.getPlayerId());
            state.setPlayerName(player.getPlayerName());
            state.setCamp(player.getCamp());
            state.setOnline(player.isOnline());
            state.setCurrentNodeId(startNode.getNodeId());
            state.setGoodFruit(ruleConfig.getInitialGoodFruit());
            state.setFreshness(ruleConfig.getInitialFreshness());
            state.setNextFreshnessThreshold(90);
            gameContext.putBean(player.getPlayerId(), state);
            log.info("初始化荔枝贡运队，playerId={}, camp={}, startNode={}",
                    player.getPlayerId(), player.getCamp(), startNode.getNodeId());
        }
        gameContext.putBean(new LycheeRoundEvents());
    }

    @Override
    public void start(GameContext gameContext, GameActions gameActions) {
        // 第一版无选将/生产阶段，保留钩子兼容现有主流程。
    }

    @Override
    public List<GameActions> inquire(GameContext gameContext) {
        return null;
    }

    @Override
    public void beforeAction(GameContext gameContext) {
        gameContext.putBean(new LycheeRoundEvents());
    }

    @Override
    public void action(GameContext gameContext) {
        GameRoundManager roundManager = gameContext.getRequiredBean(GameRoundManager.class);
        int round = roundManager.getRound();
        Map<Integer, GameActions> actionMap = roundManager.getCurrentRoundActions();
        LycheeRoundEvents roundEvents = gameContext.getRequiredBean(LycheeRoundEvents.class);
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            if (state.isDelivered()) {
                continue;
            }
            RoleAction action = firstAction(actionMap.get(state.getPlayerId()));
            boolean movingThisRound = executeAction(gameContext, state, action, round, roundEvents);
            applyFreshnessLoss(gameContext, state, movingThisRound, round, roundEvents);
            syncPlayerMetadata(gameContext, state);
        }
    }

    @Override
    public void afterAction(GameContext gameContext) {
        List<LycheeTeamState> states = getTeamStates(gameContext);
        if (!states.isEmpty() && states.stream().allMatch(LycheeTeamState::isDelivered)) {
            log.info("红蓝双方均已交付，比赛结束。");
            gameContext.getRequiredBean(GameBattlefield.class).setStatus(GameStatus.OVER);
        }
    }

    @Override
    public int getOrder() {
        return 100;
    }

    private boolean executeAction(GameContext gameContext, LycheeTeamState state, RoleAction action, int round,
                                  LycheeRoundEvents roundEvents) {
        ActionType actionType = action == null || action.getAction() == null ? ActionType.WAIT : action.getAction();
        if (actionType == ActionType.DELIVER) {
            deliver(gameContext, state, round, roundEvents);
            return false;
        }
        if (actionType == ActionType.MOVE) {
            return move(gameContext, state, action.getTargetNodeId(), round, roundEvents);
        }
        state.setState("WAITING");
        addEvent(roundEvents, round, "WAIT")
                .put("playerId", state.getPlayerId())
                .put("nodeId", state.getCurrentNodeId());
        return false;
    }

    private boolean move(GameContext gameContext, LycheeTeamState state, String targetNodeId, int round,
                         LycheeRoundEvents roundEvents) {
        if (targetNodeId == null || targetNodeId.trim().isEmpty()) {
            addInvalidEvent(roundEvents, round, state, "MOVE_MISSING_TARGET");
            return false;
        }
        GameStartMap map = getStartMap(gameContext);
        Optional<GameMapEdge> edgeOpt = findEdge(map, state.getCurrentNodeId(), targetNodeId);
        if (!edgeOpt.isPresent()) {
            addInvalidEvent(roundEvents, round, state, "MOVE_EDGE_NOT_FOUND");
            log.warn("非法移动：playerId={} from={} to={}", state.getPlayerId(), state.getCurrentNodeId(), targetNodeId);
            return false;
        }
        GameMapEdge edge = edgeOpt.get();
        if (!Objects.equals(state.getNextNodeId(), targetNodeId)) {
            // 改道或新出发时，未完成移动进度清零。
            state.setNextNodeId(targetNodeId);
            state.setRouteEdgeId(edge.getEdgeId());
            state.setCurrentEdgeCost(Math.max(1, edge.getDistance()));
            state.setMoveProgressRound(0);
            log.info("队伍开始移动，playerId={}, from={}, to={}, cost={}",
                    state.getPlayerId(), state.getCurrentNodeId(), targetNodeId, state.getCurrentEdgeCost());
        }
        state.setState("MOVING");
        state.setMoveProgressRound(state.getMoveProgressRound() + 1);
        state.setMoveProgress(Math.min(1.0D, (double) state.getMoveProgressRound() / state.getCurrentEdgeCost()));
        addEvent(roundEvents, round, "MOVE_PROGRESS")
                .put("playerId", state.getPlayerId())
                .put("fromNodeId", state.getCurrentNodeId())
                .put("toNodeId", targetNodeId)
                .put("routeEdgeId", edge.getEdgeId())
                .put("progress", state.getMoveProgress());
        if (state.getMoveProgressRound() >= state.getCurrentEdgeCost()) {
            state.setCurrentNodeId(targetNodeId);
            state.setNextNodeId(null);
            state.setRouteEdgeId(null);
            state.setCurrentEdgeCost(0);
            state.setMoveProgressRound(0);
            state.setMoveProgress(0.0D);
            state.setState("IDLE");
            addEvent(roundEvents, round, "NODE_ENTER")
                    .put("playerId", state.getPlayerId())
                    .put("nodeId", targetNodeId);
            log.info("队伍进入站点，playerId={}, node={}", state.getPlayerId(), targetNodeId);
        }
        return true;
    }

    private void deliver(GameContext gameContext, LycheeTeamState state, int round, LycheeRoundEvents roundEvents) {
        GameMapNode node = findNode(getStartMap(gameContext), state.getCurrentNodeId()).orElse(null);
        if (node == null || !node.isTerminal()) {
            addInvalidEvent(roundEvents, round, state, "DELIVER_NOT_AT_TERMINAL");
            log.warn("交付失败：playerId={} currentNode={}", state.getPlayerId(), state.getCurrentNodeId());
            return;
        }
        state.setDelivered(true);
        state.setState("DELIVERED");
        state.setDeliverRound(round);
        calculateScore(gameContext, state, round);
        addEvent(roundEvents, round, "DELIVER_SUCCESS")
                .put("playerId", state.getPlayerId())
                .put("goodFruit", state.getGoodFruit())
                .put("freshness", state.getFreshness())
                .put("score", state.getTotalScore());
        log.info("交付成功：playerId={}, goodFruit={}, freshness={}, score={}",
                state.getPlayerId(), state.getGoodFruit(), state.getFreshness(), state.getTotalScore());
    }

    private void applyFreshnessLoss(GameContext gameContext, LycheeTeamState state, boolean movingThisRound, int round,
                                    LycheeRoundEvents roundEvents) {
        if (state.isDelivered()) {
            return;
        }
        double before = state.getFreshness();
        LycheeRuleConfig ruleConfig = ruleConfig(gameContext);
        double loss = movingThisRound ? ruleConfig.getMovingFreshnessLoss() : ruleConfig.getWaitingFreshnessLoss();
        state.setFreshness(Math.max(0.0D, before - loss));
        addEvent(roundEvents, round, "FRESHNESS_DROP")
                .put("playerId", state.getPlayerId())
                .put("before", before)
                .put("after", state.getFreshness())
                .put("loss", loss);
        while (state.getNextFreshnessThreshold() > 0
                && state.getFreshness() < state.getNextFreshnessThreshold()
                && state.getGoodFruit() > 0) {
            int threshold = state.getNextFreshnessThreshold();
            state.setGoodFruit(state.getGoodFruit() - 1);
            state.setBadFruit(state.getBadFruit() + 1);
            state.setNextFreshnessThreshold(threshold - ruleConfig.getFreshnessThresholdStep());
            addEvent(roundEvents, round, "GOOD_TO_BAD")
                    .put("playerId", state.getPlayerId())
                    .put("threshold", threshold)
                    .put("goodFruit", state.getGoodFruit())
                    .put("badFruit", state.getBadFruit());
            log.info("鲜度跌破阈值，好果转坏果：playerId={}, threshold={}, good={}, bad={}",
                    state.getPlayerId(), threshold, state.getGoodFruit(), state.getBadFruit());
        }
    }

    private void calculateScore(GameContext gameContext, LycheeTeamState state, int round) {
        int durationRound = Optional.ofNullable(gameContext.getBean(GameConfig.class).orElse(null))
                .map(GameConfig::getRuntimeSettings)
                .map(RuntimeSettings::getMaxTime)
                .orElse(600);
        if (durationRound <= 0) {
            durationRound = 600;
        }
        LycheeScoreDetail scoreDetail = new LycheeScoreDetail();
        LycheeRuleConfig ruleConfig = ruleConfig(gameContext);
        scoreDetail.setDelivery(ruleConfig.getDeliveryScore());
        scoreDetail.setGoodFruit((int) Math.floor(state.getGoodFruit()
                / (double) ruleConfig.getInitialGoodFruit() * ruleConfig.getGoodFruitScore()));
        scoreDetail.setFreshness((int) Math.floor(state.getFreshness()
                / ruleConfig.getInitialFreshness() * ruleConfig.getFreshnessScore()));
        scoreDetail.setTime((int) Math.floor(Math.max(0, durationRound - round)
                / (double) durationRound * ruleConfig.getTimeScore()));
        scoreDetail.setTasks(0);
        scoreDetail.setPenalty(0);
        scoreDetail.setTotal(scoreDetail.getDelivery() + scoreDetail.getGoodFruit()
                + scoreDetail.getFreshness() + scoreDetail.getTime());
        state.setScoreDetail(scoreDetail);
        state.setTotalScore(scoreDetail.getTotal());
    }

    private void syncPlayerMetadata(GameContext gameContext, LycheeTeamState state) {
        gameContext.getBean(GamePlayerMetadata.class, state.getPlayerId()).ifPresent(player -> {
            player.setOnline(state.isOnline());
            player.setSupplies(state.getTotalScore());
            player.setMorale(state.getGoodFruit());
        });
    }

    private RoleAction firstAction(GameActions gameActions) {
        if (gameActions == null || gameActions.getActions() == null || gameActions.getActions().isEmpty()) {
            return null;
        }
        return gameActions.getActions().get(0);
    }

    private LycheeReplayEvent addEvent(LycheeRoundEvents roundEvents, int round, String type) {
        LycheeReplayEvent event = LycheeReplayEvent.of(round, type, roundEvents.getEvents().size() + 1);
        roundEvents.add(event);
        return event;
    }

    private void addInvalidEvent(LycheeRoundEvents roundEvents, int round, LycheeTeamState state, String errorCode) {
        addEvent(roundEvents, round, "INVALID_ACTION")
                .put("playerId", state.getPlayerId())
                .put("errorCode", errorCode);
    }

    public static GameStartMap getStartMap(GameContext gameContext) {
        GameMap gameMap = gameContext.getRequiredBean(GameBattlefield.class).getGameMap();
        if (gameMap instanceof GenericGameMap) {
            GameStartMap startMap = ((GenericGameMap) gameMap).getGameStartMap();
            if (startMap != null) {
                return startMap;
            }
        }
        throw new GameException("GameStartMap has not be loaded.");
    }

    public static List<LycheeTeamState> getTeamStates(GameContext gameContext) {
        return gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .sorted(Comparator.comparingInt(LycheeTeamState::getPlayerId))
                .collect(Collectors.toList());
    }

    public static GameMapNode findStartNode(GameStartMap map) {
        return map.getNodes()
                .stream()
                .filter(GameMapNode::isStart)
                .findFirst()
                .orElseGet(() -> map.getNodes().stream().findFirst()
                        .orElseThrow(() -> new GameException("Map nodes can't be empty.")));
    }

    public static Optional<GameMapNode> findNode(GameStartMap map, String nodeId) {
        return map.getNodes().stream().filter(node -> Objects.equals(node.getNodeId(), nodeId)).findFirst();
    }

    public static Optional<GameMapEdge> findEdge(GameStartMap map, String fromNodeId, String toNodeId) {
        return map.getEdges().stream().filter(edge -> edge.matches(fromNodeId, toNodeId)).findFirst();
    }

    public static List<ReplayPlayer> toReplayPlayers(GameContext gameContext) {
        Map<Integer, GamePlayerMetadata> metadataMap = new LinkedHashMap<>();
        gameContext.getBeansOfType(GamePlayerMetadata.class).values()
                .forEach(metadata -> metadataMap.put(metadata.getPlayerId(), metadata));
        List<ReplayPlayer> replayPlayers = new ArrayList<>();
        for (LycheeTeamState state : getTeamStates(gameContext)) {
            GamePlayerMetadata metadata = metadataMap.get(state.getPlayerId());
            ReplayPlayer replayPlayer = new ReplayPlayer();
            replayPlayer.setId(state.getPlayerId());
            replayPlayer.setPlayerId(state.getPlayerId());
            replayPlayer.setCamp(state.getCamp().getId());
            replayPlayer.setTeamId(state.getCamp().name());
            replayPlayer.setName(state.getPlayerName());
            replayPlayer.setVersion(metadata == null ? null : metadata.getVersion());
            replayPlayer.setOnline(state.isOnline());
            replayPlayer.setState(state.getState());
            replayPlayer.setCurrentNodeId(state.getCurrentNodeId());
            replayPlayer.setNextNodeId(state.getNextNodeId());
            replayPlayer.setRouteEdgeId(state.getRouteEdgeId());
            replayPlayer.setProgress(state.getMoveProgress());
            replayPlayer.setFreshness(state.getFreshness());
            replayPlayer.setGoodFruit(state.getGoodFruit());
            replayPlayer.setBadFruit(state.getBadFruit());
            replayPlayer.setVerified(state.isVerified());
            replayPlayer.setDelivered(state.isDelivered());
            replayPlayer.setDeliverRound(state.getDeliverRound());
            replayPlayer.setTotalGold(state.getTotalScore());
            replayPlayer.setTotalScore(state.getTotalScore());
            replayPlayer.setScoreDetail(state.getScoreDetail());
            replayPlayers.add(replayPlayer);
        }
        return replayPlayers;
    }

    public static LycheeRuleConfig ruleConfig(GameContext gameContext) {
        return gameContext.getBean(GameConfig.class)
                .map(GameConfig::getLychee)
                .filter(Objects::nonNull)
                .orElseGet(LycheeRuleConfig::new);
    }
}
