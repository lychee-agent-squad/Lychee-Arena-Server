package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

/**
 * @FileName GameStartPlayer
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameStartPlayer {

    /** 玩家 ID。 */
    private Integer playerId;

    /** 阵营。 */
    private Integer camp;

    /** 队伍 ID。 */
    private String teamId;

    /** 名称。 */
    private String name;
}
