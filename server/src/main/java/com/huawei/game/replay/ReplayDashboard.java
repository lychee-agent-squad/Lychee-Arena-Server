package com.huawei.game.replay;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
/**
 * @FileName ReplayDashboard
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class ReplayDashboard {
    private List<ReplayHeroBar> heroBars = new ArrayList<>();

    /**
     * Add ReplayHeroBar
     *
     * @param replayHeroBar the ReplayHeroBar
     */
    public void appendHeroBar(ReplayHeroBar replayHeroBar) {
        Optional.ofNullable(replayHeroBar).ifPresent(heroBars::add);
    }
}
