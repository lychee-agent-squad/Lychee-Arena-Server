package com.huawei.game.message;
import com.huawei.game.message.inquire.GameInquire;
import lombok.NoArgsConstructor;
/**
 * @FileName GameInquireMessage
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@NoArgsConstructor
public class GameInquireMessage extends Message<GameInquire> {
    /** 创建对象实例。 */
    public GameInquireMessage(GameInquire data) {
        super(data);
        this.msg_name = "inquire";
    }
}

