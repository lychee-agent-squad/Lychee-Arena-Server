package com.huawei.game.config;
import lombok.Getter;
import lombok.Setter;
/**
 * @FileName GameOutput
 * @Description
 * @Author ThreeStone
 * @date 2026-06-08
 **/
@Getter
@Setter
public class GameOutput {
    /** 正式回放文件路径。 */
    private String replayFilePath = "./reply.txt";

    /** 调试回放文件路径。 */
    private String debugReplayFilePath = "./debug_reply.txt";

    /** 结算数据文件路径。 */
    private String dataFilePath = "./result.json";
}
