package com.huawei.game.action;

import com.alibaba.fastjson.JSONException;
import com.alibaba.fastjson.parser.DefaultJSONParser;
import com.alibaba.fastjson.parser.JSONToken;
import com.alibaba.fastjson.parser.deserializer.ObjectDeserializer;

import java.lang.reflect.Type;

public class ActionTypeDeserializer implements ObjectDeserializer {
    @Override
    @SuppressWarnings("unchecked")
    public <T> T deserialze(DefaultJSONParser parser, Type type, Object fieldName) {
        Object value = parser.parse();
        if (value == null) {
            return null;
        }
        if (value instanceof ActionType) {
            return (T) value;
        }
        String text = String.valueOf(value).trim();
        if (text.isEmpty()) {
            return null;
        }
        if (ActionType.DOCK.name().equals(text)) {
            return (T) ActionType.DOCK;
        }
        if (ActionType.dock.name().equals(text)) {
            return (T) ActionType.dock;
        }
        for (ActionType actionType : ActionType.values()) {
            if (actionType.name().equals(text)) {
                return (T) actionType;
            }
        }
        throw new JSONException("Unsupported action type: " + text);
    }

    @Override
    public int getFastMatchToken() {
        return JSONToken.LITERAL_STRING;
    }
}
