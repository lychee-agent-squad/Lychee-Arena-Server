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
    protected String msg_name;

    protected T msg_data;

    public Message() {
    }

    public Message(T data) {
        this.msg_data = data;
    }
}
