package com.huawei.game.message;
import com.huawei.game.Game.GameStart;
import lombok.NoArgsConstructor;
/**
 * @FileName GameStartMessage
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@NoArgsConstructor
public class GameStartMessage extends Message<GameStart> {
    /** 创建对象实例。 */
    public GameStartMessage(GameStart data) {
        super(data);
        this.msg_name = "start";
    }
}