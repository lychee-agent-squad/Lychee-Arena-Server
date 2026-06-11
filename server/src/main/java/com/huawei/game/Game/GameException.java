package com.huawei.game.Game;

/**
 * @FileName GameException
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public class GameException extends RuntimeException {
    /** 常量：序列化版本号。 */
    private static final long serialVersionUID = -1790036607629569012L;

    /** 创建对象实例。 */
    public GameException() {
    }

    /** 创建对象实例。 */
    public GameException(String message) {
        super(message);
    }

    /** 创建对象实例。 */
    public GameException(String message, Throwable cause) {
        super(message, cause);
    }

    /** 创建对象实例。 */
    public GameException(Throwable cause) {
        super(cause);
    }

    /** 创建对象实例。 */
    public GameException(String message, Throwable cause, boolean enableSuppression, boolean writableStackTrace) {
        super(message, cause, enableSuppression, writableStackTrace);
    }
}
