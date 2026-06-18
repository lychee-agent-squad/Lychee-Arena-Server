package com.huawei.game.client;

import com.huawei.game.Game.GameBattlefield;
import com.huawei.game.Game.GameContext;
import com.huawei.game.Game.GameException;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.GameMapNode;
import com.huawei.game.Game.GamePlayerMetadata;
import com.huawei.game.Game.GameRoundManager;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.LycheeGameRoleKeeper;
import com.huawei.game.Game.LycheeTeamState;
import com.huawei.game.action.ActionType;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.PlayerConfig;
import com.huawei.game.model.GameActions;
import lombok.extern.slf4j.Slf4j;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.Consumer;

@Slf4j
public final class LocalOpponentClient {
    public static final LocalOpponentClient INSTANCE = new LocalOpponentClient();

    private static final int DEFAULT_LOCAL_OPPONENT_PLAYER_ID = 2002;

    private static final int FALLBACK_LOCAL_OPPONENT_PLAYER_ID = 1001;

    private static final Consumer<String> LOCAL_OPPONENT_CONSUMER = ignored -> {
    };

    private LocalOpponentClient() {
    }

    public void registerIfNeeded(GameContext gameContext, Map<Integer, Consumer<String>> messageConsumers,
                                 int realPlayerId) {
        LocalOpponentMode mode = localOpponentMode(gameContext);
        if (!mode.enabled()) {
            return;
        }
        int localPlayerId = resolveLocalOpponentPlayerId(gameContext, realPlayerId);
        if (localPlayerId == realPlayerId) {
            throw new GameException("Local opponent playerId conflicts with real player: " + realPlayerId);
        }
        if (gameContext.getBean(GamePlayerMetadata.class, localPlayerId).isPresent()) {
            return;
        }

        GamePlayerMetadata metadata = new GamePlayerMetadata(localPlayerId);
        metadata.setPlayerName("Local-" + mode.cliValue());
        metadata.setVersion("local-" + mode.cliValue());
        gameContext.putBean(localPlayerId, metadata);
        messageConsumers.putIfAbsent(localPlayerId, LOCAL_OPPONENT_CONSUMER);
        log.info("local opponent registered, mode={}, playerId={}, realPlayerId={}", mode, localPlayerId, realPlayerId);
    }

    public void readyIfNeeded(GameContext gameContext, Map<Integer, Consumer<String>> messageConsumers,
                              int realPlayerId) {
        LocalOpponentMode mode = localOpponentMode(gameContext);
        if (!mode.enabled()) {
            return;
        }
        int localPlayerId = resolveLocalOpponentPlayerId(gameContext, realPlayerId);
        gameContext.getBean(GamePlayerMetadata.class, localPlayerId).ifPresent(metadata -> metadata.setOnline(true));
        gameContext.getBean(LycheeTeamState.class, localPlayerId).ifPresent(state -> state.setOnline(true));
        messageConsumers.putIfAbsent(localPlayerId, LOCAL_OPPONENT_CONSUMER);
        log.info("local opponent auto ready, mode={}, playerId={}", mode, localPlayerId);
    }

    public void appendActionIfNeeded(GameContext gameContext, GameRoundManager roundManager, int realPlayerId) {
        LocalOpponentMode mode = localOpponentMode(gameContext);
        if (!mode.enabled()) {
            return;
        }
        int localPlayerId = resolveLocalOpponentPlayerId(gameContext, realPlayerId);
        if (roundManager.hasActions(roundManager.getRound(), localPlayerId)) {
            return;
        }
        if (!gameContext.getRequiredBean(GameBattlefield.class).getGamePlayers().containsKey(localPlayerId)) {
            return;
        }

        GameActions localActions = new GameActions();
        localActions.setMatchId(gameContext.getRequiredBean(GameConfig.class).getMatchId());
        localActions.setPlayerId(localPlayerId);
        localActions.setRound(roundManager.getRound());
        RoleAction action = localOpponentAction(gameContext, mode, localPlayerId);
        if (action != null) {
            localActions.getActions().add(action);
        }
        roundManager.appendActions(localActions);
        log.info("local opponent action appended, mode={}, playerId={}, round={}, action={}",
                mode, localPlayerId, localActions.getRound(), action == null ? "HEARTBEAT" : action.getAction());
    }

    private LocalOpponentMode localOpponentMode(GameContext gameContext) {
        return LocalOpponentMode.from(gameContext.getRequiredBean(GameConfig.class).getLocalOpponent());
    }

    private int resolveLocalOpponentPlayerId(GameContext gameContext, int realPlayerId) {
        PlayerConfig playerConfig = gameContext.getRequiredBean(GameConfig.class).getPlayer();
        if (playerConfig != null && playerConfig.getJoinIds() != null && playerConfig.getJoinIds().length == 2) {
            if (playerConfig.getJoinIds()[0] == realPlayerId) {
                return playerConfig.getJoinIds()[1];
            }
            if (playerConfig.getJoinIds()[1] == realPlayerId) {
                return playerConfig.getJoinIds()[0];
            }
        }
        return realPlayerId == DEFAULT_LOCAL_OPPONENT_PLAYER_ID
                ? FALLBACK_LOCAL_OPPONENT_PLAYER_ID
                : DEFAULT_LOCAL_OPPONENT_PLAYER_ID;
    }

    private RoleAction localOpponentAction(GameContext gameContext, LocalOpponentMode mode, int localPlayerId) {
        if (mode == LocalOpponentMode.WAIT) {
            return localWaitAction();
        }
        if (mode == LocalOpponentMode.BASELINE) {
            return localBaselineAction(gameContext, localPlayerId);
        }
        return null;
    }

    private RoleAction localWaitAction() {
        return RoleAction.builder()
                .action(ActionType.WAIT)
                .systemGenerated(true)
                .build();
    }

    private RoleAction localBaselineAction(GameContext gameContext, int localPlayerId) {
        LycheeTeamState state = gameContext.getBean(LycheeTeamState.class, localPlayerId).orElse(null);
        if (state == null || state.isRetired() || state.isDelivered()) {
            return localWaitAction();
        }
        if (state.getProcessRemainingRound() > 0) {
            return null;
        }
        if (state.getRouteEdgeId() != null && state.getNextNodeId() != null) {
            return null;
        }

        String currentNodeId = state.getCurrentNodeId();
        if (currentNodeId == null) {
            return localWaitAction();
        }
        GameStartMap map = LycheeGameRoleKeeper.getStartMap(gameContext);
        String finishNodeId = findFirstNodeIdByType(map, "FINISH");
        String gateNodeId = findFirstNodeIdByType(map, "GATE");
        if (finishNodeId != null && finishNodeId.equals(currentNodeId) && state.isVerified()) {
            return RoleAction.builder()
                    .action(ActionType.DELIVER)
                    .systemGenerated(true)
                    .build();
        }
        if (gateNodeId != null && gateNodeId.equals(currentNodeId) && !state.isVerified()) {
            return RoleAction.builder()
                    .action(ActionType.VERIFY_GATE)
                    .systemGenerated(true)
                    .build();
        }

        String targetNodeId = state.isVerified() ? finishNodeId : gateNodeId;
        if (targetNodeId == null) {
            targetNodeId = finishNodeId;
        }
        String nextNodeId = nextNodeOnShortestPath(map, currentNodeId, targetNodeId);
        if (nextNodeId == null || nextNodeId.equals(currentNodeId)) {
            return localWaitAction();
        }
        return RoleAction.builder()
                .action(ActionType.MOVE)
                .targetNodeId(nextNodeId)
                .systemGenerated(true)
                .build();
    }

    private String findFirstNodeIdByType(GameStartMap map, String type) {
        if (map == null || map.getNodes() == null) {
            return null;
        }
        return map.getNodes().stream()
                .filter(node -> type.equalsIgnoreCase(Objects.toString(node.getType(), "")))
                .map(GameMapNode::getNodeId)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);
    }

    private String nextNodeOnShortestPath(GameStartMap map, String fromNodeId, String targetNodeId) {
        if (map == null || fromNodeId == null || targetNodeId == null || Objects.equals(fromNodeId, targetNodeId)) {
            return null;
        }
        Map<String, String> previous = new HashMap<>();
        Map<String, Integer> distance = new HashMap<>();
        Set<String> visited = new HashSet<>();
        PriorityQueue<String> queue = new PriorityQueue<>(
                Comparator.comparingInt(nodeId -> distance.getOrDefault(nodeId, Integer.MAX_VALUE)));
        distance.put(fromNodeId, 0);
        queue.add(fromNodeId);

        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (!visited.add(current)) {
                continue;
            }
            if (Objects.equals(current, targetNodeId)) {
                break;
            }
            int currentDistance = distance.getOrDefault(current, Integer.MAX_VALUE);
            for (GameMapEdge edge : Optional.ofNullable(map.getEdges()).orElse(Collections.emptyList())) {
                String next = adjacentNode(edge, current);
                if (next == null) {
                    continue;
                }
                int edgeDistance = Math.max(1, edge.getDistance());
                int candidate = currentDistance + edgeDistance;
                if (candidate < distance.getOrDefault(next, Integer.MAX_VALUE)) {
                    distance.put(next, candidate);
                    previous.put(next, current);
                    queue.add(next);
                }
            }
        }

        if (!previous.containsKey(targetNodeId)) {
            return null;
        }
        String step = targetNodeId;
        String parent = previous.get(step);
        while (parent != null && !Objects.equals(parent, fromNodeId)) {
            step = parent;
            parent = previous.get(step);
        }
        return parent == null ? null : step;
    }

    private String adjacentNode(GameMapEdge edge, String currentNodeId) {
        if (edge == null || currentNodeId == null) {
            return null;
        }
        if (currentNodeId.equals(edge.getFromNodeId())) {
            return edge.getToNodeId();
        }
        if (edge.isBidirectional() && currentNodeId.equals(edge.getToNodeId())) {
            return edge.getFromNodeId();
        }
        return null;
    }
}
