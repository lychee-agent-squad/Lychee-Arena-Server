package com.huawei.game.replay;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
/**
 * @FileName ReplayHeroSkill
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@NoArgsConstructor
@Builder(builderClassName = "Builder")
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReplayHeroSkill {
    private int id;

    private String name;

    private String desc;

    private int cd;

    private int cdRemainRound;
}
