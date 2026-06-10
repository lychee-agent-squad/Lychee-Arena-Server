package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;
/**
 * @FileName GameConfig
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameConfig {
    private String matchId = "match_001";

    private String rulesVersion = "4.1";

    private String seedHash = "sha256_dev_seed";

    private long seed = 0L;

    private boolean debugWithViewRange = false;

    private boolean debugWithoutPlayers = false;

    private PlayerConfig player = new PlayerConfig();

    private RuntimeSettings runtimeSettings = new RuntimeSettings();

    private GameOutput output = new GameOutput();

    private MapConfig map = new MapConfig();

    private LycheeRuleConfig lychee = new LycheeRuleConfig();
}
