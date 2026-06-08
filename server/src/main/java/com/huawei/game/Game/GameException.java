package com.huawei.game.Game;

/**
 * @FileName GameException
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public class GameException extends RuntimeException {
    private static final long serialVersionUID = -1790036607629569012L;

    public GameException() {
    }

    public GameException(String message) {
        super(message);
    }

    public GameException(String message, Throwable cause) {
        super(message, cause);
    }

    public GameException(Throwable cause) {
        super(cause);
    }

    public GameException(String message, Throwable cause, boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }
}
