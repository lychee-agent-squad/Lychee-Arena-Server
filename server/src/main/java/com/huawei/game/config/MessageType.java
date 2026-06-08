package com.huawei.game.config;
import lombok.Getter;
/**
 * @FileName MessageType
 * @Description 消息类型
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
public enum MessageType {

    // TODO
    ROUND,
    SMALL_CITY_DEAD("关隘被攻取"),
    MIDDLE_CITY_DEAD("驿站被攻取"),
    BIG_CITY_DEAD("御前急令点"),
    STRONGHOLD_OCCUPIED("宫门点"),
    STRONGHOLD_START("码头"),
    HERO_GOT_FIRST_BLOOD("限时过关"),
    GENERAL_HERO_KILLED,
    GENERAL_HERO_KILLED_BY_NEUTRAL,
    GENERAL_TITLED_HERO_KILLED,
    HERO_GOT_DOUBLE_KILL("比鲜验收"),
    HERO_GOT_TRIPLE_KILL("清障急令"),
    HERO_GOT_RAMPAGE("争柜急令");

    private final String title;

    MessageType() {
        this("");
    }

    MessageType(String title) {
        this.title = title;
    }
}
