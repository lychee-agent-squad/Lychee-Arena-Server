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
    private String eventId;

    private String type;

    private int round;

    private Map<String, Object> payload = new LinkedHashMap<>();

    public static LycheeReplayEvent of(int round, String type, int index) {
        LycheeReplayEvent event = new LycheeReplayEvent();
        event.setRound(round);
        event.setType(type);
        event.setEventId(String.format("EV_%03d_%03d", round, index));
        return event;
    }

    public LycheeReplayEvent put(String key, Object value) {
        payload.put(key, value);
        return this;
    }
}
