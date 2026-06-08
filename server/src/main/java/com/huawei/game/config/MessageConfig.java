package com.huawei.game.config;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName MessageConfig
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class MessageConfig {
    private String template;

    private MessageType type;

    private int round;
}
