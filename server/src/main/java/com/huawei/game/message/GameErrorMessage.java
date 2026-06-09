package com.huawei.game.message;

import lombok.NoArgsConstructor;

@NoArgsConstructor
public class GameErrorMessage extends Message<GameError> {
    public GameErrorMessage(GameError data) {
        super(data);
        this.msg_name = "error";
    }
}
