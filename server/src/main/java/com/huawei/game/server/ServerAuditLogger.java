package com.huawei.game.server;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONArray;
import com.alibaba.fastjson.JSONObject;
import com.alibaba.fastjson.serializer.SerializerFeature;
import com.huawei.game.Game.LycheeReplayEvent;
import com.huawei.game.action.RoleAction;
import com.huawei.game.model.GameActions;
import lombok.extern.slf4j.Slf4j;

import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Collections;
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
    static void protocolError(SocketAddress remoteAddress, Integer playerId, String errorCode, String rawMessage) {
        Map<String, Object> record = baseRecord("PROTOCOL_ERROR", "协议错误响应", null, null, playerId);
        record.put("remoteAddress", maskRemoteAddress(remoteAddress));
        record.put("errorCode", errorCode);
        putPayload(record, rawMessage);
        write(record);
    }

    /** 把带五位长度头的协议帧还原成 JSON 消息体。 */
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

    private static void write(Map<String, Object> record) {
        log.info("服务端审计 {}", JSON.toJSONString(record, SerializerFeature.DisableCircularReferenceDetect));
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
