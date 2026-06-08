package com.huawei.game.replay;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
/**
 * @FileName ReplayHeroBar
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReplayHeroBar {
    private int id;

    private String role;

    private int roleId;

    private String name;

    private int life;

    private int maxLife;

    private boolean dead;

    /**
     * 复活回合数
     */
    private int reviveRound;

    /**
     * 弓兵
     */
    private int bowmen;

    /**
     * 盾兵
     */
    private int shieldmen;

    private List<ReplayHeroSkill> skills = new ArrayList<>();
}
