package com.huawei.game.replay;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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

    private Set<ReplayMessage> messages = new LinkedHashSet<>();

    private List<ReplayPlayer> players = new ArrayList<>();
}
