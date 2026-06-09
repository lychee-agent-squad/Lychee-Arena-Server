package com.huawei.game.model;

import com.huawei.game.action.RoleAction;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;

/**
 * @FileName GameActions
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class GameActions {
    private String matchId;

    private int playerId;

    private int round;

    /**
     * 服务端因本 Tick 未收到客户端 action 而补的 WAIT。
     * 该标记用于失联计数，避免把超时兜底 WAIT 误当作玩家主动 WAIT。
     */
    private boolean serverGeneratedMissingAction;

    private List<RoleAction> actions = new ArrayList<>();
}
