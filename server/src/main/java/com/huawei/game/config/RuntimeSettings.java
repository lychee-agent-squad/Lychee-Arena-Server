package com.huawei.game.config;

import com.huawei.game.model.Position;

import lombok.Getter;
import lombok.Setter;

import java.util.List;
/**
 * @FileName RuntimeSettings
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class RuntimeSettings {
    private int maxGameRound = 1600;

    private int maxSoldierBirthRange = 10;

    private int maxTimeoutRound = 10;

    private long roundMaxTimeout = 1000;

    private long maxRegisterTimeout = 30000;

    private long maxReadyTimeout = 30000;

    private int serialKillPeriod = 10;

    private List<Position> topRallyPositions;

    private List<Position> midRallyPositions;

    private List<Position> botRallyPositions;

    private int maxOccupyRound = 60;

    private int occupyStartRound = 100;

    private int deductedByHero = 2;

    private int deductedBySoldier = 1;

    private int strongholdMessageStartRounnd = 10;

    private int maxGold = 1500;

    private int maxTime = 600;
}
