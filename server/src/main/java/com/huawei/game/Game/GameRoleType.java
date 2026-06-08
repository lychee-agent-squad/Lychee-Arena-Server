package com.huawei.game.Game;
import lombok.Getter;

import org.apache.commons.lang3.StringUtils;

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

    public static String getRoleTypeFromValue(int roleId) {
        if (roleId >= 40 && roleId <= 42) {
            return "GENERAL";
        } else if (roleId >= 43 && roleId <= 45) {
            return "COMMANDER";
        } else if (roleId >= 46 && roleId <= 48) {
            return "COUNSELOR";
        }
        return StringUtils.EMPTY;
    }

    public static GameRoleType fromValue(int roleId) {
        return codeTypes.getOrDefault(String.valueOf(roleId), MOUNTAIN);
    }

    public boolean isHero() {
        return value >= 40 && value <= 48;
    }

    public boolean isSoldier() {
        return value >= 7 && value <= 8;
    }

    public boolean isBase() {
        return GameRoleType.BASE_BLUE == this || GameRoleType.BASE_RED == this;
    }

    public boolean isBuildings() {
        return isBaseOrCity() || GameRoleType.FLAG == this;
    }

    public boolean isBaseOrCity() {
        return GameRoleType.BASE_BLUE == this || GameRoleType.BASE_RED == this|| GameRoleType.SMALL_CITY == this || GameRoleType.MIDDLE_CITY == this
                || GameRoleType.BIG_CITY == this;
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

    public boolean isMovable() {
        return !(isStatic() || isBaseOrCity());
    }

    /**
     * 是否是敌对角色
     *
     * @return 小分队或主车队为敌对角色
     */
    public boolean isHostile() {
        return isSoldier() || isHero() || isBaseOrCity();
    }
}
