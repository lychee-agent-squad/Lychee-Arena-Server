package com.huawei.game.Game;

import lombok.Getter;

import java.util.ArrayList;
import java.util.List;

/**
 * 当前 Tick 产生的公开事件，回放和下一帧状态都可以复用。
 */
@Getter
public class LycheeRoundEvents {
    /** 事件列表。 */
    private final List<LycheeReplayEvent> events = new ArrayList<>();

    /** 处理增加逻辑。 */
    public void add(LycheeReplayEvent event) {
        events.add(event);
    }
}
