package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class LycheeRuleSet {
    /** 初始规则配置。 */
    private InitialRules initial = new InitialRules();

    /** 新鲜度规则配置。 */
    private FreshnessRules freshness = new FreshnessRules();

    /** 计分规则配置。 */
    private ScoringRules scoring = new ScoringRules();

    /** 路线基础成本表。 */
    private Map<String, Double> routeCost = new LinkedHashMap<>();

    /** 路线新鲜度损耗表。 */
    private Map<String, Double> routeFreshnessLoss = new LinkedHashMap<>();

    /** 资源库存配置列表。 */
    private List<ResourceStock> resources = new ArrayList<>();

    /** 天气事件配置列表。 */
    private List<WeatherRule> weatherEvents = new ArrayList<>();

    /** 天气生成策略。 */
    private WeatherPolicy weatherPolicy = new WeatherPolicy();

    /** 处理规则配置。 */
    private ProcessRules process = new ProcessRules();

    /** 可处理站点规则列表。 */
    private List<ProcessNodeRule> processNodes = new ArrayList<>();

    /** 设卡规则配置。 */
    private GuardRules guard = new GuardRules();

    /** 强闯规则配置。 */
    private ForcedPassRules forcedPass = new ForcedPassRules();

    /** 窗口争夺规则配置。 */
    private WindowRules window = new WindowRules();

    /** 资源效果表。 */
    private Map<String, ResourceEffect> resourceEffects = new LinkedHashMap<>();

    /** 小分队规则配置。 */
    private SquadRules squad = new SquadRules();

    /** 皇榜任务规则配置。 */
    private TaskRules tasks = new TaskRules();

    /** 悬赏规则配置。 */
    private BountyRules bounty = new BountyRules();

    /** 宫宴冲刺规则配置。 */
    private RushRules rush = new RushRules();

    /** 障碍规则配置。 */
    private ObstacleRules obstacles = new ObstacleRules();

    /** 安全区规则配置。 */
    private SafetyRules safety = new SafetyRules();

    /** 扣分。 */
    private PenaltyRules penalty = new PenaltyRules();

    /** 退赛规则配置。 */
    private RetirementRules retirement = new RetirementRules();

    @Getter
    @Setter
    public static class InitialRules {
        /** 好果数量。 */
        private int goodFruit = 100;

        /** 坏果数量。 */
        private int badFruit;

        /** 荔枝新鲜度。 */
        private double freshness = 100.0D;

        /** 可用小分队数量。 */
        private int squadAvailable = 8;

        /** 设卡行动点。 */
        private int guardActionPoint = 4;
    }

    @Getter
    @Setter
    public static class FreshnessRules {
        /** 阈值列表。 */
        private List<Integer> thresholds = new ArrayList<>();

        /** 处理新鲜度规则逻辑。 */
        public FreshnessRules() {
            thresholds.add(90);
            thresholds.add(80);
            thresholds.add(70);
            thresholds.add(60);
            thresholds.add(50);
            thresholds.add(40);
            thresholds.add(30);
            thresholds.add(20);
            thresholds.add(10);
        }
    }

    @Getter
    @Setter
    public static class ScoringRules {
        /** 送达分数。 */
        private int deliveryScore = 240;

        /** 拿满送达基础分所需的任务分，0 表示不启用送达分参与系数。 */
        private int deliveryScoreFullTaskScore = 180;

        /** 送达基础分最低保底系数。 */
        private double deliveryScoreMinFactor = 0.5D;

        /** 好果分数。 */
        private int goodFruitScore = 180;

        /** 新鲜度分数。 */
        private int freshnessScore = 180;

        /** 时间分。 */
        private int timeScore = 70;

        /** 任务分数上限。 */
        private int taskScoreCap = 180;

        /** 悬赏分数上限。 */
        private int bountyScoreCap = 80;

        /** 未完成任务分数上限。 */
        private int unfinishedTaskScoreCap = 80;

        /** 未送达时悬赏分数上限。 */
        private int unfinishedBountyScoreCap = 25;

        /** 拿满时间分所需的任务分，0 表示不启用任务参与系数。 */
        private int timeScoreFullTaskScore = 90;

        /** 任务分里程碑奖励，key 为任务分门槛，value 为额外奖励。 */
        private Map<String, Integer> taskMilestoneBonuses = new LinkedHashMap<>();

        /** 完成任意破关悬赏后的额外奖励。 */
        private int bountyCompletionBonus = 20;

        public ScoringRules() {
            taskMilestoneBonuses.put("60", 15);
            taskMilestoneBonuses.put("90", 20);
            taskMilestoneBonuses.put("110", 15);
        }
    }

    @Getter
    @Setter
    public static class ResourceStock {
        /** 站点 ID。 */
        private String nodeId;

        /** 资源类型。 */
        private String resourceType;

        /** 数量。 */
        private int count;

        /** 领取回合。 */
        private int claimRound = 2;
    }

    @Getter
    @Setter
    public static class WeatherRule {
        /** 天气事件 ID。 */
        private String weatherId;

        /** 类型标识。 */
        private String type;

        /** 天气作用区域。 */
        private String region = "ALL";

        /** 开始回合。 */
        private int startRound;

        /** 总持续回合数。 */
        private int durationRound;

        /** 新鲜度损耗倍率。 */
        private double freshnessMultiplier = 1.0D;

        /** 路线移动成本倍率表。 */
        private Map<String, Double> routeCostMultiplier = new LinkedHashMap<>();

        /** 处理回合增量表。 */
        private Map<String, Integer> processRoundAdd = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class WeatherPolicy {
        /** 池列表。 */
        private List<String> pool = new ArrayList<>();

        /** 避免连续相同。 */
        private boolean avoidConsecutiveSame = true;

        /** 窗口列表。 */
        private List<WeatherWindow> windows = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class WeatherWindow {
        /** 事件序号。 */
        private int eventIndex;

        /** 开始最小。 */
        private int startMin;

        /** 开始最大。 */
        private int startMax;

        /** 总持续回合数。 */
        private int durationRound = 60;

        /** 预警回合。 */
        private int warningRound = 30;
    }

    @Getter
    @Setter
    public static class ProcessRules {
        /** 领取资源回合。 */
        private int claimResourceRound = 3;

        /** 设置设卡回合。 */
        private int setGuardRound = 4;

        /** 验果宫门回合。 */
        private int verifyGateRound = 6;
    }

    @Getter
    @Setter
    public static class ProcessNodeRule {
        /** 站点 ID。 */
        private String nodeId;

        /** 处理类型。 */
        private String processType;

        /** 处理回合数。 */
        private int processRound;

        /** 是否允许窗口争夺。 */
        private boolean canWindow = true;
    }

    @Getter
    @Setter
    public static class GuardRules {
        /** 基础好果消耗。 */
        private int baseGoodFruitCost = 1;

        /** Base good-fruit cost by effective node type. */
        private Map<String, Integer> baseGoodFruitCostByNodeType = new LinkedHashMap<>();

        /** 基础防御。 */
        private int baseDefense = 2;

        /** 额外防御每好果。 */
        private int extraDefensePerGoodFruit = 2;

        /** 最大设卡每队伍。 */
        private int maxGuardPerTeam = 2;

        /** 风化间隔回合。 */
        private int weatheringIntervalRound = 30;

        /** 风化防御损耗。 */
        private int weatheringDefenseLoss = 1;

        /** 最大防御按站点类型映射表。 */
        private Map<String, Integer> maxDefenseByNodeType = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class ForcedPassRules {
        /** 防御通行税。 */
        private int defenseTax = 5;

        /** 通行税按站点类型映射表。 */
        private Map<String, TaxRule> taxByNodeType = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class TaxRule {
        /** 基础通行税。 */
        private int baseTax;

        /** 上限。 */
        private int cap;
    }

    @Getter
    @Setter
    public static class WindowRules {
        /** 争夺总局数。 */
        private int totalRounds = 3;

        /** 同一争夺对象允许连续平局重试的最大次数，0 表示不限制。 */
        private int maxDrawRepeatsPerObject = 2;

        /** 资源窗口平局后，同一双方/节点/资源重复争夺的抑制回合数，0 表示不抑制。 */
        private int drawRepeatSuppressRound = 18;

        /** 宫门窗口平局后的短抑制回合数，避免必经宫门被长期冻结。 */
        private int gateDrawRepeatSuppressRound = 6;

        /** 克制关系映射表。 */
        private Map<String, List<String>> beats = new LinkedHashMap<>();

        /** 极端平局映射表。 */
        private Map<String, String> extremeTie = new LinkedHashMap<>();

        /** 码头处理类型列表。 */
        private List<String> dockProcessTypes = new ArrayList<>(Arrays.asList(
                "TRANSFER", "BOARD", "WATER_TRANSFER", "PASS_TRANSFER", "PALACE_TRANSFER"));
    }

    @Getter
    @Setter
    public static class ResourceEffect {
        /** 效果类型。 */
        private String effectType;

        /** 新鲜度增加。 */
        private double freshnessAdd;

        /** 总持续回合数。 */
        private int durationRound;

        /** 移动倍率。 */
        private double moveMultiplier = 1.0D;

        /** 新鲜度损耗倍率。 */
        private double freshnessMultiplier = 1.0D;

        /** 码头争夺点数加成。 */
        private int dockContestPointBonus;

        /** Maximum route distance for target-node effects; negative disables the limit. */
        private int maxTargetDistance = 15;
    }

    @Getter
    @Setter
    public static class SquadRules {
        /** 每回合最大动作数。 */
        private int maxActionsPerRound = 1;

        /** 延迟最小回合。 */
        private int delayMinRound = 3;

        /** 延迟除数。 */
        private int delayDivisor = 3;

        /** 延迟最大回合。 */
        private int delayMaxRound = 15;

        /** 山路迷雾探路额外回合。 */
        private int mountainFogScoutExtraRound = 2;

        /** 探路标记持续回合数。 */
        private int scoutMarkerTtlRound = 45;

        /** 探路标记可成功触发次数。 */
        private int scoutMarkerTriggerCount = 1;

        /** 探路标记减少的读条回合数。 */
        private int scoutMarkerProcessReduceRound = 3;

        /** 探路标记生效后的最低读条回合数。 */
        private int scoutMarkerMinProcessRound = 2;

        /** 探路标记可作用的处理类型。 */
        private List<String> scoutMarkerProcessTypes = new ArrayList<>(Arrays.asList(
                "CLAIM_RESOURCE", "CLAIM_TASK", "VERIFY", "VERIFY_GATE",
                "CLEAR_OBSTACLE", "BOARD", "WATER_TRANSFER",
                "TRANSFER", "PASS_TRANSFER", "PALACE_TRANSFER"));

        /** 结算顺序列表。 */
        private List<String> resolveOrder = new ArrayList<>();

        /** 战术映射表。 */
        private Map<String, SquadTacticRule> tactics = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class SquadTacticRule {
        /** 人力消耗。 */
        private int manpowerCost;

        /** 效果类型。 */
        private String effectType;

        /** 防御变化值。 */
        private int defenseDelta;
    }

    @Getter
    @Setter
    public static class TaskRules {
        /** 皇榜任务最大实例数。 */
        private int maxInstances = 15;

        /** 最大激活数量。 */
        private int maxActive = 9;

        /** 动态补位检查间隔回合，0 表示关闭补位检查。 */
        private int supplementCheckIntervalRound;

        /** 低于该活跃任务数时允许动态补位，0 表示不按活跃任务数触发。 */
        private int supplementMinActiveTasks;

        /** 单次动态补位最多生成任务数。 */
        private int maxSupplementTasksPerCheck;

        /** 单局动态补位最多生成任务数。 */
        private int maxSupplementTasks;

        /** 动态补位任务的过期回合偏移。 */
        private int supplementExpireRound;

        /** 距强制冲刺不足该回合数时停止动态补位，0 表示不限制。 */
        private int supplementBeforeRushRoundBuffer;

        /** 任务分补位档位，任一队伍低于最高档时可触发补位。 */
        private List<Integer> catchUpTaskScoreBands = new ArrayList<>();

        /** 最小理论到达回合。 */
        private int minTheoreticalArrivalRound = 10;

        /** 最大理论到达差值回合。 */
        private int maxTheoreticalArrivalDiffRound = 30;

        /** 刷新规则列表。 */
        private List<TaskRefreshRule> refreshes = new ArrayList<>();

        /** 模板列表。 */
        private List<TaskTemplateRule> templates = new ArrayList<>();

        /** 路线任务桶：按路线列出可稳定刷任务的节点。 */
        private Map<String, List<String>> routeTaskBuckets = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class TaskRefreshRule {
        /** 回合号。 */
        private int round;

        /** 数量。 */
        private int count;

        /** 过期回合。 */
        private int expireRound;

        /** 本批刷新使用的路线桶顺序，空表示沿用旧的模板轮询逻辑。 */
        private List<String> routeBuckets = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class TaskTemplateRule {
        /** 任务模板 ID。 */
        private String taskTemplateId;

        /** 名称。 */
        private String name;

        /** 候选站点ID 列表。 */
        private List<String> candidateNodeIds = new ArrayList<>();

        /** 处理类型。 */
        private String processType;

        /** 处理回合数。 */
        private int processRound;

        /** 要求新鲜度。 */
        private double requiredFreshness;

        /** 要求资源类型列表。 */
        private List<String> requiredResourceTypes = new ArrayList<>();

        /** 任务分值。 */
        private int score;
    }

    @Getter
    @Setter
    public static class BountyRules {
        /** 满值防御占据回合。 */
        private int fullDefenseHoldRound = 30;

        /** 同归属占据回合。 */
        private int sameOwnerHoldRound = 60;

        /** 阻挡触发次数。 */
        private int blockTriggerCount = 2;

        /** 关键关隘攻坚触发次数。 */
        private int keyPassCombatTriggerCount = 3;

        /** 冷却回合。 */
        private int cooldownRound = 120;

        /** 随机奖励池列表。 */
        private List<String> randomRewardPool = new ArrayList<>();

        /** 奖励映射表。 */
        private Map<String, BountyRewardRule> rewards = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class BountyRewardRule {
        /** 任务分值。 */
        private int score;

        /** 资源池列表。 */
        private List<String> resourcePool = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class RushRules {
        /** 触发。 */
        private RushTriggerRules trigger = new RushTriggerRules();

        /** 最大战术每队伍。 */
        private int maxTacticsPerTeam = 1;

        /** 战术映射表。 */
        private Map<String, RushTacticRule> tactics = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class RushTriggerRules {
        /** 最小回合。 */
        private int minRound = 390;

        /** 强制回合。 */
        private int forceRound = 450;

        /** 宫门站点ID。 */
        private String gateNodeId = "S14";

        /** 宫门触发切比雪夫距离。 */
        private int gateChebyshevDistance = 15;

        /** 剩余送达回合。 */
        private int remainingDeliveryRound = 60;

        /** 排除触发站点ID 列表。 */
        private List<String> excludedTriggerNodeIds = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class RushTacticRule {
        /** 好果消耗。 */
        private int goodFruitCost;

        /** 坏果消耗。 */
        private int badFruitCost;

        /** 总持续回合数。 */
        private int durationRound;

        /** 移动倍率。 */
        private double moveMultiplier = 1.0D;

        /** 新鲜度损耗倍率。 */
        private double freshnessMultiplier = 1.0D;

        /** 攻坚加成。 */
        private int attackBonus;

        /** 验果回合缩减。 */
        private int verifyRoundReduction;

        /** 最小验果回合。 */
        private int minVerifyRound;

        /** 绑定动作列表。 */
        private List<String> bindActions = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class ObstacleRules {
        /** 类型列表。 */
        private List<String> types = new ArrayList<>();

        /** 清障动作列表。 */
        private List<String> clearActions = new ArrayList<>();

        /** 候选站点ID 列表。 */
        private List<String> candidateNodeIds = new ArrayList<>();

        /** 主车队清障回合。 */
        private int mainClearRound = 6;

        /** 主车队清障好果消耗。 */
        private int mainClearGoodFruitCost = 1;

        /** 清障后非清障方通过该节点时额外支付的回合数。 */
        private int residualPassTaxRound;

        /** 清障残留通行税持续回合数，超过后所有玩家正常通过。 */
        private int residualPassTaxDurationRound;
    }

    @Getter
    @Setter
    public static class SafetyRules {
        /** 安全区域站点ID 列表。 */
        private List<String> safeZoneNodeIds = new ArrayList<>();

        /** 安全区域允许动作列表。 */
        private List<String> safeZoneAllowedActions = new ArrayList<>();

        /** 安全区域禁止动作列表。 */
        private List<String> safeZoneForbiddenActions = new ArrayList<>();

        /** 重新验果站点ID。 */
        private String reverifyNodeId = "S14";
    }

    @Getter
    @Setter
    public static class PenaltyRules {
        /** 免费非法动作次数。 */
        private int illegalFreeCount = 5;

        /** 每次非法动作扣分。 */
        private int illegalPenaltyPerAction = 1;

        /** 非法动作扣分上限。 */
        private int illegalPenaltyCap = 20;

        /** 送达后每次动作扣分。 */
        private int postDeliverPenaltyPerAction = 5;

        /** 送达后扣分上限。 */
        private int postDeliverPenaltyCap = 30;

        /** 送达后扣分动作列表。 */
    }

    @Getter
    @Setter
    public static class RetirementRules {
        /** 预警后缺失回合。 */
        private int warningAfterMissingRounds = 10;

        /** 退赛后缺失回合。 */
        private int retireAfterMissingRounds = 60;
    }
}
