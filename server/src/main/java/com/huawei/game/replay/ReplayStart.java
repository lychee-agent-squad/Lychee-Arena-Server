package com.huawei.game.replay;
import com.huawei.game.Game.GameStartMap;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
/**
 * @FileName ReplayStart
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayStart {
    private String type = "start";

    private GameStartMap map;

    private List<ReplayPlayer> players = new ArrayList<>();

    private int mapId;
}
