package com.huawei.game.Game;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class LycheeTaskState {
    private String taskId;

    private String taskTemplateId;

    private String name;

    private String nodeId;

    private String processType;

    private int processRound;

    private int score;

    private int refreshRound;

    private int expireRound;

    private boolean rush;

    private boolean active = true;

    private boolean completed;

    private boolean failed;

    private int ownerPlayerId;
}
