package com.huawei.game.Game;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.model.GameActions;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * @FileName GameRoundManager
 * @Description 对战回合管理
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Slf4j
@Getter
public class GameRoundManager {
    // <round,<playerId,GameActions>>
    private final Map<Integer, Map<Integer, GameActions>> playerGameActions = new HashMap<>();

    private final AtomicInteger previousRound = new AtomicInteger(0);

    private final AtomicInteger round = new AtomicInteger(1);

    private Map<Integer, Map<Integer, GameActions>> delayActions = new HashMap<>();

    /**
     * 记录每回合客户端是否响应
     */
    private Map<Integer, List<Integer>> clientRoundActionInfos = new HashMap<>();

    /**
     * 记录每一回合inquire时间戳
     */
    private final Map<Integer, Long> roundTimeStampRecord = new HashMap<>();

    /**
     * 记录每个客户端超时回合
     */
    private final Map<Integer, Set<Integer>> timeoutRoundCounter = new HashMap<>();

    /**
     * 检查当前回合是否所有玩家都已经采取了行动
     *
     * @param playerNumber 玩家总数
     * @return 如果当前回合所有玩家都已采取行动，返回true；否则返回false
     */
    public boolean canAction(int playerNumber) {
        return playerGameActions.getOrDefault(this.round.get(), Collections.emptyMap()).size() == playerNumber;
    }

    /**
     * 添加玩家的动作到当前回合
     *
     * @param gameActions 玩家的动作信息
     */
    public void appendActions(GameActions gameActions) {
        appendActionsToRound(gameActions, gameActions.getRound());
    }

    /**
     * 添加玩家的动作到指定回合
     *
     * @param gameActions 玩家的动作信息
     * @param round 待操作回合数
     */
    public void appendActionsToRound(GameActions gameActions, int round) {
        int playerId = gameActions.getPlayerId();
        if (!playerGameActions.containsKey(round)) {
            playerGameActions.put(round, new HashMap<>());
        }

        Map<Integer, GameActions> gameActionsMap = playerGameActions.get(round);
        if (!gameActionsMap.containsKey(playerId)) {
            gameActionsMap.put(playerId, gameActions);
        } else {
            List<RoleAction> roleActions = gameActionsMap.get(playerId).getActions();
            roleActions.addAll(gameActions.getActions());
        }

        if (delayActions.containsKey(round)) {
            Map<Integer, GameActions> integerGameActionsMap = delayActions.get(round);
            if (integerGameActionsMap.containsKey(playerId)) {
                gameActionsMap.get(playerId).getActions().addAll(integerGameActionsMap.get(playerId).getActions());
            }
        }
    }

    public void appendDelayActions(GameActions gameActions, int round) {
        int playerId = gameActions.getPlayerId();
        if (!delayActions.containsKey(round)) {
            delayActions.put(round, new HashMap<>());
        }

        Map<Integer, GameActions> gameActionsMap = delayActions.get(round);
        if (!gameActionsMap.containsKey(playerId)) {
            gameActionsMap.put(playerId, gameActions);
        } else {
            List<RoleAction> roleActions = gameActionsMap.get(playerId).getActions();
            roleActions.addAll(gameActions.getActions());
        }
    }

    /**
     * 获取当前回合的所有玩家动作
     *
     * @return 当前回合的所有玩家动作
     */
    public Map<Integer, GameActions> getCurrentRoundActions() {
        return playerGameActions.getOrDefault(round.get(), Collections.emptyMap());
    }

    /**
     * 进入下一回合，并清除上一回合的动作
     *
     * @return 新的回合编号
     */
    public int nextRound() {
        previousRound.set(round.getAndIncrement());
        // 清除上上回合的动作
        playerGameActions.remove(previousRound.get() - 1);
        return round.get();
    }

    /**
     * 获取当前回合编号
     *
     * @return 当前回合编号
     */
    public int getRound() {
        return round.get();
    }

    /**
     * 重置回合编号为1
     */
    public void reset() {
        round.set(1);
    }

    /**
     * 记录某回合的开始时间戳
     *
     * @param round 要记录时间戳的回合编号
     */
    public void recordTimeStamp(int round) {
        if (roundTimeStampRecord.containsKey(round)) {
            log.info("round time stamp has exist. round : {}", round);
            return;
        }
        roundTimeStampRecord.put(round, System.currentTimeMillis());
    }

    /**
     * 检查当前回合窗口是否已经到期；窗口到期前，即使双方动作到齐也不提前结算。
     *
     * @param gameConfig 游戏配置
     * @return 如果当前回合窗口到期，返回true；否则返回false
     */
    public boolean exceedMaxRoundTime(GameConfig gameConfig) {
        Long roundStartTimeStamp = roundTimeStampRecord.get(round.get());
        if (roundStartTimeStamp == null) {
            log.warn("round {} not exist start time stamp.", round.get());
            return false;
        }
        return (System.currentTimeMillis() - roundStartTimeStamp) > gameConfig.getRuntimeSettings()
                .getRoundMaxTimeout();
    }

    /**
     * 记录某个玩家的超时回合
     *
     * @param playerId 玩家ID
     */
    public void recordTimeout(int playerId) {
        timeoutRoundCounter.computeIfAbsent(playerId, k -> new HashSet<>());
        timeoutRoundCounter.get(playerId).add(getRound());
    }

    /**
     * 获取超时回合数超过最大允许值的玩家列表
     *
     * @param gameConfig 游戏配置
     * @return 超时回合数超过最大允许值的玩家ID列表
     */
    public List<Integer> reachMaxTimeoutRoundPlayers(GameConfig gameConfig) {
        return timeoutRoundCounter.keySet()
                .stream()
                .filter(playerId -> timeoutRoundCounter.get(playerId).size() > gameConfig.getRuntimeSettings()
                        .getMaxTimeoutRound())
                .collect(Collectors.toList());
    }

    /**
     * 记录客户端在某回合的动作信息
     *
     * @param round 回合编号
     * @param playerId 玩家ID
     */
    public void recordClientActionInfo(int round, int playerId) {
        clientRoundActionInfos.computeIfAbsent(round, k -> new ArrayList<>());
        clientRoundActionInfos.get(round).add(playerId);
    }
}
