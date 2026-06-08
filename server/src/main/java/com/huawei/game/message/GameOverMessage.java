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
    public GameOverMessage(GameOver data) {
        super(data);
        this.msg_name = "over";
    }
}
