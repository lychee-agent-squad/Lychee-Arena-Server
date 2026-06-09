package com.huawei.game.Game;

import com.huawei.game.model.Position;
import lombok.Getter;
import lombok.Setter;

/**
 * 路线图站点配置。第一版只依赖站点 ID、坐标、起点和终点。
 */
@Getter
@Setter
public class GameMapNode {
    private String nodeId;

    private String name;

    private int x;

    private int y;

    private String nodeType;

    private boolean start;

    private boolean terminal;

    public Position toPosition() {
        return new Position(x, y);
    }
}
