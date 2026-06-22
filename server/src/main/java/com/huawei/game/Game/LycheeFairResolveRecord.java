package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 同一争用对象的公平结算账本。
 *
 * <p>只记录真实发生冲突后的胜者，不在普通排序查询时写入，避免日志、快照或无冲突动作影响比赛。</p>
 */
@Getter
@Setter
class LycheeFairResolveRecord {
    /** 账本 key，由结算阶段、对象 key 和无序玩家集合组成。 */
    private String fairKey;

    /** 每名玩家在该对象上的历史先手/胜出次数。 */
    private Map<Integer, Integer> winCounts = new LinkedHashMap<>();

    /** 最近一次胜出的玩家编号。 */
    private int lastWinnerPlayerId;

    /** 最近一次写入账本的回合。 */
    private int lastResolveRound;

    /** 查询指定玩家在当前对象上的历史胜出次数。 */
    int winCountOf(int playerId) {
        return winCounts.getOrDefault(playerId, 0);
    }

    /** 记录一次真实冲突胜者，用于下一次同对象争用时拉平先手权。 */
    void recordWinner(int playerId, int round) {
        winCounts.put(playerId, winCountOf(playerId) + 1);
        lastWinnerPlayerId = playerId;
        lastResolveRound = round;
    }
}
