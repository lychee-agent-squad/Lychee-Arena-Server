package com.huawei.game.Game;

import com.huawei.game.model.GameActions;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * 将玩家身份顺序与规则结算顺序解耦。
 */
public interface ResolveOrderPolicy {
    /** 按玩家 ID 输出稳定快照顺序，仅用于展示、日志、回放和 diff。 */
    List<LycheeTeamState> teamsInIdentityOrderForSnapshot(GameContext gameContext);

    /** 按指定规则阶段输出公平结算顺序。 */
    List<LycheeTeamState> teamsInResolveOrder(GameContext gameContext, ResolvePhase phase, int round);

    /** 按指定规则阶段和对象输出公平结算顺序。 */
    List<LycheeTeamState> teamsInResolveOrder(GameContext gameContext, ResolvePhase phase, int round, String objectKey);

    /** 按玩家 ID 输出稳定快照顺序，仅用于展示、日志、回放和 diff。 */
    List<Integer> playerIdsInIdentityOrderForSnapshot(Collection<Integer> playerIds);

    /** 按指定规则阶段输出公平玩家顺序。 */
    List<Integer> playerIdsInResolveOrder(GameContext gameContext, Collection<Integer> playerIds,
                                          ResolvePhase phase, int round);

    /** 按指定规则阶段和对象输出公平玩家顺序。 */
    List<Integer> playerIdsInResolveOrder(GameContext gameContext, Collection<Integer> playerIds,
                                          ResolvePhase phase, int round, String objectKey);

    /** 按同对象冲突账本输出公平玩家顺序，仅用于真实争用对象的先手裁决。 */
    List<Integer> playerIdsInFairConflictOrder(GameContext gameContext, Collection<Integer> playerIds,
                                               ResolvePhase phase, int round, String objectKey);

    /** 记录同对象真实冲突胜者，用于后续重复争用时抵消固定节奏偏置。 */
    void recordFairConflictWinner(GameContext gameContext, Collection<Integer> playerIds,
                                  ResolvePhase phase, int round, String objectKey, int winnerPlayerId);

    /** 按玩家 ID 输出稳定动作快照顺序，仅用于展示、日志、回放和 diff。 */
    List<GameActions> actionsInIdentityOrderForSnapshot(Map<Integer, GameActions> actionsByPlayerId);

    /** 按指定规则阶段输出公平动作结算顺序。 */
    List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionsByPlayerId,
                                            ResolvePhase phase, int round);

    /** 按指定规则阶段和对象输出公平动作结算顺序。 */
    List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionsByPlayerId,
                                            ResolvePhase phase, int round, String objectKey);
}
