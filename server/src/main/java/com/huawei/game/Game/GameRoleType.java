package com.huawei.game.Game;
import lombok.Getter;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
/**
 * @FileName GameRoleType
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
public enum GameRoleType {
    SPACE("0", 0),
    MOUNTAIN("1", 1),
    WATER("2", 2),
    FLAG("3", 3),
    BASE_RED("5", 5),
    BASE_BLUE("6", 6),
    SMALL_CITY("50", 50),
    MIDDLE_CITY("51", 51),
    BIG_CITY("52", 52),
    // 节点编码
    LVBU("40", 40),
    ZHAOYUN("41", 41),
    GUANYU("42", 42),
    LIUBEI("43", 43),
    CAOCAO("44", 44),
    SUNQUAN("45", 45),
    ZHUGELIANG("46", 46),
    SIMAYI("47", 47),
    ZHOUYU("48", 48),

    // TODO 路线编码

    // 弓兵
    BOWMEN("7", 7),
    // 盾兵
    SHIELDMEN("8", 8);



    private static final Map<String, GameRoleType> codeTypes = new HashMap<>();

    static {
        Arrays.stream(GameRoleType.values()).forEach(type -> codeTypes.put(type.code, type));
    }

    private final String code;

    private final int value;

    GameRoleType(String code, int value) {
        this.code = code;
        this.value = value;
    }

    public static GameRoleType fromCode(String code) {
        return codeTypes.getOrDefault(code, MOUNTAIN);
    }

    public boolean isCity() {
        return GameRoleType.SMALL_CITY == this || GameRoleType.MIDDLE_CITY == this || GameRoleType.BIG_CITY == this;
    }

    public boolean isSpace() {
        return this == SPACE;
    }

    public boolean isStatic() {
        return this == WATER || this == MOUNTAIN ;
    }
}
