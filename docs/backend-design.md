# Backend Design: Lychee Arena Server

日期：2026-06-09

## 1. 设计目标

后端作为比赛裁判程序，负责接入选手 Agent、维护权威比赛状态、执行规则结算、下发状态帧、生成 Replay 和输出最终结果。

运行拓扑固定为“一个服务端进程承载一场比赛”：每个服务端只接入两个客户端，分别绑定红蓝双方，在同一张地图上对战。`matchId` 用于协议归属、日志和 Replay 标识，不用于在同一服务端内调度多场比赛。CLI 入口和 `Director.reset()` 都会拒绝 `player.number != 2` 的配置，旧版单人调试/电脑补位模式不再作为比赛路径保留。

本设计基于最新后端代码，不推倒重写。当前主干已经实现基础 MVP：红蓝双方、路线图移动、鲜度损耗、好果转坏果、交付、基础得分、Replay 和结果输出；并已在此基础上增量补齐资源、天气、窗口、任务、设卡、悬赏、小分队和终局急策等主要 V3.9 规则。后续设计目标是在该主干上继续收敛协议、拆分规则模块并补齐仍未完全覆盖的边界规则。

## 2. 范围

### 2.1 当前阶段范围

已经完成或正在作为当前基线维护的范围：

- TCP 接入与长度前缀协议稳定。
- `registration/start/ready/inquire/action/error/over` 协议闭环。
- `MOVE/WAIT/VERIFY_GATE/DELIVER` 基础动作。
- 路线图移动。
- 鲜度损耗与好果转坏果。
- 基础计分。
- 资源领取/使用、天气影响、动态节点状态。
- 设卡、攻坚、强制通行。
- RESOURCE/GATE/PASS/TASK/DOCK/OBSTACLE 窗口争夺。
- 皇榜任务、破关悬赏、小分队、RUSH 终局急策。
- 主车队 `CLEAR` 配置化读条、冻结好果成本和成本破产。
- Unity 地图 JSON 输入格式 `map_config.json` 的加载、字段映射和地图校验。
- Reply v2 一行一帧格式，start/round/over 对齐 `reply_full_coverage_unity_v2.txt` 的主结构。
- Replay start/round/over。
- `data.csv` 输出。
- 基础 Bot 可跑完整局。

### 2.2 后续扩展范围

继续补齐和收敛：

- 将当前较大的 `LycheeGameRoleKeeper` 拆分为更清晰的规则组件。
- 扩展冻结成本为有序队列，支持未来同队并行读条时的确定性成本破产。
- 将更多冻结成本动作抽象到统一配置模型，减少 Keeper 内部分支。
- 收紧隐藏信息投影，区分实时 `inquire` 与 replay/debug replay。
- 退赛后另一方继续比赛。
- 将后续 Unity 地图中的 `assetMapping/dynamicRenderContract/legend/weatherRegionRule` 转为可选强校验 schema。
- Reply v2 继续补齐逐字段 schema 回归，例如玩家 `objs` 展示、前端专用图层字段裁剪、全局错误帧可视化字段。

## 3. 现有主干

保留并强化以下结构：

- `Application`：命令行参数、文件准备、服务启动。
- `GameServer` / `GameServerInitializer` / `GameServerHandler`：Netty TCP 接入。
- `MessageDecoder` / `MessageUtils`：消息 framing 与 JSON 包装。
- `Director`：比赛生命周期、玩家注册、ready、回合推进、超时兜底。
- `GameContext` / `GenericGameContext`：比赛内对象容器。
- `GameBattlefield`：比赛状态和地图。
- `GameRoundManager`：回合、动作、时间戳、超时记录。
- `GameRoleKeeper`：规则结算插件接口。
- `LycheeGameRoleKeeper`：荔枝争运战 MVP 规则实现。
- `ReplayMachine`：一行一帧 Replay 写入。
- `BattleRecorder`：最终结果输出。

## 4. 模块设计

### 4.1 TCP Gateway

职责：

- 接收选手 Agent TCP 连接。
- 处理分包、粘包、长度前缀。
- 解析 JSON envelope。
- 校验消息名和基础字段。
- 将业务消息转交 `Director`。
- 将服务端消息写回客户端。

设计要求：

- 长度前缀必须按 UTF-8 字节长度处理。
- 入站 framing 不依赖 Java `String.length()`。
- JSON 解析失败、长度非法、未知消息类型时返回 `error`。
- 保留当前 `StringDecoder/StringEncoder` 的兼容行为前，先补覆盖测试；之后建议改为 ByteBuf 级 decoder。

### 4.2 Protocol DTO

统一维护协议模型：

- Inbound:
  - `GameRegistration`
  - `GameReady`
  - `GameActions`
  - `RoleAction`
- Outbound:
  - `GameStartMessage`
  - `GameInquireMessage`
  - `GameOverMessage`
  - `GameErrorMessage`

建议将 V3.9 字段逐步补到 DTO：

- `matchId`
- `rulesVersion`
- `seedHash`，实时 start/inquire 不暴露完整 seed
- `round`
- `tick`
- `phase`
- `nodes`
- `weather`
- `tasks`
- `bounties`
- `contests`
- `events`
- `actionResults`
- `scorePreview`

### 4.3 Match Lifecycle

状态机：

```text
IDLE
-> STATING
-> RUNNING
-> OVER
```

建议补充语义：

- `IDLE`：等待注册。
- `STATING`：已广播 start，等待 ready。
- `RUNNING`：按 Tick 结算。
- `OVER`：已写出 Replay over 和 result。

关键流程：

1. `Director.reset()` 初始化配置、战场、回合管理器和 Replay。
2. `registerPlayer()` 收集两个客户端的玩家元数据，并绑定红蓝双方。
3. `startMatch()` 加载地图，绑定阵营，初始化规则 Keeper，广播 start。
4. `playerReady()` 收齐 ready，进入 running，广播 inquire。
5. `playerAction()` 收集动作，收齐或超时后结算。
6. `directPlay()` 调用规则 Keeper，写 Replay，推进下一回合。
7. `gameOver()` 输出结果并切换状态。

### 4.4 Map Repository

当前默认地图文件为 `server/src/main/resources/maps/map_config.json`，该文件按 Unity 渲染契约组织。服务端通过 `GameMapLoader` 将其转换为内部 `GameStartMap`，并复用现有地图校验。`server/src/main/resources/maps/map_config.xlsx` 保留为兼容输入，方便表格维护和临时调试。

- `maxX`
- `maxY`
- `data`
- `layers`
- `nodes`
- `edges`
- `routePaths`

Unity JSON 的关键映射：

- `grid.width/height` -> `maxX/maxY`
- `map.data` -> `data`
- `layers.terrainData/objectData/weatherRegionData` -> `layers.terrainData/objectData/weatherData`
- `nodes[].type` -> `GameMapNode.type/nodeType`
- `edges[].fromNodeId/toNodeId/pathId` -> `GameMapEdge.fromNode/toNode/pathId`
- `routePaths[]` 原样保留给 Reply 和前端渲染使用

设计要求：

- 正式默认使用 `server/src/main/resources/maps/map_config.json`。
- xlsx/旧 JSON 继续读取，但不作为后续主契约扩展目标。
- 地图校验必须前置：
  - 起点唯一。
  - 终点唯一。
  - 每个 edge 的端点存在。
  - S01 到 S15 可达。
  - 显示网格长度等于 `maxX * maxY`。
  - 正式地图包含 80x60、15 个核心站点和至少三条路线。

### 4.5 Rule Engine

继续使用 `GameRoleKeeper` 作为规则扩展点。短期只有一个 `LycheeGameRoleKeeper`，后续可拆成多个 Keeper，但必须保持确定性顺序。

建议分层：

- `ActionNormalizer`：空动作转 WAIT，同类动作数量限制。
- `ActionValidator`：校验动作合法性并生成 actionResults。
- `MovementRule`：路线移动、进度、改道。
- `FreshnessRule`：鲜度损耗、好果转坏果。
- `GateRule`：朱雀门验核。
- `DeliveryRule`：终点交付和基础得分。
- `ResourceRule`：资源领取与使用。
- `GuardRule`：设卡、攻坚、强制通行。
- `ContestRule`：窗口争夺。
- `SquadRule`：小分队延迟落地。
- `TaskRule`：皇榜任务与悬赏。
- `ScoreCalculator`：最终得分。

MVP 不必一次性拆文件，但设计上应避免把全部 V3.9 继续堆进单个 Keeper。

### 4.6 State Projector

规则状态和协议状态分离：

- 内部状态：`LycheeTeamState`、地图节点、资源、任务、天气、窗口、事件队列。
- 对外状态：`GameInquire`、`PlayerInquire`、Replay frame。

`State Projector` 负责：

- 把内部状态投影为 `inquire`。
- 把内部状态投影为 Replay round。
- 控制可见性字段。
- 保证前端和 Agent 不依赖后端内部类。

当前实时 `inquire` 按玩家视角单独生成。V4.8.3 定稿版将资源点库存调整为公开信息，`nodes[].resourceVisible` 固定为 `true`，资源点返回完整 `resourceStock`，非资源点返回空对象；资源领取失败按实际库存返回 `RESOURCE_NOT_ENOUGH`。`SQUAD_SCOUT` 和 `INTEL` 仍可维护 `scoutedNodeIds`，但不再用于控制资源库存可见性。活跃未完成悬赏的 `rewardResourceType` 在实时 `bounties[]` 和 `BOUNTY_CREATE` 事件中隐藏，完成/领取后才公开。Replay/debug replay 保留完整资源与悬赏状态，用于赛后审计和回放。

### 4.7 Event Log

当前已有 `LycheeRoundEvents` 和 `LycheeReplayEvent`。

建议事件成为规则结算的统一副产物：

- `MOVE_PROGRESS`
- `NODE_ENTER`
- `FRESHNESS_DROP`
- `GOOD_TO_BAD`
- `VERIFY_GATE_COMPLETE`
- `DELIVER_SUCCESS`
- `INVALID_ACTION`
- `ACTION_REJECTED`：业务拒绝事件，不计非法动作罚分；例如同一任务或资源已被对手读条占用时返回 `OBJECT_BUSY`。
- 后续扩展窗口、资源、小分队、天气、任务事件。
- 当前已包含 `WINDOW_CONTEST_START`、`WINDOW_CARD_REVEAL`、`WINDOW_CONTEST_END`、`TASK_REFRESH`、`BOUNTY_CREATE`、`BOUNTY_CLAIM`、`RUSH_START`、`BREAK_ORDER_BIND`、`COST_BANKRUPT` 等进阶事件。

事件同时服务：

- `inquire.events`
- `actionResults`
- Replay round messages
- 调试审计

### 4.8 Replay Writer

保留 `ReplayMachine` 一行一帧写法：

```text
{"type":"start",...}
{"type":"round","round":1,...}
{"type":"round","round":2,...}
{"type":"over",...}
```

要求：

- 不带 TCP 长度前缀。
- 每行完整 JSON。
- start 包含 `type/matchId/rulesVersion/seed/durationRound/mapId/mapConfigFile/map/players/nodes/edges/routePaths/weatherSchedule`；同时保留旧字段 `weatherEvents` 以兼容既有工具。
- round 包含 players、events/messages、nodes、weather、tasks、bounties、contests、scores；Replay 使用权威全量状态，不按实时玩家视角裁剪隐藏字段。
- over 包含 winner、players、scoreDetail。
- 公开回放默认写入 `replay.txt`；裁判审计回放默认写入 `debug_replay.txt`，当前每个 `debug_round` 记录该回合原始提交动作和服务端事件，不通过实时接口下发。
- 同 seed、同动作序列可复现。

后续建议增加：

- 为 `reply_full_coverage_unity_v2.txt` 建立完整 JSON Schema 测试，覆盖 start/round/over 的所有前端消费字段。
- 将 `weatherSchedule` 的 `region/endRound/forecastRound` 从兼容默认值升级为强配置字段。

### 4.9 log.txt 服务端审计日志

服务端启动时通过 `LogFileConfigurer` 在项目根目录写入 `log.txt`。该文件面向服务端排障和裁判复盘，不作为实时协议下发给玩家。

当前审计日志统一以 `服务端审计` JSON 记录关键链路：

- 客户端连接建立、断开。
- 服务端接收的完整上行协议包：`registration/ready/action`，包含消息名、玩家 ID、回合、payload 字节数和脱敏后的 payload。
- 服务端发送的完整下行协议包：`start/inquire/error/over`，包含 matchId、玩家 ID、回合、payload 字节数和脱敏后的 payload。
- 玩家动作包的接收、拒绝、服务端超时补 `WAIT`。
- 每回合结算前的动作快照，以及结算后的事件列表。

脱敏规则：`seed/token/password/secret/credential/authorization` 等敏感字段写入 `***`；`seedHash` 属于公开摘要，保留原值。日志 payload 单行输出，超长内容会截断并标记 `payloadTruncated=true`。公开 `replay.txt` 只保留观战回放所需权威状态；`debug_replay.txt` 保留裁判审计帧；`log.txt` 记录实时收发包与服务端执行轨迹，三者分工不同。

## 5. Tick 结算顺序

每个 Tick 使用固定回合窗口。服务端下发 `inquire` 后记录该回合开始时间，`roundMaxTimeout` 当前默认 1000ms；窗口到期前只收集 action，不因双方动作提前到齐而立即结算。窗口到期时，服务端为缺失玩家补 `WAIT`，再统一执行规则、写 Replay 并下发下一回合 `inquire`。

MVP Tick：

1. 收集当前回合双方动作。
2. 缺失动作补 `WAIT`。
3. 标准化动作。
4. 校验动作并记录非法结果。
5. 执行移动/等待/验核/交付。
6. 结算鲜度损耗。
7. 结算好果转坏果。
8. 同步玩家元数据。
9. 计算得分。
10. 写 Replay round。
11. 判断结束或进入下一回合。

当前 V3.9 Tick 已在 MVP 基础上插入读条、冻结成本、资源、窗口、小分队、任务、天气和终局急策，核心顺序如下：

1. Tick 开始创建 `LycheeRoundEvents`。
2. 结算 buff 持续时间、设卡风化、RUSH 阶段触发。
3. 按配置刷新普通任务；RUSH 触发 Tick 额外刷新终局任务。
4. 过期任务失效，设卡持有触发悬赏，已派出小分队到期落地。
5. 到期窗口揭牌并结算胜负。
6. 创建本 Tick 新窗口：RESOURCE、TASK、OBSTACLE、GATE、DOCK、PASS。
7. 刷新本 Tick 公共对象读条锁快照，记录已被占用的任务和资源。
8. 对每队执行主动作或推进已有读条。
9. 结算鲜度损耗、好果转坏果和冻结成本破产。
10. 同步投影状态、Replay 和 actionResults。

关键时序约束：

- SET_GUARD 在完成 Tick 写入 guard 状态，但阻挡从下一 Tick 开始生效；同 Tick 已进入目标节点的敌方不被追溯拦截。
- 当前实现每队同时只有一个主读条，因此冻结成本先用 `frozenGoodFruit` 记录单读条成本；当鲜度阈值清算扣到冻结好果时，该读条进入 `COST_BANKRUPT`，清空进度和剩余冻结成本，不产生收益。
- 好果转坏果按“可支配好果优先，冻结好果兜底”扣除；冻结好果被扣除时会发出 `COST_BANKRUPT` 事件。
- RUSH 阶段是持久状态：一旦满足触发条件，`LycheeMatchState.rushActive=true`，后续 Tick 不再回退。
- RUSH 的理论剩余交付时间触发受 `minRound` 约束；`forceRound` 不受 `minRound` 约束。
- 小分队仅在 RUSH 实际触发后禁止新提交，触发前已进入延迟队列的小分队继续落地。

## 5.1 当前进阶规则语义

### 5.1.1 BREAK_ORDER 绑定模型

`BREAK_ORDER` 不再作为独立空放动作使用。选手必须在绑定动作上携带：

```json
{
  "action": "VERIFY_GATE",
  "targetNodeId": "S14",
  "rushTactic": "BREAK_ORDER"
}
```

合法绑定动作来自配置 `rush.tactics.BREAK_ORDER.bindActions`，当前为：

- `BREAK_GUARD`：本次攻坚 `attackValue + attackBonus`。
- `VERIFY_GATE`：本次验核时间减少 `verifyRoundReduction`，但不低于 `minVerifyRound`。

成本规则：

- 优先消耗 `goodFruitCost` 篓好果。
- 好果不足且 `badFruit >= badFruitCost` 时，消耗坏果作为兜底。
- 两者都不足时，本次绑定返回 `RESOURCE_NOT_ENOUGH`。
- 空放 `BREAK_ORDER` 或绑定到未配置动作，返回 `INVALID_ACTION_TYPE` / `RUSH_TACTIC_INVALID_BINDING`。
- `BREAK_ORDER` 不允许绑定 `WINDOW_CARD`，也不影响窗口争夺点数。

### 5.1.2 破关悬赏

悬赏由设卡状态触发，当前支持：

- 满防持有。
- 同一方长期持有。
- 连续有效阻挡。
- KEY_PASS 有效交火次数。

有效窗口交火定义为双方在窗口中都提交非 `ABSTAIN` 且都实际消耗了资源或行动点。KEY_PASS 节点的有效窗口会累计 `effectiveCombatCount` 和 `keyPassCombatCount`。PASS 窗口中攻方失败会额外计为一次有效阻挡。

悬赏领取语义：

- 只有完成方当前总分低于防守方当前总分时，才获得悬赏分。
- 完成方不低于防守方时，只获得通行/破关效果，不增加悬赏分。
- 破关悬赏不再随机发放资源；活跃悬赏实时只公开类型、节点、触发原因、分值和归属。
- `BOUNTY_CLAIM` 公开领取结果和是否得分；Replay/debug replay 保留完整悬赏状态，供赛后审计。

### 5.1.3 任务与窗口

当前窗口类型包括：

- `RESOURCE`
- `TASK`
- `GATE`
- `DOCK`
- `PASS`
- `OBSTACLE`

TASK 窗口胜方会启动任务处理；若窗口结束时任务已经超过原 `expireRound`，胜方获得一次保护处理机会，保护期内任务不自然过期且对手不能再抢该任务。窗口结束当 Tick 只写入读条/休整状态，读条进度从下一 Tick 开始推进。TASK 窗口平局时，双方休整；若任务已经超过原 `expireRound`，任务立即过期并记录失败原因。RESOURCE 当前没有自然过期字段，窗口只冻结该次库存分配。DOCK 窗口按配置 `window.dockProcessTypes` 识别 `BOARD`、`WATER_TRANSFER` 等码头处理类型；客户端码头登船动作推荐使用大写 `DOCK`，服务端仍兼容旧版小写 `dock`，两者仅作为 `BOARD` 登船处理别名；其他公开处理点仍使用 `PROCESS`；暴雨可通过天气配置增加这些处理的读条时间。

`BOAT_RIGHT` 通过 `resourceEffects.BOAT_RIGHT.effectType=DOCK_MARKER` 作为水路换运任务资源标记，不提供窗口点数加成，也不作为主动 `USE_RESOURCE` 生效。

同对象读条锁：若一方已经在对某个任务或资源读条，另一方后续再提交同一对象动作，服务端返回 `ACTION_REJECTED/OBJECT_BUSY`，不启动新读条，也不计入 `INVALID_ACTION`。同 Tick 双方同时抢同一对象时，可窗口化对象仍优先进入窗口争夺；不可窗口化或未进入窗口的公共对象由三层公平账本选出一方启动读条，另一方返回 `OBJECT_BUSY`，避免按 playerId、阵营或连接顺序长期偏向一方。

任务刷新规则：

- 普通任务按配置 round 刷新，并受 `tasks.maxActive` 的普通任务上限约束。
- RUSH 任务只在 RUSH 实际触发 Tick 刷新，不受普通任务活跃上限和普通任务实例上限阻挡。
- 目标点选择会检查双方理论可达、公平距离差和过期前能否完成处理。

### 5.1.4 主车队 CLEAR

主车队 `CLEAR` 由配置 `obstacles.clearActions` 开关控制，目标必须是当前节点或相邻节点，且目标节点存在障碍。

当前配置项：

- `obstacles.mainClearRound`：主车队清障读条 Tick 数。
- `obstacles.mainClearGoodFruitCost`：启动清障时冻结的好果成本。
- `obstacles.residualPassTaxRound`：非清障方近期通过已清障节点时额外支付的 Tick 数。
- `obstacles.residualPassTaxDurationRound`：清障残留通行税持续 Tick 数。

执行语义：

- 启动时冻结配置数量的好果，不立即扣除。
- 读条完成后扣除冻结好果，清除目标节点障碍并产生 `OBSTACLE_CLEAR` 事件。
- 成功清障会记录清障残留归属；清障方免残留税，非清障方在残留期内通过该节点会额外产生 `OBSTACLE_RESIDUAL_TAX`。
- 若读条期间鲜度阈值清算导致冻结好果被转坏果，当前清障进程进入 `COST_BANKRUPT`，障碍保留，进度和冻结成本清空。
- 若同 Tick 双方对同一可开窗口障碍点提交 `CLEAR`，优先进入 `OBSTACLE` 三拍窗口；窗口胜方按窗口结果清障。
- `FORCED_PASS` 可对相邻障碍节点支付时间税获得本队一次通过资格，但不会清除障碍，也不会创建清障残留。

### 5.1.5 失联退赛清理

连续缺失动作达到配置 `retirement.retireAfterMissingRounds` 后，队伍进入 `RETIRED`：

- 服务端因 round timeout 自动补的 `WAIT` 只用于本 Tick 兜底结算，仍累计 `missingActionRounds`；玩家主动提交任意 action，包括主动 `WAIT`，才清零连续失联计数。
- 主车队从实时地图投影中移除，并清空移动、读条、强通权益和冻结成本。
- 本队未落地小分队从在途队列注销。
- 本队参与的未决窗口优先强制结算给未退赛方，使未退赛方获得本次窗口权益；只有找不到明确存活对手时才标记为 `CANCELLED_BY_RETIREMENT`。
- 本队所有有效设卡 `defense` 归 0，不再产生阻挡、悬赏或窗口触发。
- 后续 Tick 不再执行该队动作，也不再获得后续分数；另一方继续比赛。

## 6. 错误处理

当前已补协议级错误消息：

```json
{
  "msg_name": "error",
  "msg_data": {
    "round": 12,
    "playerId": 1111,
    "errorCode": "INVALID_ACTION_TYPE",
    "message": "Unknown action."
  }
}
```

错误分两类：

- 协议错误：JSON、长度、玩家身份、回合号、消息类型。当前已对非法长度前缀和非法 JSON 返回 `error`。
- 动作名解析错误：`action` 字段不是服务端支持的动作枚举时，返回协议级 `error`，`errorCode=INVALID_ACTION_TYPE`、`message=Unknown action.`，不再归类为 `INVALID_JSON`。
- 动作错误：目标不可达、资源不足、状态不允许、重复提交、动作冲突。

动作错误不一定断开连接，应该进入下一帧 `actionResults`。

## 7. 配置设计

保留 `game-default.yaml`，并将地图和荔枝规则拆成独立配置文件：

- `server/src/main/resources/maps/map_config.json`：正式地图配置，包含 Unity 网格、图层、节点、边、路径和渲染契约。
- `server/src/main/resources/maps/map_config.xlsx`：兼容地图配置，包含任务书规定的地图网格、对象、天气区域、节点、边和候选配置 sheets。
- `lychee-rule-set.json`：资源、天气、窗口、任务、障碍、设卡、小分队、RUSH 等规则参数。

`game-default.yaml` 负责引用这些配置，并补齐：

- `matchId`
- `rulesVersion`
- `seed`
- `durationRound`
- `map.path`
- `output.replayFilePath`
- `output.debugReplayFilePath`
- `output.dataFilePath`
- 各规则参数

启动参数和 YAML 默认值必须统一。当前默认值已收敛为：`roundMaxTimeout=1000ms`、`maxRegisterTimeout=30000ms`、`maxReadyTimeout=30000ms`、`player.number=2`、`map.path=classpath:maps/map_config.json`、`output.replayFilePath=./replay.txt`、`output.debugReplayFilePath=./debug_replay.txt`。`-n` 只接受 `2`；如果系统属性、YAML 或其他启动方式把 `game.player.number` 改成非 2，服务端初始化直接失败，避免出现单人局、多客户端局或电脑补位局。

### 7.1 线上外置地图启动

服务端默认地图仍为 `classpath:maps/map_config.json`，默认规则文件仍为 `classpath:lychee-rule-set.json`。线上环境如需临时切换地图，不需要修改 Java 代码，也不需要重新打包，只需要在启动命令中通过 `-m` 或 `--map` 指定外部地图文件：

```bash
java -jar Lychee-Arena-Server-1.0.0-SNAPSHOT.jar -h 0.0.0.0 -p 30000 -m /opt/lychee/maps/map_config.json
```

`-m/--map` 会覆盖运行时配置 `game.map.path`；未传该参数时，服务端继续使用 `game-default.yaml` 中的 `classpath:maps/map_config.json`。外置地图文件支持 `.json` 和 `.xlsx`，推荐线上统一使用 JSON。后续换地图时，只替换 `/opt/lychee/maps/map_config.json` 并重启服务端即可，服务端代码和 jar 包保持不变。

## 8. 测试策略

已有测试：

- 地图加载。
- `map_config.json` 加载、Unity 字段映射、routePaths 保留和地图校验。
- `map_config.xlsx` 加载并复用地图校验。
- 移动进度。
- 鲜度腐坏。
- 交付计分。
- TCP frame decoder 字节长度、粘包、分包测试。
- 协议级 `error` 回包测试。
- `registration -> start -> ready -> inquire` 生命周期测试。
- 固定回合窗口测试：双方动作提前到齐时，不得在 `roundMaxTimeout` 到期前推进下一回合。
- Replay start/round/over schema 测试。
- 非法动作 actionResults 测试。
- `VERIFY_GATE -> DELIVER` 测试。
- 超时补 WAIT 测试。
- 断线/退赛策略测试。
- seed 可复现测试。

建议新增：

- 双 Bot 完整局测试。

## 9. 迁移路线

### Phase 1：稳固 MVP

- 修正 shade mainClass。
- 修正字节级 framing。
- 统一 ready/round timeout 默认值（已落到 YAML、`RuntimeSettings` 和 CLI 默认值）。
- 增加 `error` 消息。
- 增加 `actionResults`。
- 补 `tick`、`phase`、`events` 到 inquire。

### Phase 2：完成基础 Bot 路径

- 实现 `VERIFY_GATE`。
- `DELIVER` 强制要求 verified。
- 最小 Bot 流程：`MOVE ... -> VERIFY_GATE -> MOVE S15 -> DELIVER`。
- Replay 显示验核与交付事件。

### Phase 3：进阶对抗

- 资源、天气：已完成基础配置化实现。
- 设卡、攻坚、强制通行：已完成基础实现，并补充冻结成本破产和设卡 T+1 生效语义。
- 窗口争夺：已完成三拍窗口，接入 RESOURCE/GATE/PASS/TASK/DOCK/OBSTACLE。

### Phase 4：高阶规则

- 小分队：已完成基础派出、延迟落地、RUSH 后禁用新小分队。
- 皇榜任务：已完成普通任务、RUSH 任务、任务窗口、过期处理和 T04 目标丢失失败。
- 破关悬赏：已完成主要触发和追赶得分限制，不发随机资源。
- 宫宴冲刺：已完成持久 RUSH 阶段和终局任务刷新。
- 终局急策：已完成 RUSH_SPEED、RUSH_PROTECT、BREAK_ORDER 绑定模型。

## 10. 验收标准

MVP 验收：

- 两个基础 Bot 可完成一局。
- 未提交动作按 WAIT。
- 非法 MOVE 不崩溃，有事件或 actionResults。
- Replay 可被前端逐帧播放。
- `data.csv` 包含双方最终状态和得分。
- `mvn -q test` 通过。

`data.csv` 当前表头为：

```csv
team_id,online,round,good_fruit_number,freshness,total_score,score_delivery,score_good_fruit,score_freshness,score_time,score_tasks,score_bounty,score_penalty,progress,player_name
```

其中 `online` 表示玩家结束时是否在线，`total_score` 表示总分。旧字段名 `offline` 和 `total_scope` 不再输出，避免与实际布尔值和总分含义相反或拼写歧义。

完整 V3.9 验收：

- 可独立跑完一局正式比赛。
- 可拒绝非法动作。
- 可生成完整状态帧和事件流。
- 可生成完整 Replay。
- 可输出结算。
- 同一随机种子结果可复现。

## 11. 后续 TODO

本轮停点：只完成 `map_config.json` 地图输入契约和 `reply_full_coverage_unity_v2.txt` Reply 主结构适配；服务端启动后进入联测。以下内容作为后续迭代处理：

- 建立 Reply v2 完整 JSON Schema，逐字段覆盖 start/round/over，与前端播放工具共同锁定兼容性。
- 将 Unity 地图中的 `legend/weatherRegionRule/assetMapping/dynamicRenderContract` 从透传字段升级为可选强校验。
- 将 `weatherSchedule.region/endRound/forecastRound` 从兼容默认值改为规则配置驱动。
- 按 `MovementRule/ResourceRule/GuardRule/ContestRule/TaskRule/SquadRule/ScoreCalculator` 拆分当前较大的 `LycheeGameRoleKeeper`。
- 收敛实时 `inquire`、公开 `replay.txt`、审计 `debug_replay.txt` 的字段边界，避免隐藏信息误发。
- 增加双 demo 客户端完整局联调脚本，并把生成的 `replay.txt/data.csv` 纳入样例回归。

## 12. V4.8.3 定稿差异落地

本节记录从旧版设计文档迁移到《一骑红尘：荔枝争运战 游戏逻辑设计文档（定稿）》时，本轮服务端已实现的变化点和后续优化点。当前实现仍保持 `LycheeGameRoleKeeper` 单 Keeper 主体，但按模块边界组织新增逻辑，后续拆分时可以直接迁移到独立规则组件。

### 12.1 模块设计方案

- `RuleSetConfig`：统一承载定稿版静态规则。当前默认 `taskScoreCap=180`、`bountyScoreCap=80`、`deliveryScoreFullTaskScore=180`、`timeScoreFullTaskScore=90`，配置文件 `lychee-rule-set.json` 与 Java 默认值保持一致。
- `MovementRule`：以毫秒制边进度作为权威移动进度，路线总耗时由边距离、基础路线耗时和天气倍率决定；马匹和 RUSH 加速只影响每 Tick 推进量，不再缩短边总耗时。
- `ActionSourceRule`：区分服务端超时自动补的 `WAIT` 和玩家主动提交的 `WAIT`。自动 `WAIT` 在移动中继续滑行，主动 `WAIT` 仍按刹车/等待处理。
- `ResourceRule`：资源点库存改为公开信息，实时 `inquire.nodes[].resourceStock` 始终投影实际库存，非资源点返回空对象；资源不足统一返回 `RESOURCE_NOT_ENOUGH`。
- `BuffRule`：马匹类移动资源改为覆盖语义。再次使用马匹资源会替换当前马匹 buff，并刷新持续回合，不再因为已有马匹 buff 直接拒绝。
- `TaskRushRule`：RUSH 实际触发 Tick 支持对已验关或已交付队伍补完成终局验关任务。已满足条件的队伍只补发一次任务分，并记录 `TASK_RETRO_COMPLETE` 事件；已交付队伍只同步任务分和总分，不重算原交付时间分。
- `ScoreCalculator`：任务分和悬赏分分别封顶。最终 `scoreDetail` 对任务分使用 `taskScoreCap`，对悬赏分使用 `bountyScoreCap`，避免二者共用同一上限。
- `StateProjector`：`PlayerInquire` 和 Replay 玩家帧新增 `edgeProgressMs`、`edgeTotalMs`、`edgeProgressPermille`，保留旧字段 `moveProgress/currentEdgeCost` 作为过渡兼容字段。

### 12.2 已实现变化点

- 定稿版计分上限：任务分默认上限为 180，悬赏分独立上限为 80；送达分使用 `min(1, 0.5 + taskScoreRaw / 180)`，用时分使用 `min(1, taskScoreRaw / 90)`。
- 防直冲计分：纯直冲只能获得保底送达分，任务基础分达到 60/90/110 时分别获得 15/20/15 的里程碑奖励。
- 防白嫖路线收益：主车或小分队清障后记录残留通行税，非清障方 30 Tick 内通过额外支付 6 Tick，强闯障碍只给本队一次通过资格，不清障。
- 毫秒制移动进度：移动中每 Tick 暴露边进度毫秒值和千分比；抵达节点时清零边进度。
- 自动等待滑行：超时补 `WAIT` 不再让正在移动的队伍立刻停车，玩家主动 `WAIT` 行为保持原语义。
- 资源公开：实时状态帧公开资源点库存，资源领取失败不会再通过隐藏库存语义返回泛化错误。
- 马匹覆盖：`FAST_HORSE`、`SHORT_HORSE` 以及同类移动 buff 按新资源覆盖旧资源，刷新持续回合。
- RUSH 回溯任务：RUSH 启动时，已完成验关或已交付的队伍可回溯完成终局验关任务并获得封顶内任务分，已交付队伍的 `scoreDetail.tasks/total` 会同步刷新。
- 独立悬赏封顶：悬赏得分在领取和最终结算时均按 `bountyScoreCap` 约束。
- 皇榜任务模板收敛：默认配置仅保留 T01、T02、T04、T06、T08、T09；T03/T10 分别并入鲜度评分和交付评分。
- 皇榜任务刷新拆分：普通刷新只使用非 `RUSH_VERIFY_GATE` 模板，普通任务实例上限为 6；RUSH 触发当帧只刷新 1 个 T09，T09 不占普通任务实例上限且默认不过期。
- 窗口过期保护：任务窗口争夺期间冻结自然过期；胜方在原过期后获得一次保护读条机会，平局且已过期则立即失败过期。
- T04 候选收敛：默认清障任务候选只保留 `S06/S08`，`S11` 仍可作为地图障碍点，但不再作为默认 T04 清障任务目标。
- T04 目标丢失：清障任务目标被非任务动作清除时，任务进入失败，不补刷、不加分。
- 破关令收敛：`BREAK_ORDER` 只允许绑定 `BREAK_GUARD`、`VERIFY_GATE`，不再影响 `WINDOW_CARD`。
- 协议投影补齐：`inquire` 与 Replay 均输出新增移动进度字段，便于前端显示定稿版行进条。

### 12.3 测试覆盖

- `LycheeGameRoleKeeperTest` 覆盖 V4.8.3 静态配置、移动进度毫秒字段和千分比。
- `DirectorInquireProjectionTest` 覆盖资源库存公开投影，以及 `PlayerInquire` 新移动字段投影。
- `LycheePhase3RuleTest` 覆盖马匹资源覆盖刷新、资源不足错误、RUSH 回溯任务完成、T04 目标丢失、窗口过期保护、窗口结算后下一 Tick 推进、全类型平局冷却抑制、破关令绑定限制、任务分和悬赏分独立封顶。

### 12.4 后续优化点

- 将 `LycheeGameRoleKeeper` 中新增的移动、资源、RUSH 任务和计分逻辑拆到 `MovementRule/ResourceRule/TaskRushRule/ScoreCalculator`，降低单类复杂度。
- 逐步废弃 `moveProgress/currentEdgeCost` 等旧移动兼容字段，待前端和 Bot 全量切换到毫秒制字段后移除。
- 若后续仍需要“已侦察节点”展示，可单独新增 `nodes[].scouted` 或队伍视角字段；当前定稿版资源公开后不再依赖该字段控制库存可见性。
- 为 `TASK_RETRO_COMPLETE`、`BUFF_OVERWRITE`、`MOVE_PROGRESS` 新字段建立 Replay JSON Schema，避免前端播放工具遗漏新增事件字段。
- 将 RUSH 回溯任务从“按 `processType=RUSH_VERIFY_GATE` 查找”升级为显式配置任务 id，降低后续多终局任务并存时的歧义。
- 补充长局集成测试，覆盖天气倍率、马匹推进量、自动等待滑行和交付计分在完整路径中的组合效果。

## 13. V4.2 中等难度地图调优

本轮将默认 Unity 地图 `map_config.json` 从 V4.1 Demo 图调整为 `V4.2-MEDIUM` 中等难度竞技图。目标是保留 15 个核心站点和现有协议契约，同时让官道、水路、山路、关隘、驿站、码头都成为有效对战决策点。

### 13.1 已实现变化点

- 官道仍作为稳定主路线：`S01-S02-S03-S07-S09-S10-S11-S12-S13-S14-S15` 保持完整可达，部分中段距离下调，作为安全但不绝对最快的基准线。
- 水路强化为可竞争路线：下调 `S04-S05`、`S05-S07` 距离，新增 `S05-S09` 水路，使码头和水驿能在中局绕开荆襄或洛阳附近拥堵，但仍受 `BOARD/WATER_TRANSFER` 读条和暴雨天气影响。
- 山路强化为高风险高收益路线：下调 `S01-S06-S08-S10` 总距离，新增 `S03-S06` 与 `S07-S08` 切换边，让玩家可以从官道转入山路抢武关，也会更依赖清障、小分队和天气判断。
- 关隘争夺被前置和后置：`S10 武关` 继续是核心 KEY_PASS，`S09-S11` 直连改为更长的 BRANCH 应急绕行，避免默认跳过武关；`S11 潼关驿` 加入障碍候选和清障任务候选。
- 码头不再只有单一路径：新增 `S04-S07` BRANCH 陆上转运边，使暴雨或码头窗口失利后仍有较慢的回主线选择。
- 兼容表格地图 `server/src/main/resources/maps/map_config.xlsx` 已同步到同一套节点、图层、边、任务候选和校验计数，继续作为旧表格维护链路和测试输入。

### 13.2 后续优化点

- 建立地图平衡脚本，自动计算官道、水路、山路在晴天、暴雨、山雾、设卡和障碍组合下的理论耗时。
- 将默认地图的路线胜率、平均交付回合和窗口触发位置纳入完整局回归，用数据继续微调中等难度。
- 为 Unity 地图增加可视化预览校验，确认新增 `routePaths` 与地形图层显示一致。
- 如后续要提升到困难图，可以新增可选节点和更多单向事件边，但应先确认客户端 UI 和 Bot 策略都支持新节点规模。

## 14. 窗口争夺重复平局兜底

### 14.1 问题来源

回放分析发现，红蓝双方在同一节点、同一任务上持续提交相同窗口动作时，单场窗口能够按定稿规则正常 3 拍结算为 `DRAW`，但休整结束后双方又会重新提交同一对象动作，导致同一对象反复生成新的窗口争夺。例如 `TASK@S09/T_003` 可以出现多次 `WINDOW_CONTEST_START -> WINDOW_CONTEST_DRAW -> RESTING` 的循环。

### 14.2 服务端策略

- 保留定稿文档 4.10 的窗口平局规则：3 拍结束后双方拍胜点相同，仍统一判定为 `DRAW`，不按新鲜度、好果数或消耗成本二次判胜。
- 新增对象级平局重试上限 `window.maxDrawRepeatsPerObject`，默认值为 `2`；`0` 表示关闭该兜底。
- 对象 key 规则：
  - `TASK:{taskId}`
  - `RESOURCE:{targetNodeId}:{resourceType}`
  - `GATE/DOCK/PASS/OBSTACLE:{targetNodeId}`
- 当同一对象处于冷却期内，或已达到平局上限后，双方再次同 Tick 抢同一对象时，服务端不再创建新 `contestId`，并为提交方记录 `INVALID_ACTION/WINDOW_DRAW_RETRY_LIMIT`。
- 被拦截的动作只消费本 Tick，不会让任一方按 playerId 顺序进入读条，也不会把玩家伪装成仍处于窗口争夺中。

### 14.3 客户端建议

- 收到 `WINDOW_DRAW_RETRY_LIMIT` 后，应调整策略：换牌、错峰提交、切换目标、绕路或放弃该对象。
- L4/L5 客户端不应在同一对象连续平局后继续原样提交同一动作，否则会浪费 Tick 并累积非法动作事件。
- 后续可在客户端策略层维护对象级窗口平局计数，提前规避服务端兜底触发。

## 15. V4.8.7 路线平衡稳定性调整

本轮只做数值、地图边和验收口径收敛，不新增玩家动作、协议字段、资源类型、状态类型或结算流程。调优目标是同时压住“水路过强”“山路没人选”“官道白拿高收益”三类风险。

### 15.1 已实现变化点

- 山路基础耗时从 `1.95` 回调到 `1.87`，鲜度损耗保持 `0.08/s`，使山路仍是高代价绕行线，但不再因为“慢 + 高损耗”叠加变成陷阱路线。
- 山雾风险压平：`MOUNTAIN_FOG.freshnessMultiplier=1.0`，山路通行倍率从 `1.3` 调整为 `1.15`，小分队侦察额外延迟从 `4` 回调到 `2`。
- 水路仍保持最快基础定位：`WATER=1.2`、鲜度损耗 `0.04/s`；暴雨下水路通行倍率仍为 `1.35`，码头/换运读条额外 `+4`，保留水路的天气与码头风险。
- `E13 S05 -> S07` 从 `WATER` 改为 `BRANCH`，水路转入中段必须支付支路转换成本，避免水路同时拥有快线、保鲜和低成本吃中段收益。
- 官道高任务收益必须绑定客观成本。无对手时，`80+ taskScoreRaw` 应来自清障、读条、资源检查、绕行、关键关口处理或天气压力；有对手时可额外来自窗口争夺。

### 15.2 平衡目标

- 水路低风险任务收益目标控制在 `60-63 taskScoreRaw`，优势来自速度和保鲜，但要承担码头窗口、暴雨和转线成本。
- 官道低风险任务收益目标控制在 `62-65 taskScoreRaw`，优势来自稳定和低风险，高收益必须付出客观成本。
- 山路低风险任务收益目标控制在 `65-70 taskScoreRaw`，优势来自绕行和任务补偿，风险来自慢速、高鲜度损耗、山雾和障碍处理。
- `S07` 对水路转线玩家的一次性收益期望控制在 `8-12` 分；`E13` 改为支路后，转线净收益应接近 `0-4` 分，而不是无脑收益。

### 15.3 机制冻结边界

- 本路线平衡调整不新增局部鲜度缓冲池、路线回血、新道具、新地形、新怪物或新的路线锁定机制。
- 若平衡验收失败，优先调整路线耗时、边距离、天气覆盖、路线类型、任务/资源投放位置和收益区间。
- 客户端仍通过现有 `MOVE`、资源、设卡、攻坚、窗口争夺、皇榜任务、小分队和宫宴冲刺动作体系做决策。

### 15.4 测试覆盖

- `LycheeRouteBalanceConfigTest` 覆盖山路基础耗时、山雾倍率、小分队山雾延迟、水路暴雨风险和 `E13` 支路转换。
- `GameMapLoaderTest` 覆盖默认 JSON 地图与表格地图的路线类型计数和 `E13 S05 -> S07` 边定义。
- 后续完整局回归应继续统计三条路线的胜率、平均交付回合、任务分分布、窗口触发次数和非法动作次数。

## 16. 同对象读条锁与 OBJECT_BUSY

### 16.1 问题来源

回放中曾出现双方先后对同一任务或资源进入读条的情况。先完成的一方会完成任务或扣减资源库存，后完成的一方随后被服务端判为 `TASK_NOT_FOUND` 或 `RESOURCE_NOT_ENOUGH`。这会让客户端看起来像提交了非法动作，但实际原因是同一公共对象缺少读条占用保护。

同策略镜像对战中还曾出现只改变 `playerId` 后高编号玩家稳定获得节奏先手的问题。根因是旧结算顺序以 `playerId` 升序为基准，再按回合奇偶整体翻转；在固定节奏、重复同帧争用的对局里，关键争用会持续落到同一侧。

### 16.2 服务端策略

- 每个 Tick 在窗口争夺创建完成后、普通主动作执行前，服务端刷新一次公共对象读条锁快照。
- 普通排序使用 `seed + round + phase + objectKey + 玩家身份盐` 生成稳定哈希裁决分；`playerId` 只作为身份盐输入，不按编号大小排序。
- 对真实独占冲突，服务端使用三层公平账本：全局玩家对、同阶段玩家对、同对象玩家对。排序时先比较全局历史胜出次数，再比较同阶段胜出次数，再比较同对象胜出次数；仍相同时再使用稳定哈希裁决分。账本 key 不包含阵营、连接顺序或玩家编号大小。
- 当前锁定对象包括：
  - `TASK:{taskId}`：某个皇榜任务。
  - `RESOURCE:{targetNodeId}:{resourceType}`：某个站点上的某类资源库存。
  - `PROCESS:{targetNodeId}:{processType}`：公共处理点，例如登船、换运、交接。
  - `GATE:{targetNodeId}`：宫门验核对象。
  - `GUARD:{targetNodeId}`：设卡、攻坚公共对象。
  - `OBSTACLE:{targetNodeId}`：障碍清理对象。
  - `PASS:{targetNodeId}`：强制通行对象。
- 如果对象已被对手读条占用，后续抢同一对象的一方收到 `ACTION_REJECTED/OBJECT_BUSY`。
- `OBJECT_BUSY` 不计入非法动作，不增加 `illegalActionCount`，不扣 `penaltyScore`，也不消耗任务启动成本。
- 同 Tick 双方同时抢同一任务或资源时，可窗口化对象仍由窗口争夺优先处理，不会被读条锁提前拦截。
- 同 Tick 双方同时抢同一不可窗口化对象，或该对象未被窗口争夺接管时，服务端按三层公平账本选出一方启动读条；另一方收到 `ACTION_REJECTED/OBJECT_BUSY`。即使后续换成别的任务、设卡或处理点，历史先手较少的一方也会优先获得节奏补偿，避免镜像策略胜负长期跟随 `playerId`。
- 小分队同一到期帧争抢同一独占效果时也使用同一账本：`SQUAD:CLEAR_OBSTACLE:{nodeId}` 用于清障，`SQUAD:GUARD_DEFENSE_DELTA:{nodeId}` 用于增援 / 削弱。侦察是非独占信息动作，不写入账本。
- 任务窗口胜方保护期仍优先返回 `TASK_PROTECTED`，避免把已明确归属胜方的保护读条误解释为普通忙碌。

### 16.3 事件字段说明

`ACTION_REJECTED` 是服务端业务拒绝事件，字段含义如下：

| 英文字段 | 中文含义 |
| --- | --- |
| `type` | 事件类型，固定为 `ACTION_REJECTED`。 |
| `round` | 事件发生回合。 |
| `playerId` | 被拒绝动作的玩家 ID。 |
| `errorCode` | 拒绝原因；同对象读条占用时为 `OBJECT_BUSY`。 |
| `objectKey` | 被占用的公共对象标识，例如 `TASK:T_001` 或 `RESOURCE:S07:FAST_HORSE`。 |
| `ownerPlayerId` | 当前正在占用该对象读条，或本帧被对象级公平账本选为处理方的玩家 ID。 |
| `ownerProcessType` | 占用方当前读条类型，例如 `CLAIM_TASK`、`CLAIM_RESOURCE`、`SET_GUARD`、`CLEAR_OBSTACLE` 或 `VERIFY_GATE`。 |
| `targetNodeId` | 该对象所在站点 ID。 |
| `resourceType` | 资源类型；非资源对象为空。 |
| `taskId` | 皇榜任务 ID；非任务对象为空。 |

客户端收到 `OBJECT_BUSY` 后，应切换目标、等待错峰、改走窗口争夺时机或执行其他动作，不应继续在每个 Tick 重复提交同一对象动作。
