package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeBountyState {
    /** 悬赏 ID。 */
    private String bountyId;

    /** 悬赏类型。 */
    private String bountyType;

    /** 站点 ID。 */
    private String nodeId;

    /** 归属队伍 ID。 */
    private String ownerTeamId;

    /** 触发原因。 */
    private String triggerReason;

    /** 触发回合。 */
    private int triggerRound;

    /** 冷却结束回合。 */
    private int cooldownUntilRound;

    /** 奖励分数。 */
    private int rewardScore;

    /** 奖励资源类型。 */
    private String rewardResourceType;

    /** 是否生效。 */
    private boolean active = true;

    /** 是否完成。 */
    private boolean completed;

    /** 获胜玩家 ID。 */
    private int winnerPlayerId;
}
