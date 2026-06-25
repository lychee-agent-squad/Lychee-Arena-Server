package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Getter
@Setter
public class LycheeMatchState {
    /** 地图站点列表。 */
    private Map<String, LycheeNodeState> nodes = new LinkedHashMap<>();

    /** 天气事件列表。 */
    private List<LycheeWeatherEvent> weatherEvents = new ArrayList<>();

    /** 进行中的窗口争夺列表。 */
    private List<LycheeContestState> activeContests = new ArrayList<>();

    /** 平局后重复窗口争夺抑制表，value 为抑制截止回合。 */
    private Map<String, Integer> windowDrawSuppressUntilRound = new LinkedHashMap<>();

    private Map<String, Integer> windowDrawCycleResetRound = new LinkedHashMap<>();

    private Set<String> lateResourceContestKeys = new HashSet<>();

    /** 本回合公共对象读条锁快照，key 为任务或资源对象标识。 */
    private Map<String, LycheeObjectProcessLock> objectProcessLocks = new LinkedHashMap<>();

    /** 独占冲突公平账本，包含全局玩家对、阶段玩家对和对象玩家对三层 key。 */
    private Map<String, LycheeFairResolveRecord> fairResolveRecords = new LinkedHashMap<>();

    /** 本结算帧开始时的公开分数预览，key 为阵营名。 */
    private Map<String, Integer> roundStartScorePreview = new LinkedHashMap<>();

    /** 小分队指令列表。 */
    private List<LycheeSquadOrder> squadOrders = new ArrayList<>();

    /** 皇榜任务列表。 */
    private List<LycheeTaskState> tasks = new ArrayList<>();

    /** 皇榜任务刷新补偿账本，key 为路线桶，value 为待补偿任务数量。 */
    private Map<String, Integer> taskRefreshDebtByBucket = new LinkedHashMap<>();

    /** 动态补位任务已生成数量。 */
    private int taskSupplementRefreshCount;

    /** 悬赏列表。 */
    private List<LycheeBountyState> bounties = new ArrayList<>();

    /** 争夺序列号。 */
    private int contestSequence;

    /** 小分队指令序列号。 */
    private int squadOrderSequence;

    /** 任务序列号。 */
    private int taskSequence;

    /** 悬赏序列号。 */
    private int bountySequence;

    /** 宫宴冲刺是否已激活。 */
    private boolean rushActive;

    /** 冲刺触发回合。 */
    private int rushTriggerRound;
}
