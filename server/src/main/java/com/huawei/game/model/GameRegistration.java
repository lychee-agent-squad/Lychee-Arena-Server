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
    private int playerId;

    private String playerName;

    private String version;

    public GameRegistration(int playerId) {
        this.playerId = playerId;
    }

    public GameRegistration(int playerId, String playerName) {
        this.playerId = playerId;
        this.playerName = playerName;
    }

    public GameRegistration(int playerId, String playerName, String version) {
        this.playerId = playerId;
        this.playerName = playerName;
        this.version = version;
    }
}
