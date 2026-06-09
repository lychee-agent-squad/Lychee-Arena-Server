package com.huawei.game.replay;
import com.huawei.game.Game.LycheeReplayEvent;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
/**
 * @FileName ReplayRound
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayRound {
    private String type = "round";

    private int round;

    private int tick;

    private String phase = "NORMAL";

    private List<LycheeReplayEvent> messages = new ArrayList<>();

    private List<ReplayPlayer> players = new ArrayList<>();

    private Map<String, Integer> scores = new LinkedHashMap<>();
}
