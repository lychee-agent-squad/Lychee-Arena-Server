package com.huawei.game.message;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class MessageDecoder {
    /** 正在接收的消息缓冲区。 */
    private StringBuffer receivingMessage = new StringBuffer();

    /** 完成解码后的消息文本。 */
    private String finalMessage = "";

    /** 解码后的 JSON 对象。 */
    private JSONObject jsonObject;

    /** 消息体字节长度。 */
    private int length = -1;

    /** 解码器是否已过期。 */
    @Getter
    private boolean expired = false;

    /**
     * 接收消息
     *
     * @param next 下一段消息
     */
    public void receive(String next) {
        receivingMessage.append(next);
    }

    /**
     * 是否结束了
     *
     * @return 结束返回{@code true}，未结束返回{@code false}
     */
    public boolean isFinished() {
        if (receivingMessage.length() < 5) {
            return false;
        }
        if (length == -1) {
            String prefix = receivingMessage.substring(0, 5);
            length = Integer.parseInt(prefix);
        }
        String body = receivingMessage.substring(5);
        int realLength = body.getBytes(StandardCharsets.UTF_8).length;
        // 如果接收够了
        if (realLength >= length) {
            int bodyEndIndex = findBodyEndIndex(body, length);
            if (bodyEndIndex < 0) {
                return false;
            }
            // 这是第一部分消息
            finalMessage = receivingMessage.substring(0, bodyEndIndex + 5);
            jsonObject = JSON.parseObject(getReceivingMessage());
            length = -1;
            // 剩余的接上缓存上
            if (finalMessage.length() < receivingMessage.length()) {
                receivingMessage = new StringBuffer(receivingMessage.substring(finalMessage.length()));
                expired = true;
            } else {
                receivingMessage = new StringBuffer();
                expired = false;
            }
            return true;
        }
        return false;
    }

    /** 查找消息体结束位置。 */
    private int findBodyEndIndex(String body, int byteLength) {
        int bytes = 0;
        int index = 0;
        while (index < body.length()) {
            int codePoint = body.codePointAt(index);
            bytes += new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8).length;
            index += Character.charCount(codePoint);
            if (bytes == byteLength) {
                return index;
            }
            if (bytes > byteLength) {
                return -1;
            }
        }
        return -1;
    }

    /**
     * 获取消息名称
     *
     * @return 消息名称
     */
    public String getMessageName() {
        return Objects.toString(jsonObject.getString("msg_name"), "");
    }

    /**
     * 获取消息数据
     *
     * @return 消息数据
     */
    public synchronized String getMessageData() {
        return Objects.toString(jsonObject.getString("msg_data"), "");
    }

    /** 获取正在接收的消息缓冲区。 */
    public String getReceivingMessage() {
        return finalMessage.substring(5);
    }

    /** 重置内部运行状态。 */
    public void reset() {
        receivingMessage = new StringBuffer();
        finalMessage = "";
        jsonObject = null;
        length = -1;
        expired = false;
    }
}
