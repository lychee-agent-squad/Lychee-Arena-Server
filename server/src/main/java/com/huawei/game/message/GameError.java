package com.huawei.game.message;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class GameError {
    private int round;

    private int playerId;

    private String errorCode;

    private String message;

    public static GameError of(String errorCode, String message) {
        GameError error = new GameError();
        error.setErrorCode(errorCode);
        error.setMessage(message);
        return error;
    }
}
