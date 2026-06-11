package com.huawei.game.message;

import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
public class GameError {
    /** 回合号。 */
    private int round;

    /** 玩家 ID。 */
    private int playerId;

    /** 错误码。 */
    private String errorCode;

    /** 消息内容。 */
    private String message;

    /** 创建对应领域对象实例。 */
    public static GameError of(String errorCode, String message) {
        GameError error = new GameError();
        error.setErrorCode(errorCode);
        error.setMessage(message);
        return error;
    }
}
