package com.huawei.game.message.inquire;
import java.util.LinkedList;
import java.util.List;


import lombok.Getter;
import lombok.Setter;
/**
 * @FileName PlayerInquire
 * @Description 玩家建模
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class PlayerInquire {
    private int playerId;
    private int supplies;
    private int morale;
}
