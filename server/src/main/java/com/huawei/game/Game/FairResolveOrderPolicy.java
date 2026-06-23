package com.huawei.game.Game;

import com.huawei.game.config.GameConfig;
import com.huawei.game.model.GameActions;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 使用对局 seed、回合号、结算阶段、争用对象和玩家身份盐生成可复现的公平顺序。
 *
 * <p>普通排序只使用稳定哈希；真实独占冲突会叠加全局、阶段、对象三层账本，
 * 避免镜像策略中高编号或低编号长期获得先手。</p>
 */
public class FairResolveOrderPolicy implements ResolveOrderPolicy {
    @Override
    public List<LycheeTeamState> teamsInIdentityOrderForSnapshot(GameContext gameContext) {
        return gameContext.getBeansOfType(LycheeTeamState.class)
                .values()
                .stream()
                .sorted(Comparator.comparingInt(LycheeTeamState::getPlayerId))
                .collect(Collectors.toList());
    }

    @Override
    public List<LycheeTeamState> teamsInResolveOrder(GameContext gameContext, ResolvePhase phase, int round) {
        return teamsInResolveOrder(gameContext, phase, round, null);
    }

    @Override
    public List<LycheeTeamState> teamsInResolveOrder(GameContext gameContext, ResolvePhase phase, int round,
                                                     String objectKey) {
        Objects.requireNonNull(phase, "phase");
        List<LycheeTeamState> states = teamsInIdentityOrderForSnapshot(gameContext);
        applyResolveDirection(gameContext, states, phase, round, objectKey);
        return states;
    }

    @Override
    public List<Integer> playerIdsInIdentityOrderForSnapshot(Collection<Integer> playerIds) {
        return playerIds.stream()
                .filter(Objects::nonNull)
                .sorted()
                .collect(Collectors.toList());
    }

    @Override
    public List<Integer> playerIdsInResolveOrder(GameContext gameContext, Collection<Integer> playerIds,
                                                 ResolvePhase phase, int round) {
        return playerIdsInResolveOrder(gameContext, playerIds, phase, round, null);
    }

    @Override
    public List<Integer> playerIdsInResolveOrder(GameContext gameContext, Collection<Integer> playerIds,
                                                 ResolvePhase phase, int round, String objectKey) {
        Objects.requireNonNull(phase, "phase");
        List<Integer> ids = playerIdsInIdentityOrderForSnapshot(playerIds);
        applyResolveDirection(gameContext, ids, phase, round, objectKey);
        return ids;
    }

    @Override
    public List<Integer> playerIdsInFairConflictOrder(GameContext gameContext, Collection<Integer> playerIds,
                                                      ResolvePhase phase, int round, String objectKey) {
        List<Integer> fallbackOrder = playerIdsInResolveOrder(gameContext, playerIds, phase, round, objectKey);
        LycheeFairResolveRecord globalRecord = fairResolveRecord(gameContext, globalFairKeyOf(playerIds), false);
        LycheeFairResolveRecord phaseRecord = fairResolveRecord(gameContext, phaseFairKeyOf(playerIds, phase), false);
        LycheeFairResolveRecord objectRecord = fairResolveRecord(gameContext, objectFairKeyOf(playerIds, phase, objectKey), false);
        if (globalRecord == null && phaseRecord == null && objectRecord == null) {
            return fallbackOrder;
        }

        Map<Integer, Integer> fallbackRanks = new LinkedHashMap<>();
        for (int index = 0; index < fallbackOrder.size(); index++) {
            fallbackRanks.put(fallbackOrder.get(index), index);
        }
        fallbackOrder.sort((left, right) -> {
            int result = compareRecordWinCount(globalRecord, left, right);
            if (result != 0) {
                return result;
            }
            result = compareRecordWinCount(phaseRecord, left, right);
            if (result != 0) {
                return result;
            }
            result = compareRecordWinCount(objectRecord, left, right);
            if (result != 0) {
                return result;
            }
            return Integer.compare(fallbackRanks.getOrDefault(left, Integer.MAX_VALUE),
                    fallbackRanks.getOrDefault(right, Integer.MAX_VALUE));
        });
        return fallbackOrder;
    }

    @Override
    public void recordFairConflictWinner(GameContext gameContext, Collection<Integer> playerIds,
                                         ResolvePhase phase, int round, String objectKey, int winnerPlayerId) {
        List<Integer> normalizedPlayerIds = fairPlayerIds(playerIds);
        if (normalizedPlayerIds.size() <= 1 || !normalizedPlayerIds.contains(winnerPlayerId)) {
            return;
        }
        for (String fairKey : fairKeysOf(normalizedPlayerIds, phase, objectKey)) {
            LycheeFairResolveRecord record = fairResolveRecord(gameContext, fairKey, true);
            if (record != null) {
                record.recordWinner(winnerPlayerId, round);
            }
        }
    }

    @Override
    public List<GameActions> actionsInIdentityOrderForSnapshot(Map<Integer, GameActions> actionsByPlayerId) {
        return actionsByPlayerId.values()
                .stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                .collect(Collectors.toList());
    }

    @Override
    public List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionsByPlayerId,
                                                   ResolvePhase phase, int round) {
        return actionsInResolveOrder(gameContext, actionsByPlayerId, phase, round, null);
    }

    @Override
    public List<GameActions> actionsInResolveOrder(GameContext gameContext, Map<Integer, GameActions> actionsByPlayerId,
                                                   ResolvePhase phase, int round, String objectKey) {
        if (actionsByPlayerId == null || actionsByPlayerId.isEmpty()) {
            return Collections.emptyList();
        }
        return playerIdsInResolveOrder(gameContext, actionsByPlayerId.keySet(), phase, round, objectKey)
                .stream()
                .map(actionsByPlayerId::get)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private <T> void applyResolveDirection(GameContext gameContext, List<T> ordered, ResolvePhase phase, int round,
                                           String objectKey) {
        if (ordered.size() <= 1) {
            return;
        }
        long seed = gameContext.getBean(GameConfig.class).map(GameConfig::getSeed).orElse(0L);
        Map<Integer, Integer> ranks = resolveRanks(seed, phase, round, objectKey, ordered);
        ordered.sort((left, right) -> {
            int result = Integer.compare(rankOf(ranks, playerIdOf(left)), rankOf(ranks, playerIdOf(right)));
            if (result != 0) {
                return result;
            }
            return Long.compare(stableItemTieHash(left), stableItemTieHash(right));
        });
    }

    /** 比较两个候选人的公平结算分，分值越小越先结算。 */
    private <T> Map<Integer, Integer> resolveRanks(long seed, ResolvePhase phase, int round, String objectKey,
                                                   List<T> ordered) {
        List<Integer> playerIds = ordered.stream()
                .map(this::playerIdOf)
                .collect(Collectors.toList());
        List<Integer> neutralOrder = neutralResolvePlayerIds(seed, phase, round, objectKey, playerIds);
        Map<Integer, Integer> ranks = new LinkedHashMap<>();
        for (int index = 0; index < neutralOrder.size(); index++) {
            ranks.put(neutralOrder.get(index), index);
        }
        return ranks;
    }

    private List<Integer> neutralResolvePlayerIds(long seed, ResolvePhase phase, int round, String objectKey,
                                                  Collection<Integer> playerIds) {
        List<Integer> normalizedPlayerIds = fairPlayerIds(playerIds);
        if (normalizedPlayerIds.size() <= 1) {
            return normalizedPlayerIds;
        }
        int startIndex = neutralStartIndex(seed, phase, round, objectKey, normalizedPlayerIds);
        List<Integer> result = new ArrayList<>();
        for (int index = 0; index < normalizedPlayerIds.size(); index++) {
            result.add(normalizedPlayerIds.get((startIndex + index) % normalizedPlayerIds.size()));
        }
        return result;
    }

    private int neutralStartIndex(long seed, ResolvePhase phase, int round, String objectKey,
                                  List<Integer> normalizedPlayerIds) {
        long base = 0x9E3779B97F4A7C15L;
        base = mix64(base ^ seed);
        base = mix64(base ^ ((long) phase.orderSalt() * 0x100000001B3L));
        base = mix64(base ^ stableObjectHash(objectKey));
        base += stableTextOffset(objectKey);
        base = mix64(base ^ stableTextHash(fairPlayersKey(normalizedPlayerIds)));
        long tempoSlot = round <= 0 ? 0L : round / 2L;
        return (int) Math.floorMod(base + tempoSlot, normalizedPlayerIds.size());
    }

    private int rankOf(Map<Integer, Integer> ranks, int playerId) {
        return ranks.getOrDefault(playerId, Integer.MAX_VALUE);
    }

    private long stableItemTieHash(Object item) {
        return stableTextHash(item == null ? "" : item.getClass().getName() + "#" + playerIdOf(item));
    }

    /** 汇总一次真实冲突需要写入的账本 key：全局、阶段、对象三层。 */
    private List<String> fairKeysOf(Collection<Integer> playerIds, ResolvePhase phase, String objectKey) {
        List<String> keys = new ArrayList<>();
        addFairKey(keys, globalFairKeyOf(playerIds));
        addFairKey(keys, phaseFairKeyOf(playerIds, phase));
        addFairKey(keys, objectFairKeyOf(playerIds, phase, objectKey));
        return keys;
    }

    /** 加入非空账本 key，并避免重复写入。 */
    private void addFairKey(List<String> keys, String fairKey) {
        if (fairKey != null && !keys.contains(fairKey)) {
            keys.add(fairKey);
        }
    }

    /** 生成跨阶段玩家对账本 key，用于抵消早期一次独占先手造成的全局节奏滚雪球。 */
    private String globalFairKeyOf(Collection<Integer> playerIds) {
        String players = fairPlayersKey(playerIds);
        return players == null ? null : "GLOBAL|" + players;
    }

    /** 生成同阶段玩家对账本 key，用于在对象变化时继续平衡同类冲突。 */
    private String phaseFairKeyOf(Collection<Integer> playerIds, ResolvePhase phase) {
        String players = fairPlayersKey(playerIds);
        return players == null || phase == null ? null : "PHASE|" + phase.name() + "|" + players;
    }

    /** 生成同对象冲突账本 key，玩家集合按 ID 排序，仅表达“这批玩家”而不表达先后。 */
    private String objectFairKeyOf(Collection<Integer> playerIds, ResolvePhase phase, String objectKey) {
        if (phase == null || objectKey == null || objectKey.trim().isEmpty()) {
            return null;
        }
        String players = fairPlayersKey(playerIds);
        if (players == null) {
            return null;
        }
        return "OBJECT|" + phase.name() + "|" + objectKey.trim() + "|" + players;
    }

    /** 生成无序玩家集合 key。 */
    private String fairPlayersKey(Collection<Integer> playerIds) {
        List<Integer> normalizedPlayerIds = fairPlayerIds(playerIds);
        if (normalizedPlayerIds.size() <= 1) {
            return null;
        }
        StringBuilder players = new StringBuilder();
        for (Integer playerId : normalizedPlayerIds) {
            if (players.length() > 0) {
                players.append(':');
            }
            players.append(playerId);
        }
        return players.toString();
    }

    /** 比较两个玩家在某层账本上的历史胜出次数，次数少者优先。 */
    private int compareRecordWinCount(LycheeFairResolveRecord record, int leftPlayerId, int rightPlayerId) {
        if (record == null) {
            return 0;
        }
        return Integer.compare(record.winCountOf(leftPlayerId), record.winCountOf(rightPlayerId));
    }

    /** 去重并稳定排序玩家编号，避免输入集合迭代顺序影响账本 key。 */
    private List<Integer> fairPlayerIds(Collection<Integer> playerIds) {
        if (playerIds == null || playerIds.isEmpty()) {
            return Collections.emptyList();
        }
        return playerIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .collect(Collectors.toList());
    }

    /** 获取或创建同对象公平账本；没有对局状态的测试上下文会自动退回稳定 hash。 */
    private LycheeFairResolveRecord fairResolveRecord(GameContext gameContext, String fairKey, boolean createIfAbsent) {
        if (gameContext == null || fairKey == null) {
            return null;
        }
        LycheeMatchState matchState = gameContext.getBean(LycheeMatchState.class).orElse(null);
        if (matchState == null) {
            return null;
        }
        Map<String, LycheeFairResolveRecord> records = matchState.getFairResolveRecords();
        if (records == null) {
            if (!createIfAbsent) {
                return null;
            }
            records = new LinkedHashMap<>();
            matchState.setFairResolveRecords(records);
        }
        if (!createIfAbsent) {
            return records.get(fairKey);
        }
        LycheeFairResolveRecord record = records.get(fairKey);
        if (record == null) {
            record = new LycheeFairResolveRecord();
            record.setFairKey(fairKey);
            records.put(fairKey, record);
        }
        return record;
    }

    /** 从不同候选对象中提取玩家编号。 */
    private int playerIdOf(Object item) {
        if (item instanceof LycheeTeamState) {
            return ((LycheeTeamState) item).getPlayerId();
        }
        if (item instanceof GameActions) {
            return ((GameActions) item).getPlayerId();
        }
        if (item instanceof Integer) {
            return (Integer) item;
        }
        return item == null ? 0 : item.hashCode();
    }

    /** 生成单个玩家在指定回合、阶段、对象下的稳定裁决分。 */
    /** 将玩家编号转换为无大小语义的身份盐。 */
    /** 对争用对象生成稳定哈希，避免直接依赖 JVM 或集合遍历顺序。 */
    private long stableObjectHash(String objectKey) {
        return stableTextHash(objectKey);
    }

    private long stableTextHash(String value) {
        String text = value == null ? "" : value;
        if (text.trim().isEmpty()) {
            return 0L;
        }
        long hash = 0xCBF29CE484222325L;
        for (int index = 0; index < text.length(); index++) {
            hash ^= text.charAt(index);
            hash *= 0x100000001B3L;
        }
        return mix64(hash);
    }

    private long stableTextOffset(String value) {
        String text = value == null ? "" : value;
        long offset = 0L;
        for (int index = 0; index < text.length(); index++) {
            offset += (long) (index + 1) * text.charAt(index);
        }
        return offset;
    }

    /** SplitMix64 雪崩混合函数，用于打散连续编号和连续回合。 */
    private long mix64(long value) {
        long mixed = value;
        mixed ^= (mixed >>> 30);
        mixed *= 0xBF58476D1CE4E5B9L;
        mixed ^= (mixed >>> 27);
        mixed *= 0x94D049BB133111EBL;
        mixed ^= (mixed >>> 31);
        return mixed;
    }
}
