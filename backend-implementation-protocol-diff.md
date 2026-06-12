# 服务端实现与设计文档差异及通信协议说明建议

日期：2026-06-12

基准资料：

- 设计文档：`C:\Users\Administrator\Desktop\游戏\一骑红尘：荔枝争运战 游戏逻辑设计文档.md`
- 服务端工程：`E:\Lychee-Arena-Server`
- 技术栈：Maven + Java 8 + Netty

## 1. 总体结论

当前服务端已经覆盖定稿设计文档中的主体玩法：两名真实客户端接入、地图路线移动、鲜度损耗、资源、天气、设卡、攻坚、强制通行、皇榜任务、破关悬赏、小分队、窗口争夺、宫宴冲刺、交付结算、Replay 和结果输出。

但当前实现和设计文档仍存在几类重点差异：

1. 对局标识已改为每局启动时生成唯一 `matchId`，并统一写入 start、inquire、over、Replay 和赛果输出。
2. 服务端默认 `rulesVersion` 是 `4.1`，设计文档版本是 `4.8.5`。
3. 实际动作超时配置是 `roundMaxTimeout=1000ms`，设计文档动作提交截止写的是 `800ms`。
4. 服务端允许 `BREAK_ORDER` 绑定 `WINDOW_CARD` 并给窗口点数加成，但设计文档说明破关令不影响窗口出牌。
5. 窗口争夺已经加入“重复平局兜底”扩展，设计文档原规则没有该服务端兜底。
6. 实时协议字段比设计文档第 10 章更多，部分字段属于兼容或内部字段，没有完整中文解释。
7. `actionResults` 当前按玩家只返回一个首动作结果，不能完整表达一个回合内主动作、小分队动作、窗口牌的逐条结果。
8. 断线处理当前会直接结束比赛，和“超时/断连/退赛后仍可继续结算另一方”的理想赛制有差异。

如果这版协议要直接发给玩家，必须附带“英文字段中文注释字典”和“枚举/错误码/事件码中文说明”。只给 JSON 示例不够，玩家会看不懂 `contestId`、`frozenGoodFruit`、`WINDOW_DRAW_RETRY_LIMIT`、`BREAK_ORDER_WINDOW_BONUS` 等字段的含义。

## 2. 功能实现差异

| 模块 | 设计文档要求 | 当前服务端实现 | 差异和建议 |
| --- | --- | --- | --- |
| 对局人数 | 两个客户端连接服务端进行红蓝对战。 | `Director.requireTwoPlayers()` 强制 `player.number == 2`。 | 已符合。 |
| 对局 ID | `matchId` 是本局唯一标识。 | 服务端开局时按时间、红蓝双方玩家 ID 和随机串生成唯一 `matchId`。 | 已适配；客户端必须从 start/inquire 读取并在 action 中原样回传。 |
| 规则版本 | 设计文档版本为 `4.8.5`。 | 默认 `rulesVersion: "4.1"`。 | 建议改成 `4.8.5`，否则玩家会以为协议和规则不是定稿版。 |
| 随机种子 | 实时 start 不下发 seed，Replay 下发完整 seed。 | `Director.resolveMatchSeed()` 会生成随机 seed，实时下发 `seedHash`，Replay 写 `seed`。 | 已符合。 |
| 地图配置 | 加载统一地图配置，包含节点、路线、渲染路径。 | 当前加载 `classpath:maps/map_config.json`，资源目录已收敛到 `server/src/main/resources/maps`。 | 已符合。 |
| 回合时长 | 设计文档动作提交截止写 `800ms`。 | 配置 `roundMaxTimeout: 1000`，定时器每 `200ms` 检查。 | 协议说明必须按当前服务端写 `1000ms`，或改代码/配置与设计一致。 |
| 注册信息 | `registration` 包含 `playerId/playerName/version`。 | 服务端接收同字段，并把 `playerName` 裁剪到 16 字符、`version` 裁剪到 8 字符。 | 协议说明需补充长度限制。 |
| 阵营绑定 | 红蓝双方参与。 | 未配置 `joinIds` 时按玩家 ID 排序绑定红蓝；配置 `joinIds` 时按数组绑定。 | 协议说明需告诉玩家不要假设先连必为红方。 |
| 主车队移动 | 基于站点和路线边结算，不用坐标提交动作。 | `MOVE` 使用 `targetNodeId`，服务端通过 `edges` 找边。 | 已符合。建议新增 `legalMoves` 降低客户端寻路负担。 |
| 主动 WAIT / 系统 WAIT | 主动 WAIT 悬停，系统 WAIT 惯性滑行。 | 服务端区分 `serverGeneratedMissingAction`，超时补 WAIT。 | 已符合。`serverGeneratedMissingAction` 是服务端内部字段，不应要求客户端提交。 |
| 鲜度和好坏果 | 按路线、天气、处理状态损耗，低鲜度转坏果。 | 已实现 `FRESHNESS_DROP`、`GOOD_TO_BAD` 等事件。 | 已符合。 |
| 资源领取/使用 | 资源领取读条；资源效果包括冰鉴、马、令牌、探报、船权。 | 已实现 `CLAIM_RESOURCE`、`USE_RESOURCE` 和 `resourceStock/resources/buffs`。 | 已符合。实时 start 的 `resources` 为空，实际库存在 `nodes[].resourceStock`。 |
| 天气 | 实时只下发当前天气和进入预告窗口的天气。 | `weather.active` 和 `weather.forecast` 按当前 round 生成，不暴露完整天气序列。 | 已符合隐藏信息要求。 |
| 皇榜任务 | 普通任务、终局任务、任务过期、任务得分。 | 已实现 `TASK_REFRESH`、`TASK_COMPLETE`、`TASK_EXPIRE`、`TASK_RETRO_COMPLETE`。 | 基本符合。配置 `maxInstances=8` 是普通任务 6 个加冲刺任务 2 个，协议说明需解释。 |
| 未交付结算 | 交付、好果、鲜度、时间分归零；任务最多 40，悬赏最多 15。 | 代码默认 `unfinishedTaskScoreCap=40`、`unfinishedBountyScoreCap=15`。 | 符合规则，但 `lychee-rule-set.json` 只显式写了任务上限，建议补充悬赏上限配置项。 |
| 设卡/攻坚/强制通行 | 关隘和节点可设卡、攻坚、缴税强通。 | 已实现 `SET_GUARD`、`BREAK_GUARD`、`FORCED_PASS`。 | 已符合。 |
| 障碍/清障 | 设计有清障和小分队清障。 | 服务端额外开放主车队 `CLEAR` 动作，且支持 `SQUAD_CLEAR`。 | `CLEAR` 需要写入玩家动作协议，否则玩家不知道可以使用。 |
| 节点处理/码头 | 设计按节点 `processType` 读条。 | 服务端动作枚举包含 `PROCESS` 和小写 `dock`。 | 这两个动作没有在设计文档动作清单中完整展开，必须在玩家协议中说明。建议后续把小写 `dock` 改成大写枚举或明确为兼容别名。 |
| 小分队 | 每回合最多一个小分队动作，落地顺序为增援、削弱、清障、探路。 | 配置和服务已实现 `SQUAD_SCOUT/CLEAR/REINFORCE/WEAKEN`。 | 已符合。 |
| 窗口争夺基础规则 | 同 Tick 同对象触发三拍窗口；点数相同判 `DRAW`。 | 已实现 `WINDOW_CONTEST_START/CARD_REVEAL/END/DRAW`。 | 基本符合。 |
| 窗口重复平局 | 设计原规则没有强行判胜。 | 服务端新增 `maxDrawRepeatsPerObject=2` 和 `WINDOW_DRAW_RETRY_LIMIT`，第三次同对象同 Tick 争抢会拒绝双方动作。 | 这是服务端兜底扩展，必须写入玩家协议和策略说明。 |
| 窗口保护/过期冻结 | 设计要求窗口中冻结自然过期，并有胜者保护处理期。 | 当前代码未看到明确 `CONTEST_GRACE_*` 状态下发；胜者通常直接进入读条或立即获得结果。 | 建议补专项测试确认；如确实未实现，需要补窗口保护期，或从设计文档删除该规则。 |
| 破关令和窗口牌 | 设计文档说明 `BREAK_ORDER` 不影响 `WINDOW_CARD`。 | 服务端配置 `BREAK_ORDER.bindActions` 包含 `WINDOW_CARD`，代码会触发 `BREAK_ORDER_WINDOW_BONUS`。 | 重点差异。需要二选一：要么改服务端移除窗口加成，要么修订设计文档和玩家协议。 |
| 安全区 | 终点安全区禁止干扰性动作。 | `SAFE_ZONE_FORBIDDEN` 已实现，配置中列出禁用动作。 | 已符合。 |
| 交付后动作惩罚 | 交付后继续提交干扰动作应扣分。 | 已实现 `POST_DELIVER_PENALTY`。 | 已符合。 |
| 断线/退赛 | 设计结算流程包含超时、断连、退赛处理。 | 未提交动作会累计 missing；但 socket `breakDown()` 会直接 `gameOver()`。 | 如比赛规则希望另一方继续完成，应优化断线逻辑，不要立即结束整局。 |
| Replay | 设计说回放文件一行一帧，无 5 字节前缀。 | 默认配置和开局后 `MatchOutputPaths` 均统一为工程根目录下的 `replay.txt`。 | 已统一公开文件名；已有 `replay-reference.md` 可作为字段说明基础。 |

## 3. 通信协议差异

### 3.1 长度前缀

设计文档要求：

```text
5 位消息体字节长度前缀 + UTF-8 JSON 消息体
```

当前服务端入站解码按 UTF-8 字节数处理，能处理粘包和分包。服务端出站时会先把非 ASCII 字符转成 `\uXXXX`，再用转义后字符串长度写 5 位前缀。因为转义后的 JSON 是 ASCII 字符串，所以长度通常等同于字节数。

对玩家说明时必须写清楚：

- 客户端发送时，长度前缀必须是 JSON 消息体的 UTF-8 字节数。
- 服务端返回的中文内容可能是 Unicode 转义形式，例如 `\u5cad\u5357`。
- 客户端要先按 5 位长度拆包，再用 JSON 解析，不要按换行拆包。
- Replay 文件不使用 5 位长度前缀，它是 NDJSON，每行一个 JSON。

### 3.2 消息流程

设计流程和当前服务端基本一致：

```text
Client -> Server: registration
Server -> Client: start
Client -> Server: ready
Server -> Client: inquire
Client -> Server: action
Server -> Client: inquire
...
Server -> Client: over
```

差异点：

- `registration` 后只有两名玩家都注册才会下发 `start`。
- `ready` 后只有两名玩家都 ready 才会下发第 1 帧 `inquire`。
- 当前动作回合窗口按 `roundMaxTimeout=1000ms` 结算，不是设计示例里的 `800ms`。
- `action.matchId` 当前为空时不会被拒绝，只有非空且不等于服务端 `matchId` 才返回 `MATCH_ID_MISMATCH`。对玩家仍应要求必须填写。

### 3.3 start 消息

设计示例中 start 包含 `resources`、`taskTemplates`，但当前服务端实时 start 只下发地图和公开元数据，资源库存、任务候选、完整天气留在权威状态和 Replay 中。

当前 start 重点差异：

- `matchId` 由服务端每局启动时生成，例如 `match_yyyyMMdd_HHmmss_SSS_1001_vs_2002_a9f31c7b`。
- `rulesVersion` 默认是 `4.1`。
- `seedHash` 会随随机 seed 生成。
- `resources` 和 `taskTemplates` 字段存在，但通常为空数组。
- 完整 `weatherSchedule` 不在实时 start 下发，只在 Replay start 中下发。

### 3.4 inquire 消息

设计文档第 10 章列出了常用字段，但当前服务端实际还会下发：

- `rulesVersion`
- `edges`
- `players[].routeType`
- `players[].moveProgress`
- `players[].moveProgressRound`
- `players[].currentEdgeCost`
- `players[].retiredRound`
- `players[].missingActionRounds`
- `players[].illegalActionCount`
- `players[].penaltyScore`
- `players[].breakOrderReady`
- `players[].rushTacticUsedCount`
- `players[].resources`
- `players[].totalScore/taskScore/bountyScore/scoreDetail`
- `players[].supplies/morale`
- `nodes[].x/y/processType/processRound/start/terminal/guardBlockCount/keyPassCombatCount/obstacleType`

协议对玩家需要说明：

- `players[].position` 不会出现，符合隐藏信息要求。
- `edges` 是客户端寻路和合法移动判断的主要依据。
- 当前没有 `legalMoves` 字段，客户端需要自己从 `currentNodeId` 和 `edges` 推导可移动节点。
- `supplies` 当前等同于 `totalScore`，`morale` 当前等同于 `goodFruit`，属于兼容字段，不建议策略依赖。

### 3.5 action 消息

设计文档列出的动作基本覆盖当前主流程，但当前服务端动作枚举更多：

```text
WAIT, MOVE, DELIVER, VERIFY_GATE,
SET_GUARD, BREAK_GUARD, FORCED_PASS,
CLAIM_RESOURCE, USE_RESOURCE, CLAIM_TASK,
CLEAR, PROCESS, dock,
SQUAD_SCOUT, SQUAD_CLEAR, SQUAD_REINFORCE, SQUAD_WEAKEN,
WINDOW_CARD,
RUSH_SPEED, RUSH_PROTECT, BREAK_ORDER
```

对外协议必须补充：

- `CLEAR` 是主车队清障动作。
- `PROCESS` 是节点处理动作，用于驿站、换乘、水路转运、关隘转运等读条。
- `dock` 是码头登船动作，当前为小写枚举，建议作为兼容动作说明。
- `serverGeneratedMissingAction` 是服务端内部字段，客户端不要提交。
- `actions[].systemGenerated` 是服务端内部字段，客户端不要提交。

### 3.6 actionResults

当前 `actionResults` 的实际含义是“上一结算帧每个玩家动作包的概览结果”。

注意差异：

- 一个玩家一回合可能提交主动作、小分队动作、窗口牌等多条动作。
- 当前 `actionResults[].action` 只取动作包里的第一条动作名称。
- 如果同一动作包里有部分动作成功、部分动作失败，`actionResults` 不能完整表达逐条结果。
- 详细规则事件需要结合 `events` 查看。

优化建议：

- 把 `actionResults` 改成逐动作粒度，例如增加 `actionIndex`、`category`、`targetNodeId`、`taskId`、`contestId`。
- 对主动作、小分队动作、窗口牌分别返回结果，避免玩家误判。

### 3.7 error 消息和错误码

设计文档列了一批错误码，当前代码还会出现更多错误码和事件错误码。对玩家必须提供中文错误码表。

当前代码中可见的重点错误码包括：

| 错误码 | 中文说明 |
| --- | --- |
| `INVALID_JSON` | JSON 格式错误。 |
| `INVALID_LENGTH_PREFIX` | 5 位长度前缀非法。 |
| `MATCH_ID_MISMATCH` | 动作包对局 ID 与服务端当前对局不一致。 |
| `ACTION_TOO_LATE` | 动作 round 与服务端当前 round 不一致，通常是超时或旧帧动作。 |
| `DUPLICATE_ACTION` | 同一玩家同一 round 重复提交动作。 |
| `INVALID_ACTION` | 非法动作总类。 |
| `INVALID_ACTION_TYPE` | 动作类型或枚举值非法。 |
| `INVALID_ACTION_CONFLICT` | 同一类别动作冲突，例如同回合提交多个主动作或多个窗口牌。 |
| `ACTION_REJECTED` | 动作被规则拒绝的通用消息。 |
| `TARGET_NOT_FOUND` | 目标节点、任务或对象不存在。 |
| `TARGET_NOT_REACHABLE` | 目标不可达或没有合法路径。 |
| `MOVE_EDGE_NOT_FOUND` | 当前节点到目标节点没有路线边。 |
| `NOT_AT_TARGET_NODE` | 玩家不在动作要求的目标节点。 |
| `RESOURCE_NOT_ENOUGH` | 资源、好果、坏果或窗口牌成本不足。 |
| `PROCESS_NOT_AVAILABLE` | 当前节点不支持该处理动作。 |
| `TASK_NOT_FOUND` | 皇榜任务不存在。 |
| `TASK_EXPIRED` | 皇榜任务已过期。 |
| `TASK_REQUIREMENT_NOT_MET` | 皇榜任务条件不满足。 |
| `WINDOW_DRAW_RETRY_LIMIT` | 同一争夺对象重复平局达到上限，本次双方同 Tick 争抢被拒绝。 |
| `SAFE_ZONE_FORBIDDEN` | 安全区禁止该动作。 |
| `DELIVER_NOT_VERIFIED` | 未完成宫门验核，不能交付。 |
| `DELIVER_NOT_AT_TERMINAL` | 不在终点，不能交付。 |
| `VERIFY_GATE_ALREADY_DONE` | 已完成验核，不需要重复验核。 |
| `RUSH_TACTIC_INVALID_BINDING` | 宫宴冲刺急策绑定动作非法。 |
| `HORSE_BUFF_CONFLICT` | 马类增益冲突或覆盖规则触发。 |
| `OBSTACLE_NOT_FOUND` | 目标节点不存在可清除障碍。 |
| `SQUAD_FAILED` | 小分队动作失败。 |

### 3.8 over 消息

设计文档示例包含主要结算字段。当前服务端 `GameOverPlayer` 还包含兼容字段：

- `retired`
- `progress`
- `penaltyScore`
- `totalGold`
- `timeRound`
- `overRound`

对玩家说明：

- `totalScore` 是正式总分。
- `totalGold` 是兼容旧字段，当前等同或近似总分，不建议策略依赖。
- `scoreDetail` 是最终得分明细，应优先用于复盘解释。

## 4. 玩家协议英文字段中文注释清单

本节是“发给玩家的协议说明书”必须覆盖的字段字典。后续正式文档建议按以下表结构维护：

```text
英文字段 | 中文名 | 类型 | 出现位置 | 是否客户端必填 | 中文说明 | 示例
```

### 4.1 通用外层字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `msg_name` | 消息名称 | string | 所有实时消息 | 标识消息类型，例如 `registration`、`start`、`ready`、`inquire`、`action`、`error`、`over`。 |
| `msg_data` | 消息内容 | object | 所有实时消息 | 消息主体对象，不同 `msg_name` 下结构不同。 |

### 4.2 registration / ready 字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `playerId` | 玩家 ID | number | registration、ready | 玩家唯一编号，两名玩家不能相同。 |
| `playerName` | 玩家名称 | string | registration | 展示名称，服务端最多保留 16 个字符。 |
| `version` | 客户端版本 | string | registration | 客户端程序版本，服务端最多保留 8 个字符。 |

### 4.3 start 字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `matchId` | 对局 ID | string | start、inquire、action、over、replay | 本局唯一标识；服务端每局启动时生成，客户端需要在后续 action 中原样回传。 |
| `rulesVersion` | 规则版本 | string | start、inquire、over、replay | 服务端规则版本；当前默认 `4.1`，建议调整为设计文档 `4.8.5`。 |
| `seedHash` | 随机种子摘要 | string | start | 随机种子的哈希值，实时协议不下发完整 seed。 |
| `round` | 回合号 | number | start、inquire、action、actionResults | 从 1 开始的结算帧编号。 |
| `tick` | 帧序号 | number | start、inquire、replay | 当前实现为 `round - 1`。 |
| `durationRound` | 最大持续回合数 | number | start、replay | 比赛最大回合数。 |
| `map` | 地图对象 | object | start、replay | 地图渲染和逻辑配置对象。 |
| `players` | 玩家列表 | array | start、inquire、over、replay | 玩家或队伍状态列表。 |
| `nodes` | 地图节点列表 | array | start、inquire、replay | 站点配置或站点状态。 |
| `edges` | 地图路线列表 | array | start、inquire、replay | 站点之间的路线边，用于移动和寻路。 |
| `routePaths` | 路线渲染折线 | array | start、replay | 前端播放移动时使用的折线数据。 |
| `resources` | 资源列表 | array | start | 当前实时 start 通常为空；实际库存看 `nodes[].resourceStock`。 |
| `taskTemplates` | 任务模板列表 | array | start | 当前实时 start 通常为空；实际任务看 `inquire.tasks`。 |

### 4.4 map / node / edge 字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `schemaVersion` | 地图结构版本 | string | map | 地图配置结构版本。 |
| `mapId` | 地图 ID | string/object | map、replay | 地图唯一标识。 |
| `mapName` | 地图名称 | string | map | 地图展示名称。 |
| `designVersion` | 地图设计版本 | string | map | 地图内容设计版本。 |
| `mapConfigFile` | 地图配置文件名 | string | map、replay | 例如 `map_config.json`。 |
| `data` | 地图栅格数据 | string | map | 从左到右、从上到下展开的地图编码。 |
| `maxX` | 地图宽度 | number | map | X 方向格子数量。 |
| `maxY` | 地图高度 | number | map | Y 方向格子数量。 |
| `layers` | 地图分层数据 | object | map | 例如地形层、物件层、天气层。 |
| `nodeId` | 站点 ID | string | nodes、tasks、bounties、actions | 站点唯一编号，例如 `S10`。 |
| `code` | 地图节点编码 | number | start.nodes | 渲染和地图识别编码。 |
| `name` | 名称 | string | nodes、tasks | 站点名或任务名。 |
| `x` | 地图 X 坐标 | number | nodes | 站点 X 坐标。 |
| `y` | 地图 Y 坐标 | number | nodes | 站点 Y 坐标。 |
| `type` | 类型 | string | start.nodes、events | 地图节点类型或事件类型别名。 |
| `icon` | 图标标识 | string | start.nodes | 前端渲染图标。 |
| `nodeType` | 站点类型 | string | nodes | 例如起点、驿站、关隘、宫门、终点等。 |
| `processType` | 处理类型 | string | nodes、tasks、currentProcess | 节点或任务要求的读条类型。 |
| `processRound` | 处理回合数 | number | nodes、tasks | 完成读条需要的回合数。 |
| `start` | 是否起点 | boolean | nodes | 是否为起点站点。 |
| `terminal` | 是否终点 | boolean | nodes | 是否为终点站点。 |
| `visible` | 是否可见 | boolean | nodes | 当前版本通常为公开可见。 |
| `edgeId` | 路线边 ID | string | edges | 路线唯一编号。 |
| `fromNode` | 起点节点 | string | edges | 路线起点站点 ID。 |
| `toNode` | 终点节点 | string | edges | 路线终点站点 ID。 |
| `fromNodeId` | 起点节点别名 | string | edges | 与 `fromNode` 同义兼容字段。 |
| `toNodeId` | 终点节点别名 | string | edges | 与 `toNode` 同义兼容字段。 |
| `routeType` | 路线类型 | string | edges、players | 例如官道、水路、山路、支路、宫道。 |
| `distance` | 路线距离 | number | edges | 基础通行成本。 |
| `bidirectional` | 是否双向 | boolean | edges | 是否允许双向通行。 |
| `pathId` | 渲染路径 ID | string | edges | 对应前端路线折线。 |

### 4.5 inquire 顶层字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `phase` | 比赛阶段 | string | inquire、replay | `NORMAL` 普通阶段，`RUSH` 宫宴冲刺，`ENDED` 已结束。 |
| `weather` | 天气状态 | object | inquire、replay | 包含当前天气和预告天气。 |
| `tasks` | 皇榜任务列表 | array | inquire、replay | 当前已刷新任务。 |
| `bounties` | 悬赏列表 | array | inquire、replay | 当前破关悬赏。 |
| `contests` | 窗口争夺列表 | array | inquire、replay | 尚未结算的窗口争夺。 |
| `events` | 事件列表 | array | inquire | 当前可见事件。 |
| `messages` | 回放消息列表 | array | replay.round | Replay 中的事件列表，含义接近实时 `events`。 |
| `actionResults` | 动作结果列表 | array | inquire | 上一结算帧动作包概览结果。 |
| `scorePreview` | 分数预览 | object | inquire | 当前公开临时分数。 |

### 4.6 players 状态字段

| 英文字段 | 中文名 | 类型 | 说明 |
| --- | --- | --- | --- |
| `playerId` | 玩家 ID | number | 玩家唯一编号。 |
| `camp` | 阵营编号 | number | 红蓝阵营的数字编号。 |
| `teamId` | 队伍 ID | string | `RED` 或 `BLUE`。 |
| `playerName` | 玩家名称 | string | 注册时的展示名称。 |
| `name` | 名称 | string | start/replay 中的玩家名称字段。 |
| `online` | 是否在线 | boolean | 当前连接状态。 |
| `state` | 主车队状态 | string | 例如 `WAITING`、`MOVING`、`PROCESSING`、`RESTING`、`DELIVERED`。 |
| `currentNodeId` | 当前站点 ID | string | 停靠时为所在站点；移动时为路线起点。 |
| `nextNodeId` | 下一站点 ID | string | 移动目标站点。 |
| `routeEdgeId` | 当前路线边 ID | string | 移动时所在路线。 |
| `routeType` | 当前路线类型 | string | 当前路线边类型。 |
| `moveProgress` | 移动进度比例 | number | 旧兼容进度字段。 |
| `moveProgressRound` | 移动进度回合数 | number | 旧兼容进度字段。 |
| `currentEdgeCost` | 当前路线成本 | number | 当前路线通行成本。 |
| `edgeProgressPermille` | 路线进度千分比 | number | 0 到 1000，用于前端插值。 |
| `edgeProgressMs` | 已推进毫秒数 | number | 当前路线已累计推进时间。 |
| `edgeTotalMs` | 总通行毫秒数 | number | 当前路线总通行时间。 |
| `freshness` | 鲜度 | number | 荔枝新鲜度。 |
| `goodFruit` | 好果数量 | number | 可支配好果。 |
| `badFruit` | 坏果数量 | number | 可用于破防等动作。 |
| `verified` | 是否完成验核 | boolean | 是否完成朱雀门验核。 |
| `delivered` | 是否已交付 | boolean | 是否已在终点完成交付。 |
| `retired` | 是否退赛 | boolean | 是否因失联或规则被判退赛。 |
| `retiredRound` | 退赛回合 | number | 退赛发生的回合。 |
| `deliverRound` | 交付回合 | number | 完成交付的回合，over/replay 中常见。 |
| `missingActionRounds` | 缺失动作回合数 | number | 未按时提交动作的累计或连续计数。 |
| `illegalActionCount` | 非法动作次数 | number | 被规则拒绝的动作次数。 |
| `penaltyScore` | 扣分 | number | 非法动作和交付后动作产生的扣分。 |
| `breakOrderReady` | 破关令准备状态 | boolean | 是否处于可使用或已准备破关令的状态。 |
| `rushTacticUsedCount` | 已用急策次数 | number | 宫宴冲刺急策已使用次数。 |
| `currentProcess` | 当前读条 | object/null | 正在处理的资源、任务、设卡、验核等动作。 |
| `frozenGoodFruit` | 冻结好果 | number | 读条期间冻结、尚未最终支付的好果。 |
| `squadAvailable` | 可用小分队人手 | number | 尚可派出的小分队资源。 |
| `squadInFlight` | 在途小分队数量 | number | 已派出但未落地的小分队动作数。 |
| `guardActionPoint` | 护卫行动点 | number | 窗口牌 `BING_ZHENG` 使用资源。 |
| `resources` | 携带资源表 | object | 玩家已持有资源数量。 |
| `buffs` | 增益列表 | array | 当前生效的马、护果、急策等增益。 |
| `totalScore` | 当前总分 | number | 当前公开总分。 |
| `taskScore` | 皇榜任务分 | number | 已获得皇榜任务分。 |
| `bountyScore` | 悬赏分 | number | 已获得破关悬赏分。 |
| `scoreDetail` | 得分明细 | object/null | 交付或结算后的分项得分。 |
| `supplies` | 补给兼容字段 | number | 当前等同于 `totalScore`，不建议玩家策略依赖。 |
| `morale` | 士气兼容字段 | number | 当前等同于 `goodFruit`，不建议玩家策略依赖。 |
| `totalGold` | 旧版金币兼容字段 | number | over/replay 兼容字段，优先使用 `totalScore`。 |
| `progress` | 进度兼容字段 | number | over/replay 兼容字段，需明确是否仍使用。 |
| `totalKilled` | 淘汰数兼容字段 | number | replay 旧字段，当前玩法不建议依赖。 |
| `buff` | 旧版增益兼容字段 | string | replay 旧字段，优先使用 `buffs`。 |

### 4.7 currentProcess / buffs / scoreDetail 字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `type` | 类型 | string | currentProcess、buffs、events | 读条类型、增益类型或事件类型。 |
| `targetNodeId` | 目标站点 ID | string | currentProcess、actions、events | 当前读条或动作目标。 |
| `remainingRound` | 剩余回合 | number | currentProcess、buffs | 读条或增益剩余回合。 |
| `totalRound` | 总回合 | number | currentProcess | 读条总回合数。 |
| `progress` | 进度比例 | number | currentProcess、over | 读条完成进度。 |
| `moveMultiplier` | 移动倍率 | number | buffs | 移动耗时倍率，越小越快。 |
| `freshnessMultiplier` | 鲜度损耗倍率 | number | buffs、weatherSchedule | 鲜度损耗倍率。 |
| `delivery` | 交付分 | number | scoreDetail | 送达基础分。 |
| `goodFruit` | 好果分 | number | scoreDetail | 好果对应分数。 |
| `freshness` | 鲜度分 | number | scoreDetail | 鲜度对应分数。 |
| `time` | 时间分 | number | scoreDetail | 越早交付越高。 |
| `tasks` | 皇榜任务分 | number | scoreDetail | 计入总分的任务分。 |
| `bounty` | 悬赏分 | number | scoreDetail | 计入总分的悬赏分。 |
| `penalty` | 扣分 | number | scoreDetail | 计入总分的扣分。 |
| `total` | 总计 | number | scoreDetail | 分项加总后的总分。 |

### 4.8 node 状态字段

| 英文字段 | 中文名 | 类型 | 说明 |
| --- | --- | --- | --- |
| `guard` | 设卡状态 | object/null | 节点上的防守卡。 |
| `ownerTeamId` | 归属队伍 ID | string | 设卡或悬赏归属队伍。 |
| `defense` | 当前防御值 | number | 设卡剩余防御。 |
| `maxDefense` | 最大防御值 | number | 该卡防御上限。 |
| `completeRound` | 完成回合 | number | 设卡完成回合。 |
| `ageRound` | 存在回合数 | number | 设卡已存在多久。 |
| `resourceVisible` | 资源是否可见 | boolean | 当前版本通常为 true。 |
| `resourceStock` | 资源库存 | object | 节点上可领取资源数量。 |
| `effectiveCombatCount` | 有效交火次数 | number | 节点攻防热度。 |
| `guardBlockCount` | 设卡阻挡次数 | number | 用于悬赏触发。 |
| `keyPassCombatCount` | 关键关隘交火次数 | number | 用于关键悬赏触发。 |
| `hasObstacle` | 是否有障碍 | boolean | 节点是否有障碍。 |
| `obstacleType` | 障碍类型 | string | 例如落石、洪水、断桥等。 |
| `canWindow` | 是否可窗口争夺 | boolean | 是否允许触发窗口争夺。 |
| `scouted` | 探路标记列表 | array | 己方可见的探路加速标记。 |
| `remainRound` | 剩余回合 | number | 探路或天气剩余回合。 |
| `processReduceRound` | 处理减免回合 | number | 探路带来的处理回合减免。 |

### 4.9 weather / tasks / bounties / contests 字段

| 英文字段 | 中文名 | 类型 | 出现位置 | 说明 |
| --- | --- | --- | --- | --- |
| `active` | 当前生效列表 | array | weather、tasks、bounties | 天气中表示当前生效天气；任务/悬赏中表示是否生效。 |
| `forecast` | 天气预告列表 | array | weather | 已进入预告窗口的天气。 |
| `weatherId` | 天气 ID | string | weather、replay | 天气事件唯一编号。 |
| `region` | 作用区域 | string | weather | `ALL`、`WATER`、`MOUNTAIN` 等。 |
| `startRound` | 开始回合 | number | forecast、weatherSchedule | 天气开始回合。 |
| `durationRound` | 持续回合 | number | forecast、weatherSchedule | 天气持续时间。 |
| `taskId` | 任务 ID | string | tasks、actions、contests | 皇榜任务唯一编号。 |
| `taskTemplateId` | 任务模板 ID | string | tasks | 任务模板编号，例如 `T01`。 |
| `score` | 任务分值 | number | tasks | 完成该任务可得分数。 |
| `refreshRound` | 刷新回合 | number | tasks | 任务出现的回合。 |
| `expireRound` | 过期回合 | number | tasks | 任务失效回合。 |
| `rush` | 是否冲刺任务 | boolean | tasks | 是否宫宴冲刺阶段任务。 |
| `completed` | 是否完成 | boolean | tasks、bounties | 是否已经完成。 |
| `failed` | 是否失败 | boolean | tasks | 是否已失败。 |
| `ownerPlayerId` | 归属玩家 ID | number | tasks | 完成或占有该任务的玩家。 |
| `bountyId` | 悬赏 ID | string | bounties | 悬赏唯一编号。 |
| `bountyType` | 悬赏类型 | string | bounties | 普通悬赏或关键悬赏。 |
| `triggerReason` | 触发原因 | string | bounties | 触发悬赏的规则原因。 |
| `triggerRound` | 触发回合 | number | bounties | 悬赏生成回合。 |
| `cooldownUntilRound` | 冷却结束回合 | number | bounties | 下一次可触发同类悬赏的回合。 |
| `rewardScore` | 奖励分数 | number | bounties | 完成悬赏获得分。 |
| `rewardResourceType` | 奖励资源类型 | string/null | bounties | 未完成悬赏实时视图中会隐藏。 |
| `winnerPlayerId` | 获胜玩家 ID | number | bounties、over | 悬赏或整局获胜玩家。 |
| `contestId` | 窗口争夺 ID | string | contests、WINDOW_CARD | 窗口争夺唯一编号。 |
| `contestType` | 争夺类型 | string | contests | `RESOURCE`、`TASK`、`GATE`、`DOCK`、`PASS`、`OBSTACLE`。 |
| `redPlayerId` | 红方玩家 ID | number | contests | 红方参赛玩家。 |
| `bluePlayerId` | 蓝方玩家 ID | number | contests | 蓝方参赛玩家。 |
| `initiatorPlayerId` | 发起玩家 ID | number | contests | 触发窗口的玩家。 |
| `roundIndex` | 当前拍数 | number | contests | 三拍窗口中的第几拍。 |
| `totalRounds` | 总拍数 | number | contests | 固定为 3。 |
| `redPoint` | 红方点数 | number | contests | 红方累计窗口点数。 |
| `bluePoint` | 蓝方点数 | number | contests | 蓝方累计窗口点数。 |
| `redCostCount` | 红方消耗数量 | number | contests | 红方窗口牌消耗。 |
| `blueCostCount` | 蓝方消耗数量 | number | contests | 蓝方窗口牌消耗。 |
| `deadlineRound` | 截止回合 | number | contests | 当前拍出牌截止回合。 |
| `resolved` | 是否已结算 | boolean | contests | 窗口是否已经结束。 |
| `winnerTeamId` | 获胜队伍 ID | string | contests | `RED`、`BLUE` 或 `DRAW`。 |
| `cards` | 出牌记录 | object | contests | 双方窗口出牌记录。 |

### 4.10 action 字段

| 英文字段 | 中文名 | 类型 | 客户端是否提交 | 说明 |
| --- | --- | --- | --- | --- |
| `actions` | 动作列表 | array | 是 | 本回合提交的动作集合。 |
| `action` | 动作类型 | string | 是 | 决定规则分支。 |
| `targetNodeId` | 目标站点 ID | string | 按动作需要 | MOVE、设卡、攻坚、清障、验核、资源使用等动作目标。 |
| `resourceType` | 资源类型 | string | 按动作需要 | 领取或使用的资源枚举。 |
| `contestId` | 窗口争夺 ID | string | WINDOW_CARD 必填 | 当前正在参与的窗口 ID。 |
| `card` | 窗口牌 | string | WINDOW_CARD 必填 | `YAN_DIE`、`QIANG_XING`、`XIAN_GONG`、`BING_ZHENG`、`ABSTAIN`。 |
| `rushTactic` | 宫宴冲刺急策 | string/null | 按动作需要 | `RUSH_SPEED`、`RUSH_PROTECT`、`BREAK_ORDER`。 |
| `taskId` | 皇榜任务 ID | string | CLAIM_TASK 必填 | 要处理的任务 ID。 |
| `extraGoodFruit` | 额外投入好果 | number | SET_GUARD 可填 | 增加设卡防御。 |
| `goodFruit` | 投入好果 | number | BREAK_GUARD 可填 | 攻坚投入好果。 |
| `badFruit` | 投入坏果 | number | BREAK_GUARD 可填 | 攻坚投入坏果。 |
| `serverGeneratedMissingAction` | 服务端补动作标记 | boolean | 否 | 服务端内部字段，表示超时补 WAIT。 |
| `systemGenerated` | 系统生成动作标记 | boolean | 否 | 服务端内部字段，例如冲突后系统 WAIT。 |

### 4.11 actionResults / events 字段

| 英文字段 | 中文名 | 类型 | 说明 |
| --- | --- | --- | --- |
| `accepted` | 是否接受 | boolean | 动作包是否被接受。 |
| `result` | 处理结果 | string | 成功时常见为 `ACCEPTED`。 |
| `errorCode` | 错误码 | string | 失败原因枚举。 |
| `message` | 错误说明 | string | 调试用短文本。 |
| `eventId` | 事件 ID | string | 事件唯一编号。 |
| `payload` | 事件载荷 | object | 事件详细参数，不同 `type` 下结构不同。 |

重点事件码中文说明：

| 事件码 | 中文说明 |
| --- | --- |
| `MOVE_PROGRESS` | 主车队移动推进。 |
| `NODE_ENTER` | 主车队进入节点。 |
| `WAIT` | 玩家等待或系统等待。 |
| `FRESHNESS_DROP` | 鲜度下降。 |
| `GOOD_TO_BAD` | 好果转坏果。 |
| `RESOURCE_CLAIM` | 资源领取完成。 |
| `RESOURCE_USE` | 资源使用成功。 |
| `GUARD_SET` | 设卡完成。 |
| `GUARD_BREAK` | 攻坚成功或造成防御变化。 |
| `GUARD_WEATHERING` | 设卡自然风化。 |
| `FORCED_PASS_START` | 开始强制通行。 |
| `FORCED_PASS_END` | 强制通行完成。 |
| `OBSTACLE_CLEAR` | 障碍被清除。 |
| `TASK_REFRESH` | 皇榜任务刷新。 |
| `TASK_COMPLETE` | 皇榜任务完成。 |
| `TASK_EXPIRE` | 皇榜任务过期。 |
| `TASK_RETRO_COMPLETE` | 终局回溯任务完成。 |
| `BOUNTY_CREATE` | 破关悬赏生成。 |
| `BOUNTY_CLAIM` | 破关悬赏领取或完成。 |
| `SQUAD_DISPATCH` | 小分队派出。 |
| `SQUAD_SCOUT` | 小分队探路完成。 |
| `SQUAD_CLEAR` | 小分队清障完成。 |
| `SQUAD_FAILED` | 小分队动作失败。 |
| `WINDOW_CONTEST_START` | 窗口争夺开始。 |
| `WINDOW_CARD_REVEAL` | 窗口牌揭示。 |
| `WINDOW_CONTEST_END` | 窗口争夺结束。 |
| `WINDOW_CONTEST_DRAW` | 窗口争夺平局。 |
| `WINDOW_CONTEST_REPEAT_SUPPRESSED` | 重复窗口争夺被短期抑制。 |
| `BREAK_ORDER_WINDOW_BONUS` | 破关令窗口点数加成，当前实现存在但与设计文档有冲突。 |
| `WINDOW_EFFECTIVE_COMBAT` | 窗口产生有效交火记录。 |
| `TASK_CONTEST_WIN` | 任务窗口争夺获胜。 |
| `RESOURCE_CLAIM` | 资源窗口或资源读条领取成功。 |
| `GATE_CONTEST_WIN` | 宫门窗口争夺获胜。 |
| `DOCK_CONTEST_WIN` | 码头窗口争夺获胜。 |
| `PASS_CONTEST_WIN` | 通行窗口争夺获胜。 |
| `PASS_CONTEST_DEFENDED` | 通行窗口防守成功。 |
| `OBSTACLE_CONTEST_WIN` | 障碍窗口争夺获胜。 |
| `RUSH_START` | 宫宴冲刺阶段开始。 |
| `RUSH_TACTIC_USE` | 使用宫宴冲刺急策。 |
| `BREAK_ORDER_BIND` | 破关令绑定到动作。 |
| `VERIFY_GATE_COMPLETE` | 朱雀门验核完成。 |
| `VERIFY_GATE_ALREADY_DONE` | 重复验核被忽略或提示。 |
| `DELIVER_SUCCESS` | 宫宴交付成功。 |
| `POST_DELIVER_PENALTY` | 交付后提交干扰动作产生扣分。 |
| `INVALID_ACTION` | 非法动作事件。 |
| `DISCONNECT_WARNING` | 断线或缺动作警告。 |
| `PLAYER_RETIRED` | 玩家退赛。 |
| `RETIREMENT_CLEANUP` | 退赛清理。 |
| `COST_BANKRUPT` | 冻结成本支付失败。 |
| `PROCESS_PROGRESS` | 读条推进。 |
| `PROCESS_COMPLETE` | 读条完成。 |

### 4.12 枚举值中文说明

| 枚举类别 | 英文值 | 中文说明 |
| --- | --- | --- |
| phase | `NORMAL` | 普通阶段。 |
| phase | `RUSH` | 宫宴冲刺阶段。 |
| phase | `ENDED` | 比赛已结束。 |
| teamId | `RED` | 红方。 |
| teamId | `BLUE` | 蓝方。 |
| action | `WAIT` | 等待。 |
| action | `MOVE` | 移动到目标站点。 |
| action | `DELIVER` | 宫宴交付。 |
| action | `VERIFY_GATE` | 朱雀门验核。 |
| action | `SET_GUARD` | 设卡。 |
| action | `BREAK_GUARD` | 攻坚破卡。 |
| action | `FORCED_PASS` | 强制通行。 |
| action | `CLAIM_RESOURCE` | 领取资源。 |
| action | `USE_RESOURCE` | 使用资源。 |
| action | `CLAIM_TASK` | 执行皇榜任务。 |
| action | `CLEAR` | 主车队清障。 |
| action | `PROCESS` | 节点处理读条。 |
| action | `dock` | 码头登船处理，当前为小写兼容枚举。 |
| action | `SQUAD_SCOUT` | 小分队探路。 |
| action | `SQUAD_CLEAR` | 小分队清障。 |
| action | `SQUAD_REINFORCE` | 小分队增援己方设卡。 |
| action | `SQUAD_WEAKEN` | 小分队削弱敌方设卡。 |
| action | `WINDOW_CARD` | 窗口争夺出牌。 |
| action/rushTactic | `RUSH_SPEED` | 急行令，加速但增加鲜度损耗。 |
| action/rushTactic | `RUSH_PROTECT` | 护果令，降低鲜度损耗。 |
| action/rushTactic | `BREAK_ORDER` | 破关令，绑定攻坚/验核等动作；当前服务端也允许绑定窗口牌。 |
| card | `YAN_DIE` | 雁牒。 |
| card | `QIANG_XING` | 强行。 |
| card | `XIAN_GONG` | 先供。 |
| card | `BING_ZHENG` | 兵争。 |
| card | `ABSTAIN` | 弃权。 |
| resourceType | `ICE_BOX` | 冰鉴，提高鲜度。 |
| resourceType | `FAST_HORSE` | 快马，短期大幅加速。 |
| resourceType | `SHORT_HORSE` | 短驿马，短期小幅加速。 |
| resourceType | `PASS_TOKEN` | 过所，作为窗口牌成本资源。 |
| resourceType | `OFFICIAL_PERMIT` | 官凭，作为窗口牌成本资源。 |
| resourceType | `INTEL` | 探报，对节点添加探路标记。 |
| resourceType | `BOAT_RIGHT` | 船权，码头或水路相关标记。 |
| routeType | `ROAD` | 普通道路。 |
| routeType | `OFFICIAL_ROAD` | 官道。 |
| routeType | `WATER` | 水路。 |
| routeType | `MOUNTAIN` | 山路。 |
| routeType | `BRANCH` | 支路。 |
| routeType | `PALACE_ROAD` | 宫道。 |
| weather.type | `HOT` | 酷暑。 |
| weather.type | `HEAVY_RAIN` | 暴雨。 |
| weather.type | `MOUNTAIN_FOG` | 山雾。 |
| contestType | `RESOURCE` | 资源争夺。 |
| contestType | `TASK` | 皇榜任务争夺。 |
| contestType | `GATE` | 宫门验核争夺。 |
| contestType | `DOCK` | 码头争夺。 |
| contestType | `PASS` | 关隘或通行争夺。 |
| contestType | `OBSTACLE` | 障碍清理争夺。 |
| winnerTeamId | `DRAW` | 平局。 |

## 5. 当前协议发给玩家前必须补充的说明

1. 必须提供完整字段字典。所有英文字段、枚举值、事件码、错误码都要有中文注释，不能只给 JSON 示例。
2. 必须说明 5 位长度前缀按 UTF-8 字节数计算，客户端要处理 TCP 粘包和分包。
3. 必须说明实时协议和 Replay 的区别：实时协议有长度前缀，Replay 是一行一帧；实时协议不暴露完整 seed 和完整天气计划。
4. 必须说明玩家只用站点 ID 提交动作，不使用地图 x/y 坐标提交动作。
5. 必须说明 `inquire.round` 是客户端下一次 action 必须携带的 round；旧 round 会被视为 `ACTION_TOO_LATE`。
6. 必须说明每个 round 只提交一次 action 包，重复提交会触发 `DUPLICATE_ACTION`。
7. 必须说明一个 action 包可以包含不同类别动作，但同一类别冲突会被拒绝，例如多个主动作、多个小分队动作、多个同窗口牌。
8. 必须说明 `actionResults` 只是概览，详细结果看 `events`。
9. 必须说明窗口重复平局兜底：同一对象最多允许 2 次平局窗口，之后双方同 Tick 再抢会触发 `WINDOW_DRAW_RETRY_LIMIT`。
10. 必须说明当前 `BREAK_ORDER` 是否允许绑定 `WINDOW_CARD`。该点目前服务端实现和设计文档冲突，发给玩家前必须统一。
11. 必须说明 `supplies`、`morale`、`totalGold`、`progress` 等兼容字段不建议策略依赖。
12. 必须说明当前回放文件命名：公开回放文件为 `replay.txt`，裁判审计回放文件为 `debug_replay.txt`。

## 6. 建议优化优先级

### P0：发赛前必须处理

| 优化项 | 原因 | 建议 |
| --- | --- | --- |
| 生成唯一 `matchId` | 已在开局阶段生成唯一 ID，避免日志、Replay、玩家动作归属混淆。 | 保持客户端从 start/inquire 读取并回传，不要硬编码。 |
| 统一 `rulesVersion` | 当前 `4.1` 与设计文档 `4.8.5` 不一致。 | 配置和默认类改为 `4.8.5`。 |
| 统一动作超时说明 | 文档写 `800ms`，配置为 `1000ms`。 | 要么改配置为 800，要么把玩家协议写成 1000。 |
| 解决 `BREAK_ORDER` 窗口冲突 | 会直接影响窗口争夺策略。 | 按最终规则二选一：保留加成并修设计，或移除窗口绑定。 |
| 输出玩家协议字段字典 | 玩家无法理解大量英文字段。 | 新增 `player-protocol-cn.md`，字段、枚举、事件、错误码逐项中文说明。 |

### P1：强烈建议优化

| 优化项 | 原因 | 建议 |
| --- | --- | --- |
| `actionResults` 改为逐动作结果 | 当前只显示首动作，策略调试困难。 | 增加 `actionIndex/category/target/action/errorCode`。 |
| 增加 `legalMoves` | 客户端每帧都要自己从 edges 推导移动，容易写错。 | 在 `inquire.players[]` 或顶层按玩家下发合法下一站。 |
| 明确窗口保护期 | 设计有胜者保护和过期冻结，代码协议未明确暴露。 | 补实现和事件，或从设计删除。 |
| 断线不立即结束整局 | 当前 socket 断开会直接 gameOver。 | 改为标记离线、按系统 WAIT/退赛规则推进。 |
| 去除或标注兼容字段 | `supplies/morale/totalGold/progress` 容易误导。 | 对外隐藏或在协议文档标为兼容字段。 |

### P2：后续工程化

| 优化项 | 原因 | 建议 |
| --- | --- | --- |
| 协议 JSON Schema | 手写文档容易漏字段。 | 为 start/inquire/action/over/replay 建 schema。 |
| 字段字典自动生成 | Java DTO 已有中文注释，可部分复用。 | 用脚本从 DTO 注释生成 Markdown，再人工补业务说明。 |
| 事件 payload 字典 | 当前 `payload` 随事件变化，玩家难以解析。 | 为每个事件码维护 payload 字段表。 |
| Replay 命名统一 | 已统一为 `replay.txt`、`debug_replay.txt`、`data.csv`。 | 保持配置、文档和验收脚本一致。 |
