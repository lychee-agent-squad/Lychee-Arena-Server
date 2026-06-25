package com.huawei.game.config;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class GameConfig {
    /** Match id. */
    private String matchId = "";

    /** Rules version. */
    private String rulesVersion = "4.1";

    /** Random seed hash summary. */
    private String seedHash = "sha256_dev_seed";

    /** Match random seed. */
    private long seed = 0L;

    /** Server startup mode: match or client-debug. */
    private String startupMode = "match";

    /** Client debug visibility level: normal, summary or full. */
    private String debugVisibility = "normal";

    /** Local single-client opponent mode: off, wait or baseline. */
    private String localOpponent = "off";

    /** Camp assignment policy: fixed or swap-by-seed. */
    private String campPolicy = "swap-by-seed";

    /** Player settings. */
    private PlayerConfig player = new PlayerConfig();

    /** Runtime settings. */
    private RuntimeSettings runtimeSettings = new RuntimeSettings();

    /** Output settings. */
    private GameOutput output = new GameOutput();

    /** Map settings. */
    private MapConfig map = new MapConfig();

    /** Lychee rule settings. */
    private LycheeRuleConfig lychee = new LycheeRuleConfig();
}
