package com.huawei.game.config;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName PlayerConfig
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class PlayerConfig {
    /** 玩家数量。 */
    private int number = 2;

    /** 主车队数量。 */
    private int heroNumber;

    /** 指定接入玩家 ID 列表。 */
    private int[] joinIds;

    /** 显式指定红方玩家 ID；为 0 时按阵营策略自动分配。 */
    private int redPlayerId;

    /** 显式指定蓝方玩家 ID；为 0 时按阵营策略自动分配。 */
    private int bluePlayerId;
}
