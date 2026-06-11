package com.huawei.game.replay;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeBountyState;
import com.huawei.game.Game.LycheeContestState;
import com.huawei.game.Game.LycheeNodeState;
import com.huawei.game.Game.LycheeTaskState;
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
    /** 类型标识。 */
    private String type = "round";

    /** 回合号。 */
    private int round;

    /** 帧序号。 */
    private int tick;

    /** 当前阶段。 */
    private String phase = "NORMAL";

    /** 回放消息列表。 */
    private List<LycheeReplayEvent> messages = new ArrayList<>();

    /** 玩家列表。 */
    private List<ReplayPlayer> players = new ArrayList<>();

    /** 地图站点列表。 */
    private List<LycheeNodeState> nodes = new ArrayList<>();

    /** 天气信息映射表。 */
    private Map<String, Object> weather = new LinkedHashMap<>();

    /** 皇榜任务列表。 */
    private List<LycheeTaskState> tasks = new ArrayList<>();

    /** 悬赏列表。 */
    private List<LycheeBountyState> bounties = new ArrayList<>();

    /** 窗口争夺列表。 */
    private List<LycheeContestState> contests = new ArrayList<>();

    /** 玩家分数表。 */
    private Map<String, Integer> scores = new LinkedHashMap<>();
}
