package com.huawei.game.replay;
import com.huawei.game.action.ActionType;
import com.huawei.game.model.Position;
import lombok.Getter;
import lombok.Setter;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
/**
 * @FileName ReplayObject
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayObject {
    private int id;

    private boolean dead;

    private int roleId;

    private int maxLife;

    private int life;

    private Position position;

    /**
     * 附加状态,包括技能状态
     */
    private Set<String> status = new HashSet<>();

    private ActionType action;

    /**
     * 复活回合数
     */
    private int reviveRound;

    private int skillId;

    private Position attackPosition;

    private int bowmen;

    private int shieldmen;

    private List<Position> attackList;

    private int camp;
}
