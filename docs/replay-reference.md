# replay.txt 字段中文说明
## 1. 文件格式

`replay.txt` 是 NDJSON 格式，也就是“每行一个 JSON 对象”。播放器或分析工具应逐行读取，不要把整个文件当成一个 JSON 数组解析。

当前样例文件共有 548 帧：

| 帧类型 | 数量 | 说明 |
| --- | ---: | --- |
| `start` | 1 | 开局帧，记录地图、玩家、规则版本、天气计划等静态信息。 |
| `round` | 546 | 回合帧，记录每个回合结束后的权威状态快照和本回合事件。 |
| `over` | 1 | 结束帧，记录最终结算结果和获胜玩家。 |

## 2. 顶层帧字段

### 2.1 `type = "start"` 开局帧

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `type` | string | 帧类型，开局帧固定为 `start`。 |
| `matchId` | string | 对战 ID，用于把开局、回合、结算和客户端动作归属到同一局。当前样例为 `match_001`。 |
| `rulesVersion` | string | 服务端规则版本号。 |
| `seed` | number | 本局随机种子，用于复盘随机相关逻辑。 |
| `durationRound` | number | 最大持续回合数，达到上限后会进入结束结算。 |
| `mapId` | string/object | 地图 ID。服务端从地图配置或 `GameStartMap.mapId` 解析。 |
| `mapConfigFile` | string | 地图配置文件名，例如 `map_config.json`。 |
| `map` | object | 完整地图配置对象，包含栅格数据、节点、边、渲染路径等。 |
| `players` | array | 开局时玩家状态列表，结构同“玩家状态字段”。 |
| `nodes` | array | 顶层地图节点配置列表，方便播放器不解析 `map.nodes` 也能初始化场景。 |
| `edges` | array | 顶层地图路线边配置列表，方便播放器不解析 `map.edges` 也能初始化路线。 |
| `routePaths` | array | 顶层路线渲染折线，方便前端按折线播放移动。 |
| `weatherSchedule` | array | 天气计划列表，推荐给新版 replay 播放器使用。 |
| `weatherEvents` | array | 天气计划列表，保留给旧测试和旧播放器兼容；内容通常与 `weatherSchedule` 一致。 |

### 2.2 `type = "round"` 回合帧

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `type` | string | 帧类型，回合帧固定为 `round`。 |
| `round` | number | 当前回合号，从 1 开始。 |
| `tick` | number | 帧序号，服务端当前实现为 `round - 1`。 |
| `phase` | string | 当前阶段，常见值为 `NORMAL`、`RUSH`、`ENDED`。 |
| `messages` | array | 本回合发生的事件列表，结构见“事件字段”。 |
| `players` | array | 本回合结束后的玩家权威状态列表。 |
| `nodes` | array | 本回合结束后的节点权威状态列表。 |
| `weather` | object | 当前回合可见天气，包含 `active` 和 `forecast`。 |
| `tasks` | array | 当前皇榜任务状态列表。 |
| `bounties` | array | 当前悬赏状态列表。当前样例中为空数组。 |
| `contests` | array | 当前仍未结算的窗口争夺列表。当前样例中为空数组。 |
| `scores` | object | 队伍到当前总分的映射，例如 `{ "RED": 0, "BLUE": 0 }`。 |

### 2.3 `type = "over"` 结束帧

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `type` | string | 帧类型，结束帧固定为 `over`。 |
| `matchId` | string | 对战 ID，应与开局帧一致。 |
| `overRound` | number | 结束回合。 |
| `winnerPlayerId` | number | 获胜玩家 ID，服务端按 `totalScore` 最高者选出。 |
| `players` | array | 最终玩家结算列表，结构见“结束玩家字段”。 |

## 3. 地图字段

### 3.1 `map` 地图对象

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `schemaVersion` | string | 地图结构版本。 |
| `mapId` | string | 地图 ID。 |
| `mapName` | string | 地图名称。 |
| `designVersion` | string | 地图设计版本，例如中等平衡版。 |
| `mapConfigFile` | string | 地图配置文件名。 |
| `data` | string | 地图主栅格数据，通常为逗号分隔的数字序列，给前端渲染底图/格子使用。 |
| `maxX` | number | 地图 X 方向宽度。 |
| `maxY` | number | 地图 Y 方向高度。 |
| `layers` | object | 可选图层数据。当前样例出现 `objectData`，表示对象层栅格数据。 |
| `nodes` | array | 地图节点配置列表。 |
| `edges` | array | 地图路线边配置列表。 |
| `routePaths` | array | 路线渲染折线列表。 |

### 3.2 `nodes[]` 地图节点配置

开局帧中的 `nodes[]` 和 `map.nodes[]` 是静态配置，描述站点本身。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `nodeId` | string | 节点 ID，例如 `S01`。 |
| `code` | number | 地图对象编码，主要给渲染层或地图工具识别。 |
| `name` | string | 节点名称。 |
| `x` | number | 节点 X 坐标。 |
| `y` | number | 节点 Y 坐标。 |
| `type` | string | 节点类型别名，服务端会和 `nodeType` 保持一致。 |
| `icon` | string | 节点图标标识。 |
| `nodeType` | string | 节点类型。 |
| `start` | boolean | 是否起点。 |
| `terminal` | boolean | 是否终点。 |

### 3.3 `edges[]` 路线边配置

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `edgeId` | string | 路线边 ID，例如 `E01`。 |
| `fromNode` | string | 起点节点 ID。 |
| `toNode` | string | 终点节点 ID。 |
| `fromNodeId` | string | 起点节点 ID 别名，和 `fromNode` 同步。 |
| `toNodeId` | string | 终点节点 ID 别名，和 `toNode` 同步。 |
| `routeType` | string | 路线类型，例如官道、水路、山路、支路。 |
| `distance` | number | 路线距离或基础移动耗时，服务端按 Tick/毫秒折算移动进度。 |
| `bidirectional` | boolean | 是否双向通行。 |
| `pathId` | string | 对应渲染折线路径 ID。 |

### 3.4 `routePaths[]` 路线渲染折线

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `edgeId` | string | 对应路线边 ID。 |
| `pathId` | string | 路径 ID，应与 `edges[].pathId` 对应。 |
| `points` | array | 折线点列表。 |
| `points[].x` | number | 折线点 X 坐标。 |
| `points[].y` | number | 折线点 Y 坐标。 |

## 4. 回合节点状态字段

回合帧中的 `nodes[]` 是动态状态，不完全等同于开局静态配置。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `nodeId` | string | 节点 ID。 |
| `name` | string | 节点名称。 |
| `x` | number | 节点 X 坐标。 |
| `y` | number | 节点 Y 坐标。 |
| `nodeType` | string | 节点类型。 |
| `processType` | string | 该节点默认处理类型，例如中转、码头上船、宫门验证等。无处理逻辑时可能缺省。 |
| `processRound` | number | 该节点默认处理需要的回合数。 |
| `start` | boolean | 是否起点。 |
| `terminal` | boolean | 是否终点。 |
| `visible` | boolean | 节点是否对当前视图可见。replay 全局视图通常为 true。 |
| `resourceVisible` | boolean | 资源库存是否可见。replay 全局视图通常为 true。 |
| `resourceStock` | object | 节点资源库存，键为资源类型，值为剩余数量。 |
| `guard` | object | 关隘设卡状态。当前样例大多未出现该字段。 |
| `effectiveCombatCount` | number | 对该节点已产生有效攻坚的次数。 |
| `guardBlockCount` | number | 设卡成功阻挡次数。 |
| `keyPassCombatCount` | number | 关键关隘攻坚次数。 |
| `hasObstacle` | boolean | 是否存在障碍。 |
| `obstacleType` | string | 障碍类型；无障碍时通常缺省。 |
| `canWindow` | boolean | 该节点是否允许触发窗口争夺。 |
| `scouted` | array | 侦察可见信息列表。replay 全局视图通常为空或缺省。 |

### 4.1 `guard` 设卡对象

服务端节点状态支持 `guard` 字段，用于描述设卡。

| 字段 | 含义 |
| --- | --- |
| `ownerTeamId` | 设卡归属队伍。 |
| `defense` | 当前防御值。 |
| `maxDefense` | 最大防御值。 |
| `completeRound` | 设卡完成回合。 |
| `ageRound` | 设卡已存在回合数。 |

如果 replay 某一帧没有 `guard` 字段，表示该节点当前没有可输出的设卡状态。

## 5. 玩家状态字段

`start.players[]` 和 `round.players[]` 使用 `ReplayPlayer` 结构。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `id` | number | 玩家 ID 的兼容字段，通常等于 `playerId`。 |
| `playerId` | number | 玩家唯一 ID。 |
| `camp` | number | 阵营数字，当前约定 `0 = RED`，`1 = BLUE`。 |
| `teamId` | string | 队伍 ID，常见值 `RED`、`BLUE`。 |
| `name` | string | 玩家名称。 |
| `version` | string | 客户端版本或策略等级，例如 `L4`、`L5`。 |
| `online` | boolean | 玩家是否在线。 |
| `state` | string | 玩家当前状态，例如移动、处理、等待、已送达等。 |
| `currentNodeId` | string | 当前所在节点 ID。 |
| `nextNodeId` | string | 移动目标节点 ID；不在移动中时可能缺省。 |
| `routeEdgeId` | string | 当前移动路线边 ID；不在移动中时可能缺省。 |
| `edgeProgressPermille` | number | 当前路线移动进度千分比，`1000` 表示走完该边。 |
| `edgeProgressMs` | number | 当前路线已推进毫秒数。 |
| `edgeTotalMs` | number | 当前路线总毫秒数。 |
| `progress` | number | 当前路线移动比例，范围通常为 `0.0` 到 `1.0`。 |
| `freshness` | number | 荔枝新鲜度。 |
| `goodFruit` | number | 好果数量。 |
| `badFruit` | number | 坏果数量。 |
| `verified` | boolean | 是否完成宫门/终点前验证。 |
| `delivered` | boolean | 是否已经送达宫宴终点。 |
| `retired` | boolean | 是否退赛。 |
| `deliverRound` | number | 送达回合；未送达时为 0。 |
| `totalScore` | number | 当前总分。 |
| `totalGold` | number | 兼容旧字段，当前等同于 `totalScore`。 |
| `taskScore` | number | 皇榜任务得分。 |
| `bountyScore` | number | 悬赏得分。 |
| `penaltyScore` | number | 违规扣分。 |
| `scoreDetail` | object | 得分明细。 |
| `breakOrderReady` | boolean | 是否已准备破令。 |
| `totalKilled` | number | 兼容旧字段，当前业务中通常为 0。 |
| `morale` | number | 士气值，当前样例中通常为 0。 |
| `buff` | string | 玩家当前 buff 的兼容展示字段，样例中未稳定出现。 |

### 5.1 玩家状态 `state` 常见值

| 值 | 含义 |
| --- | --- |
| `IDLE` | 空闲，可提交普通动作。 |
| `MOVING` | 主车队正在沿路线移动。 |
| `PROCESSING` | 正在执行节点处理、资源领取、任务处理、清障等读条动作。 |
| `VERIFYING` | 正在执行宫门验证。 |
| `WAITING` | 等待或本回合无有效动作。 |
| `CONTESTING` | 正在窗口争夺中。 |
| `RESTING` | 窗口平局后的休整状态。 |
| `FORCED_PASSING` | 正在强行通关/强行过卡。 |
| `DELIVERED` | 已送达终点。 |
| `RETIRED` | 已退赛。 |

## 6. 得分字段

### 6.1 `scoreDetail`

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `delivery` | number | 送达基础分。 |
| `goodFruit` | number | 好果得分。 |
| `freshness` | number | 新鲜度得分。 |
| `time` | number | 时间奖励分。 |
| `tasks` | number | 皇榜任务得分。 |
| `bounty` | number | 悬赏得分。 |
| `penalty` | number | 违规扣分。 |
| `total` | number | 总分。 |

### 6.2 `scores`

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `scores.RED` | number | 红方当前总分。 |
| `scores.BLUE` | number | 蓝方当前总分。 |

## 7. 天气字段

### 7.1 `weatherSchedule[]` / `weatherEvents[]` / `weather.active[]` / `weather.forecast[]`

这些对象使用相同天气结构。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `weatherId` | string | 天气事件 ID。 |
| `type` | string | 天气类型，例如 `HOT`、`HEAVY_RAIN`、`MOUNTAIN_FOG`。 |
| `region` | string | 天气影响区域，当前样例多为 `ALL`。 |
| `startRound` | number | 天气开始回合。 |
| `durationRound` | number | 天气持续回合数。 |
| `endRound` | number | 天气结束回合。若配置未显式给出，服务端按 `startRound + durationRound` 推导。 |
| `forecastRound` | number | 天气预报开始可见回合。 |
| `freshnessMultiplier` | number | 新鲜度损耗倍率。 |
| `routeCostMultiplier` | object | 路线移动成本倍率，键为路线类型，例如 `WATER`、`MOUNTAIN`。 |
| `processRoundAdd` | object | 处理回合增加量，键为处理类型，例如 `BOARD`、`WATER_TRANSFER`。 |

### 7.2 `weather`

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `weather.active` | array | 当前回合正在生效的天气列表。 |
| `weather.forecast` | array | 当前回合已预报但尚未开始的天气列表。 |

## 8. 皇榜任务字段

`round.tasks[]` 使用 `LycheeTaskState` 结构。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `taskId` | string | 本局任务实例 ID，例如 `T_001`。 |
| `taskTemplateId` | string | 任务模板 ID，例如 `T01`。 |
| `name` | string | 任务名称。 |
| `nodeId` | string | 任务所在节点。 |
| `processType` | string | 完成任务需要的处理类型。 |
| `processRound` | number | 完成任务需要的处理回合数。 |
| `score` | number | 任务奖励分。 |
| `refreshRound` | number | 任务刷新回合。 |
| `expireRound` | number | 任务过期回合。 |
| `rush` | boolean | 是否宫宴冲刺阶段任务。 |
| `active` | boolean | 是否生效。 |
| `completed` | boolean | 是否已完成。 |
| `failed` | boolean | 是否已失败或过期。 |
| `failureReason` | string/null | 失败或过期原因；常见值包括 `EXPIRED`、`WINDOW_DRAW_AFTER_EXPIRE`、`EXPIRED_AFTER_PROTECTION_INTERRUPT`、`FAILED_TARGET_LOST`。 |
| `ownerPlayerId` | number | 任务归属玩家；0 表示无人领取/无归属。 |
| `protectionPlayerId` | number | 窗口胜方保护期玩家 ID；0 表示无保护期。保护期内只有该玩家能继续完成任务。 |

## 9. 悬赏字段

`round.bounties[]` 当前样例为空，但服务端支持以下字段。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `bountyId` | string | 悬赏 ID。 |
| `bountyType` | string | 悬赏类型。 |
| `nodeId` | string | 悬赏关联节点。 |
| `ownerTeamId` | string | 悬赏归属队伍。 |
| `triggerReason` | string | 触发悬赏的原因。 |
| `triggerRound` | number | 触发回合。 |
| `cooldownUntilRound` | number | 冷却结束回合。 |
| `rewardScore` | number | 奖励分数。 |
| `rewardResourceType` | string | 奖励资源类型。未完成前可能被隐藏为 null。 |
| `active` | boolean | 是否生效。 |
| `completed` | boolean | 是否已完成。 |
| `winnerPlayerId` | number | 完成悬赏的玩家 ID。 |

## 10. 窗口争夺字段

`round.contests[]` 当前样例为空，但服务端窗口争夺状态使用 `LycheeContestState`。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `contestId` | string | 窗口争夺 ID。 |
| `contestType` | string | 争夺类型，例如 `RESOURCE`、`TASK`、`GATE`、`DOCK`、`PASS`、`OBSTACLE`。 |
| `targetNodeId` | string | 争夺目标节点。 |
| `resourceType` | string | 资源争夺时的资源类型。 |
| `taskId` | string | 任务争夺时的任务 ID。 |
| `redPlayerId` | number | 红方玩家 ID。 |
| `bluePlayerId` | number | 蓝方玩家 ID。 |
| `initiatorPlayerId` | number | 发起方玩家 ID，主要用于攻关/强行通关类争夺。 |
| `roundIndex` | number | 窗口争夺当前拍数，从 1 开始。 |
| `totalRounds` | number | 窗口争夺总拍数，当前规则通常为 3。 |
| `redPoint` | number | 红方累计点数。 |
| `bluePoint` | number | 蓝方累计点数。 |
| `redCostCount` | number | 红方窗口出牌实际消耗次数。 |
| `blueCostCount` | number | 蓝方窗口出牌实际消耗次数。 |
| `deadlineRound` | number | 争夺截止回合。 |
| `resolved` | boolean | 是否已经结算。 |
| `winnerTeamId` | string | 获胜队伍 ID。平局时可能为空或不设置。 |
| `cards` | object | 双方窗口出牌记录，键通常为玩家或阵营，值为卡牌名。 |

## 11. 事件字段

`round.messages[]` 使用事件信封结构。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `eventId` | string | 事件 ID，格式为 `EV_回合号_序号`，例如 `EV_078_003`。 |
| `type` | string | 事件类型。 |
| `round` | number | 事件发生回合。 |
| `payload` | object | 事件载荷，不同事件类型字段不同。 |

### 11.1 当前 replay 中出现的事件类型

| 事件类型 | 含义 | payload 字段 |
| --- | --- | --- |
| `TASK_REFRESH` | 皇榜任务刷新。 | `taskId`、`taskTemplateId`、`nodeId`、`expireRound` |
| `MOVE_PROGRESS` | 玩家移动进度推进。 | `playerId`、`fromNodeId`、`toNodeId`、`routeEdgeId`、`progress`、`edgeProgressPermille`、`edgeProgressMs`、`edgeTotalMs` |
| `NODE_ENTER` | 玩家到达节点。 | `playerId`、`nodeId` |
| `FRESHNESS_DROP` | 新鲜度损耗。 | `playerId`、`before`、`after`、`loss` |
| `GOOD_TO_BAD` | 好果因新鲜度阈值转坏果。 | `playerId`、`threshold`、`goodFruit`、`badFruit`、`consumedFrozenCost` |
| `INVALID_ACTION` | 玩家动作非法。 | `playerId`、`errorCode`、`illegalActionCount`、`penaltyScore` |
| `PROCESS_PROGRESS` | 读条类动作推进。 | `playerId`、`processType`、`targetNodeId`、`remainingRound` |
| `PROCESS_COMPLETE` | 普通节点处理完成。 | `playerId`、`processType`、`targetNodeId` |
| `RESOURCE_CLAIM` | 资源领取完成并入包。 | `playerId`、`nodeId`、`resourceType` |
| `RESOURCE_USE` | 玩家使用资源。 | `playerId`、`resourceType`，部分资源还会有 `before`、`after` 或 `effect`、`targetNodeId` |
| `TASK_COMPLETE` | 皇榜任务完成并得分。 | `playerId`、`taskId`、`score`、`taskScore` |
| `TASK_PROTECTION_START` | 皇榜任务窗口胜方获得过期保护处理机会。 | `taskId`、`playerId`、`expireRound` |
| `TASK_EXPIRE` | 皇榜任务过期或保护期失败。 | `taskId`、`nodeId`、`reason` |
| `SQUAD_DISPATCH` | 小分队派遣。 | `orderId`、`playerId`、`action`、`targetNodeId`、`completeRound` |
| `SQUAD_CLEAR` | 小分队清障成功。 | `orderId`、`playerId`、`targetNodeId` |
| `SQUAD_FAILED` | 小分队任务失败。 | `orderId`、`action`、`targetNodeId` |
| `OBSTACLE_CLEAR` | 障碍被清除。 | `playerId`、`targetNodeId`、`action` |
| `VERIFY_GATE_COMPLETE` | 宫门/关门验证完成。 | `playerId`、`nodeId` |
| `RUSH_START` | 宫宴冲刺阶段开始。 | `triggerRound` |
| `RUSH_TACTIC_USE` | 玩家使用冲刺战术。 | `playerId`、`rushTactic`、`durationRound` |
| `DELIVER_SUCCESS` | 玩家送达终点。 | `playerId`、`goodFruit`、`freshness`、`score` |

### 11.2 服务端支持但当前样例不一定出现的事件类型

| 事件类型 | 含义 | 典型 payload 字段 |
| --- | --- | --- |
| `WAIT` | 玩家等待。 | `playerId`、`nodeId` |
| `DISCONNECT_WARNING` | 玩家连续缺动作，服务端发出掉线/退赛预警。 | `playerId`、`missingActionRounds`、`retireAfterMissingRounds` |
| `PLAYER_RETIRED` | 玩家退赛。 | `playerId`、`missingActionRounds` |
| `RETIREMENT_CLEANUP` | 退赛清理小分队、设卡、窗口争夺。 | `playerId`、`cancelledSquadOrders`、`clearedGuards`、`cancelledContests` |
| `BUFF_OVERWRITE` | 新移动 buff 覆盖旧 buff。 | `playerId`、`resourceType`、`oldBuff`、`oldRemainRound`、`newBuff`、`newDurationRound` |
| `BREAK_ORDER_BIND` | 破令绑定战术动作。 | `playerId`、`bindAction`、`costType` |
| `GUARD_SET` | 设卡完成。 | `playerId`、`nodeId`、`defense` |
| `GUARD_BREAK` | 攻破或削弱设卡。 | `playerId`、`targetNodeId`、`attackValue`、`breakOrderAttackBonus`、`result`、`defense` |
| `GUARD_WEATHERING` | 设卡因天气/规则衰减。 | `nodeId`、`ownerTeamId`、`before`、`after` |
| `FORCED_PASS_START` | 开始强行通关。 | `playerId`、`targetNodeId`、`timeTax`、`blockType` |
| `FORCED_PASS_END` | 强行通关读条结束。 | `playerId`、`targetNodeId` |
| `OBSTACLE_RESIDUAL_TAX` | 非清障方支付清障残留通行税。 | `playerId`、`targetNodeId`、`clearedByPlayerId`、`clearedByTeamId`、`extraRound`、`untilRound` |
| `VERIFY_GATE_ALREADY_DONE` | 已验证时重复验证。 | `playerId`、`nodeId` |
| `BOUNTY_CREATE` | 创建悬赏。 | `bountyId`、`bountyType`、`nodeId`、`triggerReason`、`rewardScore` |
| `BOUNTY_CLAIM` | 领取/完成悬赏。 | `bountyId`、`playerId`、`nodeId`、`rewardScore`、`scoreGranted`、`bountyScore` |
| `COST_BANKRUPT` | 冻结成本/新鲜度结算导致成本不足。 | `playerId`、`processType`、`targetNodeId`、`threshold` |
| `WINDOW_CONTEST_START` | 创建窗口争夺。 | `contestId`、`contestType`、`targetNodeId`、`resourceType`、`taskId`、`initiatorPlayerId` |
| `WINDOW_CARD_REVEAL` | 窗口争夺一拍亮牌结算。 | `contestId`、`roundIndex`、`redCard`、`blueCard`、`winner`、`redBreakOrderPointBonus`、`blueBreakOrderPointBonus`、`redPoint`、`bluePoint` |
| `WINDOW_CONTEST_END` | 窗口争夺结束。 | `contestId`、`winnerTeamId`、`redPoint`、`bluePoint`、`redCostCount`、`blueCostCount` |
| `WINDOW_CONTEST_DRAW` | 窗口争夺平局。 | `contestId`、`contestType`、`targetNodeId`、`resourceType`、`taskId`、`redPlayerId`、`bluePlayerId`、`restRound` |
| `WINDOW_CONTEST_REPEAT_SUPPRESSED` | 同对象处于平局冷却或达到兜底上限，服务端抑制再次创建争夺；提交方会同时收到 `INVALID_ACTION/WINDOW_DRAW_RETRY_LIMIT`。 | `contestType`、`targetNodeId`、`resourceType`、`taskId`、`suppressUntilRound` |
| `WINDOW_EFFECTIVE_COMBAT` | 窗口争夺触发有效攻坚计数。 | `contestId`、`contestType`、`targetNodeId` |
| `RESOURCE_CONTEST_WIN` | 资源窗口争夺胜出。 | `contestId`、`playerId`、`targetNodeId`、`resourceType` |
| `TASK_CONTEST_WIN` | 任务窗口争夺胜出。 | `contestId`、`playerId`、`taskId`、`targetNodeId` |
| `GATE_CONTEST_WIN` | 宫门/关卡窗口争夺胜出。 | `contestId`、`playerId`、`targetNodeId` |
| `DOCK_CONTEST_WIN` | 码头窗口争夺胜出。 | `contestId`、`playerId`、`targetNodeId`、`processType` |
| `OBSTACLE_CONTEST_WIN` | 障碍窗口争夺胜出。 | `contestId`、`playerId`、`targetNodeId` |
| `PASS_CONTEST_WIN` | 强行通关争夺攻击方胜出。 | `contestId`、`playerId`、`targetNodeId`、`timeTax` |
| `PASS_CONTEST_DEFENDED` | 强行通关争夺防守成功。 | `contestId`、`playerId`、`targetNodeId` |

### 11.3 常见 payload 字段含义

| 字段 | 含义 |
| --- | --- |
| `playerId` | 事件关联玩家 ID。 |
| `nodeId` | 事件关联节点 ID。 |
| `targetNodeId` | 动作或争夺目标节点 ID。 |
| `fromNodeId` | 移动起点节点 ID。 |
| `toNodeId` | 移动目标节点 ID。 |
| `routeEdgeId` | 移动路线边 ID。 |
| `progress` | 移动进度比例。 |
| `edgeProgressPermille` | 移动进度千分比。 |
| `edgeProgressMs` | 当前路线已推进毫秒数。 |
| `edgeTotalMs` | 当前路线总毫秒数。 |
| `before` | 变化前数值，例如新鲜度、防御值。 |
| `after` | 变化后数值。 |
| `loss` | 本次损耗值。 |
| `threshold` | 阈值，例如好果转坏果的新鲜度阈值。 |
| `goodFruit` | 好果数量。 |
| `badFruit` | 坏果数量。 |
| `consumedFrozenCost` | 好果转坏果时是否消耗了冻结成本。 |
| `resourceType` | 资源类型。 |
| `processType` | 处理类型。 |
| `remainingRound` | 读条剩余回合。 |
| `taskId` | 任务实例 ID。 |
| `taskTemplateId` | 任务模板 ID。 |
| `expireRound` | 过期回合。 |
| `score` | 本次获得或最终计算出的分数。 |
| `taskScore` | 玩家累计任务分。 |
| `penaltyScore` | 玩家累计扣分。 |
| `illegalActionCount` | 非法动作次数。 |
| `errorCode` | 非法动作错误码。 |
| `orderId` | 小分队订单 ID。 |
| `action` | 小分队或窗口相关动作类型。 |
| `completeRound` | 小分队或读条预计完成回合。 |
| `triggerRound` | 触发回合。 |
| `rushTactic` | 冲刺战术类型。 |
| `durationRound` | 持续回合数。 |
| `contestId` | 窗口争夺 ID。 |
| `contestType` | 窗口争夺类型。 |
| `winnerTeamId` | 获胜队伍 ID。 |
| `winner` | 单拍窗口牌面胜方，可能为 `RED`、`BLUE`、`DRAW`。 |
| `redPoint` / `bluePoint` | 红/蓝累计窗口点数。 |
| `redCostCount` / `blueCostCount` | 红/蓝窗口牌消耗次数。 |
| `restRound` | 平局后休整回合数。 |
| `suppressUntilRound` | 重复平局抑制截止回合。 |

## 12. 枚举值说明

### 12.1 阵营

| 字段/值 | 含义 |
| --- | --- |
| `camp = 0` | 红方。 |
| `camp = 1` | 蓝方。 |
| `teamId = RED` | 红方队伍。 |
| `teamId = BLUE` | 蓝方队伍。 |

### 12.2 路线类型 `routeType`

| 值 | 含义 |
| --- | --- |
| `ROAD` | 官道/普通道路。 |
| `WATER` | 水路。 |
| `MOUNTAIN` | 山路。 |
| `BRANCH` | 支路。 |

### 12.3 节点类型 `nodeType`

| 值 | 含义 |
| --- | --- |
| `START` | 起点。 |
| `CHECKPOINT` | 检查点/中转点。 |
| `PASS` | 普通关隘。 |
| `DOCK` | 码头。 |
| `WATER_STATION` | 水路驿站。 |
| `STATION` | 驿站。 |
| `MOUNTAIN_NODE` | 山路节点。 |
| `MOUNTAIN_PASS` | 山道关口。 |
| `KEY_PASS` | 关键关隘。 |
| `JUNCTION` | 路线交汇点。 |
| `PALACE_STATION` | 宫宴前驿站。 |
| `GATE` | 宫门/验证点。 |
| `FINISH` | 终点。 |

### 12.4 处理类型 `processType`

当前样例出现以下处理类型：

| 值 | 含义 |
| --- | --- |
| `TRANSFER` | 普通中转处理。 |
| `BOARD` | 码头上船处理。 |
| `WATER_TRANSFER` | 水路驿站处理。 |
| `PASS_TRANSFER` | 关隘通过处理。 |
| `PALACE_TRANSFER` | 宫宴前中转处理。 |
| `VERIFY` | 宫门验证处理。 |
| `PASS_NODE` | 皇榜任务：过关/通过节点。 |
| `STATION_PROCESS` | 皇榜任务：驿站处理。 |
| `FRESHNESS_CHECK` | 皇榜任务：新鲜度检查。 |
| `CLEAR_OBSTACLE` | 清除障碍处理。 |
| `WIN_HORSE_WINDOW` | 皇榜任务：赢得马匹/驿站类窗口争夺。 |
| `WIN_DOCK_WINDOW` | 皇榜任务：赢得码头类窗口争夺。 |
| `CLAIM_RESOURCE` | 领取资源读条。 |
| `CLAIM_TASK` | 领取/完成任务读条。 |
| `SET_GUARD` | 设置关卡读条。 |
| `FORCED_PASS` | 强行通关读条。 |
| `RESTING` | 休整读条。 |

### 12.5 资源类型 `resourceType`

| 值 | 含义 |
| --- | --- |
| `ICE_BOX` | 冰鉴/保鲜资源，可恢复或保护新鲜度。 |
| `FAST_HORSE` | 快马资源，提供移动加速。 |
| `SHORT_HORSE` | 短途马资源，提供移动加速。 |
| `BOAT_RIGHT` | 船权/水路通行资源。 |
| `PASS_TOKEN` | 通关令牌。 |
| `OFFICIAL_PERMIT` | 官凭/许可资源。 |
| `INTEL` | 情报资源，可能用于侦察或占位。 |

### 12.6 天气类型 `weather.type`

| 值 | 含义 |
| --- | --- |
| `HOT` | 炎热天气，通常增加新鲜度损耗。 |
| `HEAVY_RAIN` | 暴雨天气，通常影响水路、码头或处理回合。 |
| `MOUNTAIN_FOG` | 山雾天气，通常影响山路移动或小分队侦察。 |

### 12.7 阶段 `phase`

| 值 | 含义 |
| --- | --- |
| `NORMAL` | 常规阶段。 |
| `RUSH` | 宫宴冲刺阶段。 |
| `ENDED` | 已结束。 |

## 13. 结束玩家字段

`over.players[]` 使用 `GameOverPlayer` 结构。

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| `playerId` | number | 玩家 ID。 |
| `playerName` | string | 玩家名称。 |
| `camp` | number | 阵营数字。 |
| `online` | boolean | 结束时是否在线。 |
| `delivered` | boolean | 是否送达。 |
| `retired` | boolean | 是否退赛。 |
| `deliverRound` | number | 送达回合。 |
| `progress` | number | 结束时路线进度；已送达时通常为 0。 |
| `freshness` | number | 结束时新鲜度。 |
| `goodFruit` | number | 结束时好果数。 |
| `badFruit` | number | 结束时坏果数。 |
| `taskScore` | number | 任务分。 |
| `bountyScore` | number | 悬赏分。 |
| `totalScore` | number | 最终总分。 |
| `totalGold` | number | 兼容旧字段，当前等同最终总分。 |
| `penaltyScore` | number | 违规扣分。 |
| `scoreDetail` | object | 最终得分明细。 |
| `timeRound` | number | 兼容字段，表示交付耗时或时间统计；当前样例为 0。 |
| `overRound` | number | 玩家级结束回合兼容字段；当前样例为 0。 |

## 14. 读取建议

1. 按行读取 `replay.txt`，每行单独 `JSON.parse`。
2. 先读取 `start` 帧初始化地图、玩家、天气计划。
3. 对每个 `round` 帧，以 `players`、`nodes`、`tasks`、`bounties`、`contests` 覆盖当前画面状态，再按 `messages` 播放动画或提示。
4. 读取 `over` 帧展示最终排名和胜者。
5. 对数组为空的字段，例如当前样例里的 `contests`、`bounties`，播放器仍应保留兼容逻辑，因为其他对局可能会出现。
6. `matchId` 用于确认所有帧属于同一局；如果后续服务端改为每局唯一 `matchId`，播放器只需要原样保存和比对，不要写死 `match_001`。
