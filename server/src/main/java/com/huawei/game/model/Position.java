package com.huawei.game.model;
import com.huawei.game.Game.*;
import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
/**
 * @FileName Position
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
@EqualsAndHashCode
@NoArgsConstructor
@AllArgsConstructor
public class Position {
    private int x;

    private int y;

    @Override
    public String toString() {
        return String.format(Locale.ENGLISH, "(%d,%d)", x, y);
    }

    public Position copy() {
        return new Position(x, y);
    }

    public List<Position> nearPositions() {
        return nearPositions(1);
    }

    public List<Position> nearPositions(int distance) {
        List<Position> positions = new ArrayList<>();
        int start = -1 * distance;
        for (int i = start; i <= distance; i++) {
            for (int j = start; j <= distance; j++) {
                if (i == 0 && j == 0) {
                    continue;
                }
                positions.add(new Position(x + i, y + j));
            }
        }
        return positions;
    }

    public Position shortestFromStartNearTargetSpacePosition(GameMap gameMap, Position start) {
        return shortestFromStartNearTargetSpacePosition(gameMap, start, 1);
    }

    public Position shortestFromStartNearTargetSpacePosition(GameMap gameMap, Position start, int distance) {
        return nearSpacePositions(gameMap, distance).stream()
                .min(Comparator.comparingDouble(start::distanceOfEuclidean))
                .orElse(null);
    }

    public List<Position> nearSpacePositions(GameMap gameMap) {
        return nearSpacePositions(gameMap, 1);
    }

    public List<Position> nearSpacePositions(GameMap gameMap, int distance) {
        List<Position> positions = new ArrayList<>();
        int start = -1 * distance;
        for (int i = start; i <= distance; i++) {
            for (int j = start; j <= distance; j++) {
                if (i == 0 && j == 0) {
                    continue;
                }
                Position position = new Position(x + i, y + j);
                if (!gameMap.isValid(position)) {
                    continue;
                }
                GameRoleType roleType = gameMap.getRoleType(position);
                if (roleType.isSpace()) {
                    positions.add(position);
                }
            }
        }
        positions.sort(Comparator.comparingInt(Position::hashCode));
        return positions;
    }

    public Position shortestNearNonSpacePosition(GameMap gameMap, Position start) {
        return shortestNearNonSpacePosition(gameMap, start, 1);
    }

    public Position shortestNearNonSpacePosition(GameMap gameMap, Position start, int distance) {
        return nearNonSpaceAndNonStaticPositions(gameMap, distance).stream()
                .min(Comparator.comparingDouble(start::distanceOfEuclidean))
                .orElse(null);
    }

    public List<Position> nearNonSpaceAndNonStaticPositions(GameMap gameMap) {
        return nearNonSpaceAndNonStaticPositions(gameMap, 1);
    }

    public List<Position> nearNonSpaceAndNonStaticPositions(GameMap gameMap, int distance) {
        List<Position> positions = new ArrayList<>();
        int start = -1 * distance;
        for (int i = start; i <= distance; i++) {
            for (int j = start; j <= distance; j++) {
                if (i == 0 && j == 0) {
                    continue;
                }
                Position position = new Position(x + i, y + j);
                if (!gameMap.isValid(position)) {
                    continue;
                }
                GameRoleType roleType = gameMap.getRoleType(position);
                if (!roleType.isSpace() && !roleType.isStatic()) {
                    positions.add(position);
                }
            }
        }
        return positions;
    }

    public int distance(Position target) {
        if (target == null) {
            return Integer.MAX_VALUE;
        }
        return Math.max(Math.abs(x - target.x), Math.abs(y - target.y));
    }

    public double distanceOfEuclidean(Position target) {
        if (target == null) {
            return Integer.MAX_VALUE;
        }
        return Math.sqrt(Math.pow(x - target.x, 2) + Math.pow(y - target.y, 2));
    }

    @Override
    public boolean equals(Object o) {
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        Position position = (Position) o;
        return x == position.x && y == position.y;
    }
}
