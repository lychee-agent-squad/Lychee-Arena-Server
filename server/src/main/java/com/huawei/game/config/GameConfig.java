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
    /** 对战 ID。 */
    private String matchId = "";

    /** 规则版本号。 */
    private String rulesVersion = "4.1";

    /** 随机种子摘要。 */
    private String seedHash = "sha256_dev_seed";

    /** 对战随机种子。 */
    private long seed = 0L;

    /** 是否开启视野范围调试。 */
    private boolean debugWithViewRange = false;

    /** 是否开启无玩家调试。 */
    private boolean debugWithoutPlayers = false;

    /** Server startup mode: match or client-debug. */
    private String startupMode = "match";

    /** Client debug visibility level: normal, summary or full. */
    private String debugVisibility = "normal";

    /** Local single-client opponent mode: off, wait or baseline. */
    private String localOpponent = "off";

    /** 阵营分配策略：fixed 或 swap-by-seed。 */
    private String campPolicy = "swap-by-seed";

    /** 玩家配置。 */
    private PlayerConfig player = new PlayerConfig();

    /** 运行时配置。 */
    private RuntimeSettings runtimeSettings = new RuntimeSettings();

    /** 输出配置。 */
    private GameOutput output = new GameOutput();

    /** 地图配置。 */
    private MapConfig map = new MapConfig();

    /** 荔枝规则配置。 */
    private LycheeRuleConfig lychee = new LycheeRuleConfig();
}
