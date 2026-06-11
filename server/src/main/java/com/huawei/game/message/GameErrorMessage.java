package com.huawei.game.message;

import lombok.NoArgsConstructor;

@NoArgsConstructor
public class GameErrorMessage extends Message<GameError> {
    /** 创建对象实例。 */
    public GameErrorMessage(GameError data) {
        super(data);
        this.msg_name = "error";
    }
}
