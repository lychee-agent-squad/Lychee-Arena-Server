package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Getter
@Setter
public class LycheeMatchState {
    private Map<String, LycheeNodeState> nodes = new LinkedHashMap<>();

    private List<LycheeWeatherEvent> weatherEvents = new ArrayList<>();

    private List<LycheeContestState> activeContests = new ArrayList<>();

    private List<LycheeSquadOrder> squadOrders = new ArrayList<>();

    private List<LycheeTaskState> tasks = new ArrayList<>();

    private List<LycheeBountyState> bounties = new ArrayList<>();

    private int contestSequence;

    private int squadOrderSequence;

    private int taskSequence;

    private int bountySequence;

    private boolean rushActive;

    private int rushTriggerRound;
}
