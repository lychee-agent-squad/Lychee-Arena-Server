package com.huawei.game.Game;

import com.huawei.game.model.Position;
import org.springframework.lang.NonNull;
/**
 * @FileName GameMap
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public interface GameMap {
    /**
     * 获取X轴长度
     *
     * @return X轴长度
     */
    int getMaxX();

    /**
     * 获取Y轴长度
     *
     * @return Y轴长度
     */
    int getMaxY();

    /**
     * 加载地图
     *
     * @param map 地图
     */
    void loadMap(GameStartMap map);

    /**
     * 在地图的指定位置创建角色
     *
     * @param position 位置
     * @param roleType 角色
     */
    boolean addRole(Position position, GameRoleType roleType);

    /**
     * 移除指定位置的角色
     *
     * @param position 位置
     */
    boolean removeRole(Position position);

    /**
     * 修改角色的位置
     *
     * @param from 源位置
     * @param to 目标位置
     */
    boolean changePosition(Position from, Position to);

    /**
     * 获取指定位置的角色类型
     *
     * @param position 位置
     * @return 角色类型
     */
    @NonNull
    GameRoleType getRoleType(Position position);

    /**
     * 获取指定坐标的角色类型
     *
     * @param x X坐标
     * @param y Y坐标
     * @return 角色类型
     */
    @NonNull
    GameRoleType getRoleType(int x, int y);

    /**
     * 位置是否有效
     *
     * @param position 指定位置
     * @return 有效返回{@code true}，无效返回{@code false}
     */
    boolean isValid(Position position);

    boolean isValidForHero(Position position);

    /**
     * 寻找可用的位置出生
     *
     * @param birthPosition 出生位置
     * @param maxBirthRange 最大出生位置查找范围
     * @return 可用的出生位置
     */
    default Position findAvailablePosition(Position birthPosition, int maxBirthRange) {
        if (birthPosition == null) {
            throw new GameException("Not config birth position!");
        }
        Position copyPosition = birthPosition.copy();
        GameRoleType roleType = getRoleType(copyPosition);
        if (roleType.isSpace()) {
            return copyPosition;
        }
        int middleX = getMaxX() / 2;
        int middleY = getMaxY() / 2;
        Position middlePosition = new Position(middleX, middleY);
        int range = 1;
        while (range <= maxBirthRange) {
            Position position = copyPosition.shortestFromStartNearTargetSpacePosition(this, middlePosition, range);
            if (position != null) {
                return position;
            }
            range++;
        }
        throw new GameException("Not enough space to birth soldiers!");
    }
}
