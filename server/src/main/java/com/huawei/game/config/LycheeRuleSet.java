package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class LycheeRuleSet {
    private InitialRules initial = new InitialRules();

    private FreshnessRules freshness = new FreshnessRules();

    private ScoringRules scoring = new ScoringRules();

    private Map<String, Double> routeCost = new LinkedHashMap<>();

    private Map<String, Double> routeFreshnessLoss = new LinkedHashMap<>();

    private List<ResourceStock> resources = new ArrayList<>();

    private List<WeatherRule> weatherEvents = new ArrayList<>();

    private WeatherPolicy weatherPolicy = new WeatherPolicy();

    private ProcessRules process = new ProcessRules();

    private List<ProcessNodeRule> processNodes = new ArrayList<>();

    private GuardRules guard = new GuardRules();

    private ForcedPassRules forcedPass = new ForcedPassRules();

    private WindowRules window = new WindowRules();

    private Map<String, ResourceEffect> resourceEffects = new LinkedHashMap<>();

    private SquadRules squad = new SquadRules();

    private TaskRules tasks = new TaskRules();

    private BountyRules bounty = new BountyRules();

    private RushRules rush = new RushRules();

    private ObstacleRules obstacles = new ObstacleRules();

    private SafetyRules safety = new SafetyRules();

    private PenaltyRules penalty = new PenaltyRules();

    private RetirementRules retirement = new RetirementRules();

    @Getter
    @Setter
    public static class InitialRules {
        private int goodFruit = 100;

        private int badFruit;

        private double freshness = 100.0D;

        private int squadAvailable = 8;

        private int guardActionPoint = 4;
    }

    @Getter
    @Setter
    public static class FreshnessRules {
        private List<Integer> thresholds = new ArrayList<>();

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
        private int deliveryScore = 300;

        private int goodFruitScore = 220;

        private int freshnessScore = 220;

        private int timeScore = 140;

        private int taskScoreCap = 80;

        private int bountyScoreCap = 40;

        private int unfinishedTaskScoreCap = 40;
    }

    @Getter
    @Setter
    public static class ResourceStock {
        private String nodeId;

        private String resourceType;

        private int count;

        private int claimRound = 3;
    }

    @Getter
    @Setter
    public static class WeatherRule {
        private String weatherId;

        private String type;

        private int startRound;

        private int durationRound;

        private double freshnessMultiplier = 1.0D;

        private Map<String, Double> routeCostMultiplier = new LinkedHashMap<>();

        private Map<String, Integer> processRoundAdd = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class WeatherPolicy {
        private List<String> pool = new ArrayList<>();

        private boolean avoidConsecutiveSame = true;

        private List<WeatherWindow> windows = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class WeatherWindow {
        private int eventIndex;

        private int startMin;

        private int startMax;

        private int durationRound = 60;

        private int warningRound = 30;
    }

    @Getter
    @Setter
    public static class ProcessRules {
        private int claimResourceRound = 3;

        private int setGuardRound = 4;

        private int verifyGateRound = 6;
    }

    @Getter
    @Setter
    public static class ProcessNodeRule {
        private String nodeId;

        private String processType;

        private int processRound;

        private boolean canWindow = true;
    }

    @Getter
    @Setter
    public static class GuardRules {
        private int baseGoodFruitCost = 1;

        private int baseDefense = 2;

        private int extraDefensePerGoodFruit = 2;

        private int maxGuardPerTeam = 2;

        private int weatheringIntervalRound = 30;

        private int weatheringDefenseLoss = 1;

        private Map<String, Integer> maxDefenseByNodeType = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class ForcedPassRules {
        private int defenseTax = 5;

        private Map<String, TaxRule> taxByNodeType = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class TaxRule {
        private int baseTax;

        private int cap;
    }

    @Getter
    @Setter
    public static class WindowRules {
        private int totalRounds = 3;

        private Map<String, List<String>> beats = new LinkedHashMap<>();

        private Map<String, String> extremeTie = new LinkedHashMap<>();

        private List<String> dockProcessTypes = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class ResourceEffect {
        private String effectType;

        private double freshnessAdd;

        private int durationRound;

        private double moveMultiplier = 1.0D;

        private double freshnessMultiplier = 1.0D;

        private int dockContestPointBonus;
    }

    @Getter
    @Setter
    public static class SquadRules {
        private int maxActionsPerRound = 1;

        private int delayMinRound = 3;

        private int delayDivisor = 3;

        private int delayMaxRound = 15;

        private int mountainFogScoutExtraRound = 3;

        private List<String> resolveOrder = new ArrayList<>();

        private Map<String, SquadTacticRule> tactics = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class SquadTacticRule {
        private int manpowerCost;

        private String effectType;

        private int defenseDelta;
    }

    @Getter
    @Setter
    public static class TaskRules {
        private int maxInstances = 8;

        private int maxActive = 3;

        private int minTheoreticalArrivalRound = 10;

        private int maxTheoreticalArrivalDiffRound = 20;

        private List<TaskRefreshRule> refreshes = new ArrayList<>();

        private List<TaskTemplateRule> templates = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class TaskRefreshRule {
        private int round;

        private int count;

        private int expireRound;

        private boolean rush;
    }

    @Getter
    @Setter
    public static class TaskTemplateRule {
        private String taskTemplateId;

        private String name;

        private List<String> candidateNodeIds = new ArrayList<>();

        private String processType;

        private int processRound;

        private double requiredFreshness;

        private List<String> requiredResourceTypes = new ArrayList<>();

        private int score;
    }

    @Getter
    @Setter
    public static class BountyRules {
        private int fullDefenseHoldRound = 30;

        private int sameOwnerHoldRound = 60;

        private int blockTriggerCount = 2;

        private int keyPassCombatTriggerCount = 3;

        private int cooldownRound = 120;

        private List<String> randomRewardPool = new ArrayList<>();

        private Map<String, BountyRewardRule> rewards = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class BountyRewardRule {
        private int score;

        private List<String> resourcePool = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class RushRules {
        private RushTriggerRules trigger = new RushTriggerRules();

        private int maxTacticsPerTeam = 1;

        private Map<String, RushTacticRule> tactics = new LinkedHashMap<>();
    }

    @Getter
    @Setter
    public static class RushTriggerRules {
        private int minRound = 390;

        private int forceRound = 450;

        private String gateNodeId = "S14";

        private int gateChebyshevDistance = 15;

        private int remainingDeliveryRound = 60;

        private List<String> excludedTriggerNodeIds = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class RushTacticRule {
        private int goodFruitCost;

        private int badFruitCost;

        private int durationRound;

        private double moveMultiplier = 1.0D;

        private double freshnessMultiplier = 1.0D;

        private int attackBonus;

        private int windowPointBonus;

        private int verifyRoundReduction;

        private int minVerifyRound;

        private List<String> bindActions = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class ObstacleRules {
        private List<String> types = new ArrayList<>();

        private List<String> clearActions = new ArrayList<>();

        private List<String> candidateNodeIds = new ArrayList<>();

        private int mainClearRound = 3;

        private int mainClearGoodFruitCost = 1;
    }

    @Getter
    @Setter
    public static class SafetyRules {
        private List<String> safeZoneNodeIds = new ArrayList<>();

        private List<String> safeZoneAllowedActions = new ArrayList<>();

        private List<String> safeZoneForbiddenActions = new ArrayList<>();

        private String reverifyNodeId = "S14";
    }

    @Getter
    @Setter
    public static class PenaltyRules {
        private int illegalFreeCount = 5;

        private int illegalPenaltyPerAction = 1;

        private int illegalPenaltyCap = 20;

        private int postDeliverPenaltyPerAction = 5;

        private int postDeliverPenaltyCap = 30;

        private List<String> postDeliverPenaltyActions = new ArrayList<>();
    }

    @Getter
    @Setter
    public static class RetirementRules {
        private int warningAfterMissingRounds = 10;

        private int retireAfterMissingRounds = 60;
    }
}
