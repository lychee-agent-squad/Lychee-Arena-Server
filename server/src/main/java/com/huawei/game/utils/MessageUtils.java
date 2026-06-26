package com.huawei.game.utils;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.serializer.SerializerFeature;

import org.apache.commons.lang3.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
/**
 * @FileName MessageUtils
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public abstract class MessageUtils {
    private static final int MAX_MESSAGE_BODY_BYTES = 99999;

    /**
     * 格式化数据为交互消息
     * <p>
     * 消息长度 + JSON字符串
     *
     * @param data 对象
     * @return 格式化后的消息
     */
    public static String format(Object data) {
        String msg = JSON.toJSONString(data, SerializerFeature.DisableCircularReferenceDetect);
        int bodyBytes = msg.getBytes(StandardCharsets.UTF_8).length;
        if (bodyBytes > MAX_MESSAGE_BODY_BYTES) {
            throw new IllegalArgumentException(String.format(Locale.ENGLISH,
                    "Message body exceeds 5-digit length prefix limit: %d > %d", bodyBytes,
                    MAX_MESSAGE_BODY_BYTES));
        }
        return String.format(Locale.ENGLISH, "%05d%s", bodyBytes, msg);
    }

    /**
     * 中文字符转换为unicode
     *
     * @param input 输入字符串
     * @return 将中文编码后的json字符串
     */
    public static String string2Unicode(String input) {
        if (StringUtils.isBlank(input)) {
            return StringUtils.EMPTY;
        }

        char[] bytes = input.toCharArray();
        StringBuffer unicode = new StringBuffer();
        for (char ch : bytes) {
            // 标准ASCII范围内的字符，直接输出
            if (ch <= 127) {
                unicode.append(ch);
                continue;
            }

            String hexString = Integer.toHexString(ch);
            unicode.append("\\u");
            // 不够四位进行补0操作
            if (hexString.length() < 4) {
                unicode.append("0000", hexString.length(), 4);
            }
            unicode.append(hexString);
        }
        return unicode.toString();
    }
}
