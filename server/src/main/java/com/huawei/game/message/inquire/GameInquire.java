package com.huawei.game.message.inquire;
import com.huawei.game.Game.GameMapEdge;
import com.huawei.game.Game.LycheeBountyState;
import com.huawei.game.Game.LycheeNodeState;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeTaskState;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
/**
 * @FileName GameInquire
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameInquire {
    /** 对战 ID。 */
    private String matchId;

    /** 规则版本号。 */
    private String rulesVersion;

    /** 回合号。 */
    private int round;

    /** 帧序号。 */
    private int tick;

    /** 当前阶段。 */
    private String phase = "NORMAL";

    /** 玩家列表。 */
    private List<PlayerInquire> players = new LinkedList<>();

    /** 地图站点列表。 */
    private List<LycheeNodeState> nodes = new ArrayList<>();

    /** 地图路线边列表。 */
    private List<GameMapEdge> edges = new ArrayList<>();

    /** 天气信息映射表。 */
    private Map<String, Object> weather = new LinkedHashMap<>();

    /** 皇榜任务列表。 */
    private List<LycheeTaskState> tasks = new ArrayList<>();

    /** 悬赏列表。 */
    private List<LycheeBountyState> bounties = new ArrayList<>();

    /** 窗口争夺列表。 */
    private List<Object> contests = new ArrayList<>();

    /** 事件列表。 */
    private List<LycheeReplayEvent> events = new ArrayList<>();

    /** 动作结果列表。 */
    private List<ActionResult> actionResults = new ArrayList<>();

    /** 分数预览映射表。 */
    private Map<String, Object> scorePreview = new LinkedHashMap<>();

    /** Client debug metadata and optional authoritative snapshots. */
    private Map<String, Object> debug = new LinkedHashMap<>();
}
