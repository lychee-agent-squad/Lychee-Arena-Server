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
    private String matchId;

    private String rulesVersion;

    private int round;

    private int tick;

    private String phase = "NORMAL";

    private List<PlayerInquire> players = new LinkedList<>();

    private List<PostStationInquire> postStationInquires = new LinkedList<>();

    private List<LycheeNodeState> nodes = new ArrayList<>();

    private List<GameMapEdge> edges = new ArrayList<>();

    private Map<String, Object> weather = new LinkedHashMap<>();

    private List<LycheeTaskState> tasks = new ArrayList<>();

    private List<LycheeBountyState> bounties = new ArrayList<>();

    private List<Object> contests = new ArrayList<>();

    private List<LycheeReplayEvent> events = new ArrayList<>();

    private List<ActionResult> actionResults = new ArrayList<>();

    private Map<String, Object> scorePreview = new LinkedHashMap<>();
}
