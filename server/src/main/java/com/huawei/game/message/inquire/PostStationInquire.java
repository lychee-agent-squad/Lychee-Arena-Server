package com.huawei.game.message.inquire;

import com.huawei.game.model.Position;

/**
 * @FileName PostStationInquire
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
public class PostStationInquire {

    private int roleId;

    // 驿站所在位置坐标
    private Position position;

    // 类型:1、2、3分别表示 驿站,关隘,码头,宫门点等
    private int type;

    private int defense;

    private int camp;

    private int life;
}
