# 客户端调试使用手册

本文档给客户端开发者使用，用来快速在本地连接服务端、复现问题、查看调试信息。

## 1. 你需要准备什么

- 服务端可执行文件：
  - `E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar`
  - 或 `E:\Lychee-Arena-Server\server\target\server.exe`
- 一个客户端 jar 或客户端工程。
- 默认连接地址：
  - host：`127.0.0.1`
  - port：`30000`

## 2. 推荐启动方式

### 2.1 正常双客户端对战

用于正式验证 L4/L5 或两个真实客户端对战。

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar
```

然后启动两个客户端，分别注册两个不同玩家 ID，例如：

- 红方：`1001`
- 蓝方：`2002`

### 2.2 单客户端调试，对手只等待

适合新客户端刚接协议，只想验证注册、ready、action、inquire 全流程。

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --local-opponent wait --debug-visibility summary --seed 20260618
```

说明：

- 你只启动一个客户端。
- 服务端自动补另一个本地对手。
- 本地对手每回合只提交 `WAIT`。
- 客户端更容易看清自己动作有没有被服务端接受。

### 2.3 单客户端调试，对手按基线路线走

适合验证客户端是否能在有真实推进节奏的对局里正常运行。

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --local-opponent baseline --debug-visibility full --seed 20260618
```

说明：

- `baseline` 对手会自动向宫门移动、验核、再去终点交付。
- 适合排查“为什么没到宫门”“为什么没交付”“为什么回合没推进”等问题。

## 3. 参数含义

`--mode client-debug`

开启客户端调试模式。客户端收到的 `inquire` 消息里会多一个 `debug` 字段。

`--local-opponent wait|baseline`

单客户端模式专用。不要把它理解为启动模式。

- `wait`：本地对手只等待。
- `baseline`：本地对手按基线路线自动行动。

`--debug-visibility summary|full`

调试视野分级。

- `summary`：适合普通客户端调试，只给模式、seed、玩家摘要。
- `full`：适合深度排查，包含节点、动作、事件、天气、任务、悬赏、争夺窗口、动作结果、分数预览。

`--seed 20260618`

固定随机种子。每次用同一个 seed，天气、障碍、先后手等随机结果更容易复现。

## 4. 客户端连接流程

客户端需要按下面顺序和服务端交互：

1. 建立 TCP 连接。
2. 发送注册消息。
3. 收到 `start` 消息。
4. 发送 `ready` 消息。
5. 收到第 1 回合 `inquire`。
6. 每回合发送 `action`。
7. 持续接收下一回合 `inquire`。
8. 最终收到 `game_over` 或查看服务端输出结果文件。

单客户端模式下，你只需要让一个客户端完成这个流程，另一个玩家由服务端自动补齐。

## 5. 客户端重点看哪些返回字段

### 5.1 start 消息

客户端拿到：

- `matchId`：后续 `ready/action` 必须带这个值。
- `players`：确认自己的 `playerId` 和阵营。
- `map` / `nodes` / `edges`：地图与路径。
- `rulesVersion`：规则版本。
- `seedHash`：本局随机种子摘要。

### 5.2 inquire 消息

客户端每回合主要看：

- `round`：当前回合号。
- `phase`：当前阶段，例如 `NORMAL`、`RUSH`。
- `players`：双方位置、状态、鲜度、好果、是否验核、是否交付。
- `nodes`：站点、资源、障碍、守卡等状态。
- `weather`：当前天气和天气预告。
- `tasks`：皇榜任务。
- `bounties`：悬赏信息。
- `contests`：当前窗口争夺。
- `actionResults`：上一回合动作是否被接受。
- `scorePreview`：当前分数预览。
- `debug`：调试模式下才重点使用。

## 6. debug 字段怎么用

### summary 模式

启动：

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --debug-visibility summary --seed 20260618
```

客户端 `inquire.debug` 会包含：

- `startupMode`
- `debugVisibility`
- `localOpponent`
- `viewerPlayerId`
- `seed`
- `seedHash`
- `round`
- `tick`
- `phase`
- `players`

适合判断：

- 当前是不是调试模式。
- 本局 seed 是否固定。
- 自己连的是不是正确玩家 ID。
- 双方基础状态是否正常。

### full 模式

启动：

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --debug-visibility full --seed 20260618
```

客户端 `inquire.debug` 会额外包含：

- `nodes`
- `actions`
- `events`
- `weather`
- `tasks`
- `bounties`
- `contests`
- `actionResults`
- `scorePreview`

适合判断：

- 客户端提交的动作是否进入服务端。
- 服务端为什么判定动作无效。
- 是否正在窗口争夺。
- 是否因为天气、障碍、守卡、处理读条导致无法移动。
- 为什么任务分、悬赏分、交付分没有变化。

## 7. 服务端输出文件怎么看

默认输出在服务端启动目录，或 `-r` 指定目录。

### replay.txt

公开回放文件。给回放工具、3D 转播、赛后分析使用。

### debug_replay.txt

裁判调试文件。客户端排查问题优先看这个。

里面会有：

- `debug_start`：本局启动配置、seed、输出路径、玩家信息。
- `debug_round`：每回合动作、事件、节点、天气、分数预览等。

### data.csv

结算结果文件。看最终双方得分、是否送达、鲜度、好果、任务分、罚分等。

## 8. 常见问题排查

### 客户端一直等不到 start

双客户端模式下必须两个真实客户端都注册。

如果只跑一个客户端，请用：

```powershell
--local-opponent wait
```

或：

```powershell
--local-opponent baseline
```

### action 被拒绝

优先检查：

- `matchId` 是否和 start 中一致。
- `round` 是否和当前 inquire 一致。
- 是否重复提交同一回合动作。

然后看：

- `inquire.actionResults`
- `inquire.debug.events`
- `debug_replay.txt`

### 天气、障碍、先后手每次不一样

启动时加固定 seed：

```powershell
--seed 20260618
```

### 客户端看不到完整裁判状态

启动时使用：

```powershell
--mode client-debug --debug-visibility full
```

### 只想验证客户端协议，不想被对手干扰

使用：

```powershell
--mode client-debug --local-opponent wait --debug-visibility summary
```

## 9. 推荐调试组合

### 新客户端第一次联调

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --local-opponent wait --debug-visibility summary --seed 20260618
```

### 排查策略为什么没送达

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --local-opponent baseline --debug-visibility full --seed 20260618
```

### 两个客户端正式对战但需要复现

```powershell
java -jar E:\Lychee-Arena-Server\server\target\Lychee-Arena-Server-1.0.0-SNAPSHOT.jar --mode client-debug --debug-visibility full --seed 20260618
```

这个模式不自动补本地对手，仍然需要两个真实客户端连接。

## 10. 验收标准

- 单客户端使用 `--local-opponent wait` 能收到 `start` 和 `inquire`。
- 单客户端使用 `--local-opponent baseline` 时，本地对手会自动向宫门和终点推进。
- 客户端 `action` 带正确 `matchId` 和 `round` 后，不应被误判为过期或重复。
- `summary` 模式下，客户端能看到 `inquire.debug.players` 和 seed 信息。
- `full` 模式下，客户端能看到 `inquire.debug.actions/events/nodes/weather/scorePreview`。
- 同一 `--seed` 下，同一客户端动作序列应能复现同一局关键过程。
