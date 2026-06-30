package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.huawei.game.Game.GameOver;
import com.huawei.game.Game.GameOverPlayer;
import com.huawei.game.Game.GameStart;
import com.huawei.game.Game.GameStartMap;
import com.huawei.game.Game.GameStartPlayer;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.Game.LycheeTeamState;
import com.huawei.game.action.RoleAction;
import com.huawei.game.config.GameConfig;
import com.huawei.game.config.GameOutput;
import com.huawei.game.model.GameActions;
import lombok.extern.slf4j.Slf4j;

import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * 服务端审计日志工具。
 *
 * <p>该日志只写入服务端 log.txt，用于复盘客户端收发包、玩家动作、回合结算和服务端下发帧。
 * 输出前会做基础脱敏和长度控制，避免把随机种子、token、密码等敏感字段直接写入可共享日志。</p>
 */
@Slf4j
final class ServerAuditLogger {
    /** 单条 payload 写入日志的最大字符数。 */
    static final int MAX_PAYLOAD_CHARS = 20000;

    /** 脱敏后的占位文本。 */
    private static final String MASKED = "***";

    /** 审计日志时间格式。 */
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    /** 字段名包含以下片段时，日志中统一脱敏。 */
    private static final List<String> SENSITIVE_KEY_PARTS = Arrays.asList(
            "token", "password", "secret", "credential", "authorization");

    private static final List<String> IMPORTANT_EVENT_KEYWORDS = Arrays.asList(
            "WEATHER", "TASK", "RESOURCE", "WINDOW", "CONTEST", "DELIVER", "VERIFY", "GATE",
            "FORCED_PASS", "ACTION_REJECTED", "OBJECT_BUSY", "RETIRE", "GUARD", "BOUNTY",
            "PROCESS", "DOCK", "SQUAD_CLEAR", "SQUAD_FAILED", "PASS_RIGHT");

    private ServerAuditLogger() {
    }

    /** 记录客户端连接状态变化。 */
    static void connection(String event, String eventName, SocketAddress remoteAddress, Integer playerId) {
        Map<String, Object> record = baseRecord(event, eventName, null, null, playerId);
        record.put("remoteAddress", maskRemoteAddress(remoteAddress));
        write(record);
    }

    /** 记录客户端上行消息。 */
    static void received(SocketAddress remoteAddress, String messageName, Integer playerId, Integer round,
                         String payload) {
        Map<String, Object> record = baseRecord("RECEIVE", "接收客户端消息", null, round, playerId);
        record.put("remoteAddress", maskRemoteAddress(remoteAddress));
        record.put("messageName", messageName);
        putPayloadSummary(record, payload);
        write(record);
    }

    /** 记录服务端下行消息。 */
    static void sent(String matchId, Integer round, Integer playerId, String messageName, String framedMessage) {
        String payload = framePayload(framedMessage);
        Map<String, Object> record = baseRecord("SEND", "发送服务端消息", matchId, round, playerId);
        record.put("messageName", messageName);
        putPayloadSummary(record, payload);
        write(record);
    }

    /** 记录客户端动作包被接收并进入本回合等待结算。 */
    static void actionAccepted(String matchId, GameActions actions) {
        Map<String, Object> record = baseRecord("ACTION_ACCEPTED", "玩家动作已接收", matchId,
                actions == null ? null : actions.getRound(), actions == null ? null : actions.getPlayerId());
        record.put("actionCount", actions == null || actions.getActions() == null ? 0 : actions.getActions().size());
        record.put("actionTypes", actionTypes(actions));
        record.put("serverGeneratedMissingAction", actions != null && actions.isServerGeneratedMissingAction());
        write(record);
    }

    /** 记录客户端动作包在包头校验阶段被拒绝。 */
    static void actionRejected(String matchId, GameActions actions, String errorCode) {
        Map<String, Object> record = baseRecord("ACTION_REJECTED", "玩家动作被拒绝", matchId,
                actions == null ? null : actions.getRound(), actions == null ? null : actions.getPlayerId());
        record.put("errorCode", errorCode);
        record.put("actionCount", actions == null || actions.getActions() == null ? 0 : actions.getActions().size());
        record.put("actionTypes", actionTypes(actions));
        record.put("serverGeneratedMissingAction", actions != null && actions.isServerGeneratedMissingAction());
        write(record);
    }

    /** 记录服务端为超时玩家补 WAIT 的行为。 */
    static void missingActionFilled(String matchId, int round, int playerId, GameActions actions) {
        Map<String, Object> record = baseRecord("ACTION_AUTO_WAIT", "超时未提交动作，服务端补 WAIT",
                matchId, round, playerId);
        record.put("actionCount", actions == null || actions.getActions() == null ? 0 : actions.getActions().size());
        record.put("actionTypes", actionTypes(actions));
        record.put("serverGeneratedMissingAction", actions != null && actions.isServerGeneratedMissingAction());
        write(record);
    }

    /** 记录回合结算开始时收齐的动作快照。 */
    static void roundResolveStart(String matchId, int round, Map<Integer, GameActions> actionsByPlayer) {
        Map<String, Object> record = baseRecord("ROUND_RESOLVE_START", "开始回合结算", matchId, round, null);
        record.put("submittedPlayers", actionsByPlayer == null ? 0 : actionsByPlayer.size());
        record.put("playerIds", actionsByPlayer == null ? Collections.emptyList() : actionsByPlayer.keySet());
        write(record);
    }

    /** 记录回合结算完成后产生的事件快照。 */
    static void roundResolveEnd(String matchId, int round, List<LycheeReplayEvent> events) {
        Map<String, Object> record = baseRecord("ROUND_RESOLVE_END", "完成回合结算", matchId, round, null);
        record.put("eventCount", events == null ? 0 : events.size());
        record.put("eventTypes", eventTypeCounts(events));
        write(record);
    }

    /** 记录服务端协议错误响应。 */
    static void actionEffectSummary(String matchId, int round, Map<Integer, GameActions> actionsByPlayer,
                                    List<LycheeReplayEvent> events) {
        if (actionsByPlayer == null || actionsByPlayer.isEmpty()) {
            return;
        }
        actionsByPlayer.values()
                .stream()
                .filter(Objects::nonNull)
                .sorted(Comparator.comparingInt(GameActions::getPlayerId))
                .forEach(actions -> writeActionEffect(matchId, round, actions, events));
    }

    static void protocolError(SocketAddress remoteAddress, Integer playerId, String errorCode, String rawMessage) {
        Map<String, Object> record = baseRecord("PROTOCOL_ERROR", "协议错误响应", null, null, playerId);
        record.put("remoteAddress", maskRemoteAddress(remoteAddress));
        record.put("errorCode", errorCode);
        putPayload(record, rawMessage);
        write(record);
    }

    /** 把带五位长度头的协议帧还原成 JSON 消息体。 */
    static void matchStartSummary(GameConfig config, GameStart gameStart) {
        if (config == null) {
            return;
        }
        Map<String, Object> record = baseRecord("MATCH_START_SUMMARY", "对局启动摘要",
                config.getMatchId(), 0, null);
        record.put("startupMode", config.getStartupMode());
        record.put("debugVisibility", config.getDebugVisibility());
        record.put("localOpponent", config.getLocalOpponent());
        record.put("campPolicy", config.getCampPolicy());
        record.put("rulesVersion", config.getRulesVersion());
        record.put("seed", config.getSeed());
        record.put("seedHash", config.getSeedHash());
        GameStartMap map = gameStart == null ? null : gameStart.getMap();
        if (map != null) {
            record.put("mapId", map.getMapId());
            record.put("mapConfigFile", map.getMapConfigFile());
        }
        record.put("players", gameStart == null ? Collections.emptyList() : startPlayers(gameStart.getPlayers()));
        record.put("outputs", outputPaths(config.getOutput()));
        write(record);
    }

    static void importantEventSummary(String matchId, int round, List<LycheeReplayEvent> events,
                                      List<LycheeTeamState> teamStates) {
        List<LycheeReplayEvent> importantEvents = events == null ? Collections.emptyList() : events.stream()
                .filter(ServerAuditLogger::isImportantEvent)
                .collect(Collectors.toList());
        if (importantEvents.isEmpty()) {
            return;
        }
        Map<String, Object> record = baseRecord("IMPORTANT_EVENT_SUMMARY", "关键事件摘要", matchId, round, null);
        record.put("importantTypes", importantEvents.stream()
                .map(LycheeReplayEvent::getType)
                .filter(Objects::nonNull)
                .collect(Collectors.toList()));
        record.put("importantEvents", importantEvents.stream()
                .map(ServerAuditLogger::eventSummary)
                .collect(Collectors.toList()));
        record.put("players", teamStates == null ? Collections.emptyList() : teamStates.stream()
                .filter(Objects::nonNull)
                .map(ServerAuditLogger::teamSummary)
                .collect(Collectors.toList()));
        write(record);
    }

    static void matchResultSummary(GameOver gameOver) {
        if (gameOver == null) {
            return;
        }
        Map<String, Object> record = baseRecord("MATCH_RESULT_SUMMARY", "对局结算摘要",
                gameOver.getMatchId(), gameOver.getOverRound(), null);
        record.put("overRound", gameOver.getOverRound());
        record.put("resultType", gameOver.getResultType());
        record.put("overReason", gameOver.getOverReason());
        record.put("winnerPlayerId", gameOver.getWinnerPlayerId());
        record.put("players", gameOver.getPlayers() == null ? Collections.emptyList() : gameOver.getPlayers()
                .stream()
                .filter(Objects::nonNull)
                .map(ServerAuditLogger::gameOverPlayerSummary)
                .collect(Collectors.toList()));
        write(record);
    }

    static String framePayload(String framedMessage) {
        if (framedMessage == null || framedMessage.length() < 5) {
            return framedMessage;
        }
        String prefix = framedMessage.substring(0, 5);
        for (int i = 0; i < prefix.length(); i++) {
            if (!Character.isDigit(prefix.charAt(i))) {
                return framedMessage;
            }
        }
        return framedMessage.substring(5);
    }

    /** 对日志 payload 做 JSON 字段脱敏、单行化和长度控制。 */
    static String sanitizePayload(String payload) {
        if (payload == null) {
            return "";
        }
        String compact = oneLine(payload);
        try {
            Object parsed = JSON.parse(compact);
            return truncate(oneLine(JSON.toJSONString(maskJson(parsed),
                    SerializerFeature.DisableCircularReferenceDetect)));
        } catch (Exception ignored) {
            return truncate(compact);
        }
    }

    private static Map<String, Object> baseRecord(String event, String eventName, String matchId,
                                                  Integer round, Integer playerId) {
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("time", LocalDateTime.now().format(TIME_FORMATTER));
        record.put("event", event);
        record.put("eventName", eventName);
        if (matchId != null) {
            record.put("matchId", matchId);
        }
        if (round != null) {
            record.put("round", round);
        }
        if (playerId != null) {
            record.put("playerId", playerId);
        }
        return record;
    }

    private static void putPayload(Map<String, Object> record, String payload) {
        String raw = payload == null ? "" : payload;
        record.put("payloadBytes", raw.getBytes(StandardCharsets.UTF_8).length);
        String sanitized = sanitizePayload(raw);
        record.put("payloadTruncated", sanitized.contains("<truncated:"));
        record.put("payload", sanitized);
    }

    private static void putPayloadSummary(Map<String, Object> record, String payload) {
        String raw = payload == null ? "" : payload;
        record.put("payloadBytes", raw.getBytes(StandardCharsets.UTF_8).length);
    }

    private static List<String> actionTypes(GameActions actions) {
        if (actions == null || actions.getActions() == null) {
            return Collections.emptyList();
        }
        return actions.getActions().stream()
                .map(RoleAction::getAction)
                .filter(Objects::nonNull)
                .map(Enum::name)
                .collect(Collectors.toList());
    }

    private static Map<String, Long> eventTypeCounts(List<LycheeReplayEvent> events) {
        if (events == null || events.isEmpty()) {
            return Collections.emptyMap();
        }
        return events.stream()
                .filter(Objects::nonNull)
                .map(LycheeReplayEvent::getType)
                .filter(Objects::nonNull)
                .collect(Collectors.groupingBy(type -> type, LinkedHashMap::new, Collectors.counting()));
    }

    private static void writeActionEffect(String matchId, int round, GameActions actions,
                                          List<LycheeReplayEvent> events) {
        int playerId = actions.getPlayerId();
        List<LycheeReplayEvent> playerEvents = eventsForPlayer(events, round, playerId);
        List<LycheeReplayEvent> rejectedEvents = playerEvents.stream()
                .filter(ServerAuditLogger::isRejectedActionEvent)
                .collect(Collectors.toList());
        List<String> effectTypes = playerEvents.stream()
                .filter(event -> !isRejectedActionEvent(event))
                .map(LycheeReplayEvent::getType)
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        boolean accepted = rejectedEvents.isEmpty();
        Map<String, Object> record = baseRecord("ACTION_EFFECT", "玩家动作生效判定", matchId, round, playerId);
        record.put("actionCount", actions.getActions() == null ? 0 : actions.getActions().size());
        record.put("actionTypes", actionTypes(actions));
        record.put("serverGeneratedMissingAction", actions.isServerGeneratedMissingAction());
        record.put("accepted", accepted);
        record.put("effective", accepted && !effectTypes.isEmpty());
        record.put("effectTypes", effectTypes);
        if (!accepted) {
            record.put("rejectedTypes", rejectedEvents.stream()
                    .map(LycheeReplayEvent::getType)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList()));
            record.put("errorCode", firstErrorCode(rejectedEvents));
        }
        record.put("result", actionEffectResult(accepted, effectTypes));
        write(record);
    }

    private static List<LycheeReplayEvent> eventsForPlayer(List<LycheeReplayEvent> events, int round, int playerId) {
        if (events == null || events.isEmpty()) {
            return Collections.emptyList();
        }
        return events.stream()
                .filter(Objects::nonNull)
                .filter(event -> event.getRound() == round)
                .filter(event -> eventBelongsToPlayer(event, playerId))
                .collect(Collectors.toList());
    }

    private static boolean eventBelongsToPlayer(LycheeReplayEvent event, int playerId) {
        Map<String, Object> payload = event.getPayload();
        if (payload == null || payload.isEmpty()) {
            return false;
        }
        return playerId == intPayload(payload, "playerId")
                || playerId == intPayload(payload, "winnerPlayerId")
                || playerId == intPayload(payload, "ownerPlayerId")
                || playerId == intPayload(payload, "redPlayerId")
                || playerId == intPayload(payload, "bluePlayerId");
    }

    private static int intPayload(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt((String) value);
            } catch (NumberFormatException ignored) {
                return Integer.MIN_VALUE;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean isRejectedActionEvent(LycheeReplayEvent event) {
        String type = event == null ? null : event.getType();
        return "ACTION_REJECTED".equals(type) || "INVALID_ACTION".equals(type);
    }

    private static String firstErrorCode(List<LycheeReplayEvent> rejectedEvents) {
        if (rejectedEvents == null) {
            return "";
        }
        return rejectedEvents.stream()
                .map(LycheeReplayEvent::getPayload)
                .filter(Objects::nonNull)
                .map(payload -> Objects.toString(payload.get("errorCode"), ""))
                .filter(value -> !value.isEmpty())
                .findFirst()
                .orElse("");
    }

    private static String actionEffectResult(boolean accepted, List<String> effectTypes) {
        if (!accepted) {
            return "REJECTED";
        }
        if (effectTypes == null || effectTypes.isEmpty()) {
            return "ACCEPTED_NO_EFFECT";
        }
        return "EFFECTIVE";
    }

    private static List<Map<String, Object>> startPlayers(List<GameStartPlayer> players) {
        if (players == null || players.isEmpty()) {
            return Collections.emptyList();
        }
        return players.stream()
                .filter(Objects::nonNull)
                .map(player -> {
                    Map<String, Object> summary = new LinkedHashMap<>();
                    summary.put("playerId", player.getPlayerId());
                    summary.put("teamId", player.getTeamId());
                    summary.put("camp", player.getCamp());
                    summary.put("name", player.getName());
                    return summary;
                })
                .collect(Collectors.toList());
    }

    private static Map<String, Object> outputPaths(GameOutput output) {
        Map<String, Object> paths = new LinkedHashMap<>();
        if (output == null) {
            return paths;
        }
        paths.put("replay", output.getReplayFilePath());
        paths.put("debugReplay", output.getDebugReplayFilePath());
        paths.put("clientDebugSummary", output.getClientDebugSummaryFilePath());
        paths.put("data", output.getDataFilePath());
        return paths;
    }

    private static boolean isImportantEvent(LycheeReplayEvent event) {
        if (event == null || event.getType() == null) {
            return false;
        }
        String type = event.getType().toUpperCase(Locale.ROOT);
        return IMPORTANT_EVENT_KEYWORDS.stream().anyMatch(type::contains);
    }

    private static Map<String, Object> eventSummary(LycheeReplayEvent event) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("eventId", event.getEventId());
        summary.put("type", event.getType());
        summary.put("round", event.getRound());
        summary.put("payload", event.getPayload());
        return summary;
    }

    private static Map<String, Object> teamSummary(LycheeTeamState state) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("playerId", state.getPlayerId());
        summary.put("teamId", state.getCamp() == null ? "" : state.getCamp().name());
        summary.put("state", state.getState());
        summary.put("node", state.getCurrentNodeId());
        summary.put("nextNode", state.getNextNodeId());
        summary.put("totalScore", state.getTotalScore());
        summary.put("freshness", state.getFreshness());
        summary.put("goodFruit", state.getGoodFruit());
        summary.put("badFruit", state.getBadFruit());
        summary.put("delivered", state.isDelivered());
        summary.put("retired", state.isRetired());
        return summary;
    }

    private static Map<String, Object> gameOverPlayerSummary(GameOverPlayer player) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("playerId", player.getPlayerId());
        summary.put("playerName", player.getPlayerName());
        summary.put("camp", player.getCamp());
        summary.put("delivered", player.isDelivered());
        summary.put("retired", player.isRetired());
        summary.put("deliverRound", player.getDeliverRound());
        summary.put("totalScore", player.getTotalScore());
        summary.put("taskScore", player.getTaskScore());
        summary.put("bountyScore", player.getBountyScore());
        summary.put("penaltyScore", player.getPenaltyScore());
        summary.put("goodFruit", player.getGoodFruit());
        summary.put("freshness", player.getFreshness());
        return summary;
    }

    private static void write(Map<String, Object> record) {
        String line = JSON.toJSONString(record, SerializerFeature.DisableCircularReferenceDetect);
        if (shouldWriteInfo(record)) {
            log.info("服务端审计 {}", line);
        } else {
            log.debug("服务端审计 {}", line);
        }
    }

    private static boolean shouldWriteInfo(Map<String, Object> record) {
        String event = Objects.toString(record == null ? null : record.get("event"), "");
        switch (event) {
            case "RECEIVE":
                return isVisibleReceivedMessage(record);
            case "SEND":
                return isVisibleSentMessage(record);
            case "ACTION_ACCEPTED":
            case "ROUND_RESOLVE_START":
            case "ROUND_RESOLVE_END":
                return false;
            case "ACTION_EFFECT":
                return !"ACCEPTED_NO_EFFECT".equals(Objects.toString(record.get("result"), ""));
            default:
                return true;
        }
    }

    private static boolean isVisibleReceivedMessage(Map<String, Object> record) {
        String messageName = Objects.toString(record.get("messageName"), "");
        return "registration".equals(messageName) || "ready".equals(messageName);
    }

    private static boolean isVisibleSentMessage(Map<String, Object> record) {
        String messageName = Objects.toString(record.get("messageName"), "");
        return "start".equals(messageName) || "error".equals(messageName) || "over".equals(messageName);
    }

    private static Object maskJson(Object value) {
        if (value instanceof JSONObject) {
            JSONObject source = (JSONObject) value;
            JSONObject masked = new JSONObject(true);
            for (Map.Entry<String, Object> entry : source.entrySet()) {
                if (isSensitiveKey(entry.getKey())) {
                    masked.put(entry.getKey(), MASKED);
                } else {
                    masked.put(entry.getKey(), maskJson(entry.getValue()));
                }
            }
            return masked;
        }
        if (value instanceof JSONArray) {
            JSONArray source = (JSONArray) value;
            JSONArray masked = new JSONArray();
            for (Object item : source) {
                masked.add(maskJson(item));
            }
            return masked;
        }
        return value;
    }

    private static boolean isSensitiveKey(String key) {
        String normalized = key == null ? "" : key.toLowerCase(Locale.ENGLISH);
        if ("seed".equals(normalized) || normalized.endsWith(".seed")) {
            return true;
        }
        if ("seedhash".equals(normalized) || "seed_hash".equals(normalized)) {
            return false;
        }
        for (String part : SENSITIVE_KEY_PARTS) {
            if (normalized.contains(part)) {
                return true;
            }
        }
        return false;
    }

    private static String oneLine(String value) {
        return value.replace('\r', ' ').replace('\n', ' ');
    }

    private static String truncate(String value) {
        if (value.length() <= MAX_PAYLOAD_CHARS) {
            return value;
        }
        return value.substring(0, MAX_PAYLOAD_CHARS)
                + "<truncated:" + value.length() + ">";
    }

    private static String maskRemoteAddress(SocketAddress remoteAddress) {
        if (remoteAddress == null) {
            return "";
        }
        String text = remoteAddress.toString();
        if (text.startsWith("/")) {
            text = text.substring(1);
        }
        int portIndex = text.lastIndexOf(':');
        String host = portIndex > 0 ? text.substring(0, portIndex) : text;
        String port = portIndex > 0 ? text.substring(portIndex) : "";
        String[] parts = host.split("\\.");
        if (parts.length == 4) {
            return parts[0] + "." + parts[1] + "." + parts[2] + ".*" + port;
        }
        return host + port;
    }
}
