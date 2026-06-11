package com.huawei.game.model;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.ToString;
/**
 * @Description
 * @Author ThreeStone
 **/
@Getter
@Setter
@ToString
@NoArgsConstructor
public class GameRegistration {
    /** 玩家 ID。 */
    private int playerId;

    /** 玩家名称。 */
    private String playerName;

    /** 客户端版本号。 */
    private String version;

    /** 创建对象实例。 */
    public GameRegistration(int playerId) {
        this.playerId = playerId;
    }

    /** 创建对象实例。 */
    public GameRegistration(int playerId, String playerName) {
        this.playerId = playerId;
        this.playerName = playerName;
    }

    /** 创建对象实例。 */
    public GameRegistration(int playerId, String playerName, String version) {
        this.playerId = playerId;
        this.playerName = playerName;
        this.version = version;
    }
}
