package com.huawei.game.message;
import com.huawei.game.Game.GameOver;
import lombok.NoArgsConstructor;
/**
 * @FileName GameOverMessage
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@NoArgsConstructor
public class GameOverMessage extends Message<GameOver> {
    /** 创建对象实例。 */
    public GameOverMessage(GameOver data) {
        super(data);
        this.msg_name = "over";
    }
}
