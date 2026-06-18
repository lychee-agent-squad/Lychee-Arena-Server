# 服务端启动模式与客户端调试

本文档面向本地玩家调测。正式比赛仍默认使用双客户端模式；`--local-opponent` 只表示单用户本地对手模式，不承担启动模式含义。

## 启动模式

### 正式双客户端模式

不传 `--mode` 时默认为正式模式。

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar
```

### 客户端调试模式

客户端调试模式会在下发给客户端的 `inquire` 消息中增加 `debug` 字段，并在 `debug_replay.txt` 中写入更完整的裁判调试帧。

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug
```

### 单客户端调试模式

单客户端调试模式需要继续使用 `--local-opponent`。它可以和 `--mode client-debug` 组合。

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --local-opponent wait
```

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --local-opponent baseline
```

## 调试视野分级

`--debug-visibility normal`：默认正式视野，不额外输出客户端调试信息。

`--debug-visibility summary`：输出调试元数据、seed、当前模式、玩家摘要，适合普通客户端排查。

`--debug-visibility full`：输出完整裁判视野，包括节点、动作、事件、天气、任务、悬赏、争夺窗口、动作结果和分数预览，适合深度排障。

示例：

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --debug-visibility full
```

旧参数 `-v true` 仍兼容，等价于开启 `full` 视野。

## 固定随机种子

`--seed` 用于固定对局随机种子，方便复现天气、障碍、先后手等由 seed 决定的内容。

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --seed 20260618
```

服务端会在 replay 和 debug 输出中写入 `seed` 与公开 `seedHash`。

## 输出文件

默认输出到启动目录：

- `replay.txt`：公开回放，供回放工具和转播使用。
- `debug_replay.txt`：裁判调试回放，包含客户端提交动作、裁判事件和调试视野。
- `data.csv`：结算结果。

## 验收标准

- 不传新参数时，服务端仍按正式双客户端模式启动。
- `--local-opponent wait|baseline` 语义不变，只负责单用户本地对手。
- `--mode client-debug` 不会自动开启本地对手，必须显式组合 `--local-opponent`。
- `--debug-visibility summary` 的客户端 `inquire.debug` 包含模式、seed、seedHash、玩家摘要，不包含完整裁判节点和原始动作。
- `--debug-visibility full` 的客户端 `inquire.debug` 包含节点、动作、事件、天气、任务、悬赏、争夺窗口、动作结果和分数预览。
- `debug_replay.txt` 开局包含 `debug_start`，每回合包含 `debug_round`。
- `--seed <long>` 可固定对局随机种子；同一地图、规则、客户端动作下可复现对局。
