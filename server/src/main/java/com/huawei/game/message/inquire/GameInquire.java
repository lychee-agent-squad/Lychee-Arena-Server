package com.huawei.game.message.inquire;
import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
/**
 * @FileName GameInquire
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameInquire {
    private int round;

    private List<PlayerInquire> players = new LinkedList<>();

    private List<PostStationInquire> postStationInquires = new LinkedList<>();
}
