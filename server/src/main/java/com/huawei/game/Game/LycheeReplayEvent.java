package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Replay 事件帧，payload 只保存播放端需要的权威结果。
 */
@Getter
@Setter
public class LycheeReplayEvent {
    /** 事件 ID。 */
    private String eventId;

    /** 类型标识。 */
    private String type;

    /** 回合号。 */
    private int round;

    /** 事件载荷映射表。 */
    private Map<String, Object> payload = new LinkedHashMap<>();

    /** 创建对应领域对象实例。 */
    public static LycheeReplayEvent of(int round, String type, int index) {
        LycheeReplayEvent event = new LycheeReplayEvent();
        event.setRound(round);
        event.setType(type);
        event.setEventId(String.format("EV_%03d_%03d", round, index));
        return event;
    }

    /** 写入键值到事件载荷。 */
    public LycheeReplayEvent put(String key, Object value) {
        payload.put(key, value);
        return this;
    }
}
