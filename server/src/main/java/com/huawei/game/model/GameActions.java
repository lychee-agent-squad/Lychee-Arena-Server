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
    private int playerId;

    private int round;

    private List<RoleAction> actions = new ArrayList<>();
}
