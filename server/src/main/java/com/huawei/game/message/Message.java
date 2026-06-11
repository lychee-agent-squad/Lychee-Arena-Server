package com.huawei.game.message;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName Message
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class Message<T> {
    /** 协议消息名称。 */
    protected String msg_name;

    /** 协议消息数据。 */
    protected T msg_data;

    /** 创建对象实例。 */
    public Message() {
    }

    /** 创建对象实例。 */
    public Message(T data) {
        this.msg_data = data;
    }
}
