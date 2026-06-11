package com.huawei.game.Game;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedList;
import java.util.List;
/**
 * @FileName GamePlayerMetadata
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GamePlayerMetadata {
    /** 玩家 ID。 */
    private int playerId;

    /** 玩家名称。 */
    private String playerName;

    /** 客户端版本号。 */
    private String version;

    /** 阵营。 */
    private CampType camp = CampType.NONE;

    /** 补给数量。 */
    private int supplies = 100;

    /** 士气。 */
    private int morale;

    /** 是否在线。 */
    private boolean online = false;

    /** 创建对象实例。 */
    public GamePlayerMetadata(int playerId) {
        this.playerId = playerId;
    }
}
