package com.huawei.game.model;

import lombok.Getter;
import lombok.Setter;
import lombok.ToString;

/**
 * @FileName GameReady
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@ToString
public class GameReady {
    /** 玩家 ID。 */
    private int playerId;

    /** 本局比赛唯一标识，必须与 start.matchId 一致。 */
    private String matchId;

    /** ready 所确认的开局回合，当前固定为 1。 */
    private int round;
}
