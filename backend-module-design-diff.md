# 一骑红尘：荔枝争运战服务端模块设计与实现差异

日期：2026-06-10

依据：

- 设计文档：`C:\Users\Administrator\Desktop\游戏\一骑红尘：荔枝争运战 游戏逻辑设计文档（定稿）.md`
- 当前服务端工程：`E:\Lychee-Arena-Server`
- 当前技术栈：Maven + Java 8 + Netty

本文用于后续服务端继续按定稿规则收敛。当前服务端已经覆盖大量核心规则，但实现形态仍偏单体 Keeper，且有少量规则口径、协议口径和兼容字段与定稿文档不一致。

## 1. 总体架构目标

服务端作为权威裁判，只负责比赛接入、状态维护、规则结算、状态下发、Replay 和结果输出。客户端和 Agent 只通过协议观察状态并提交动作，不参与权威结算。

推荐目标架构：

```text
Netty Gateway
  -> Protocol Codec
  -> Match Lifecycle
  -> Tick Orchestrator
  -> Rule Modules
  -> State Projector
  -> Replay / Result Output
```

当前实现中，上述多数职责已经存在，但 `Director` 和 `LycheeGameRoleKeeper` 承担了较多跨模块职责，后续应逐步拆分为更小的规则组件。

## 2. 模块设计

### 2.1 网络接入模块

目标职责：

- 监听 TCP 连接；
- 处理 5 位长度前缀；
- 按 UTF-8 字节长度处理粘包和半包；
- 将 JSON envelope 解析为业务消息；
- 输出 `error/start/inquire/over` 等服务端消息。

当前实现：

- `GameServer`
- `GameServerInitializer`
- `GameServerHandler`
- `MessageDecoder`
- `MessageUtils`

建议边界：

- 新增 ByteBuf 级 `LengthPrefixedJsonFrameDecoder`；
- 新增 ByteBuf 级 `LengthPrefixedJsonFrameEncoder`；
- `GameServerHandler` 只负责消息分发和异常转 error；
- `MessageUtils` 只保留 JSON envelope 工具，不再负责协议字节 framing。

### 2.2 协议 DTO 模块

目标职责：

- 定义入站消息：`registration/ready/action`；
- 定义出站消息：`start/inquire/over/error`；
- 明确动作字段只使用 `targetNodeId/taskId/contestId/resourceType/card/rushTactic`；
- 禁止旧网格坐标字段 `position/x/y`；
- 保证 `Replay round.players` 与 `inquire.msg_data.players` 尽量同构。

当前实现：

- 入站：`GameRegistration`、`GameReady`、`GameActions`、`RoleAction`
- 出站：`GameStartMessage`、`GameInquireMessage`、`GameOverMessage`、`GameErrorMessage`
- 查询：`GameInquire`、`PlayerInquire`、`ActionResult`
- 回放：`ReplayStart`、`ReplayRound`、`ReplayFinish`、`ReplayPlayer`

建议边界：

- `RoleAction` 保持定稿动作字段；
- `ActionType` 只保留定稿动作，兼容动作单独标记；
- `PlayerStateView` 可作为 `PlayerInquire` 与 `ReplayPlayer` 的共同投影模型；
- 通过 JSON Schema 测试锁定协议字段。

### 2.3 比赛生命周期模块

目标职责：

- 注册两名玩家；
- 分配红蓝阵营；
- 下发 start；
- 等待 ready；
- 每 Tick 收集 action；
- 超时补系统 WAIT；
- 调用权威规则结算；
- 下发 inquire；
- 判定 over 并输出结果。

当前实现：

- `Director`
- `GameContext`
- `GameRoundManager`
- `GameBattlefield`
- `GamePlayerMetadata`

建议边界：

- `Director` 只保留流程编排；
- Tick 级处理迁出为 `TickOrchestrator`；
- 超时、失联、退赛独立为 `TimeoutPolicy`；
- 投影逻辑从 `Director` 迁出为 `StateProjector`。

### 2.4 地图与静态配置模块

目标职责：

- 加载 Unity JSON 地图、Excel 地图或兼容 JSON；
- 校验节点、边、路线、资源、任务候选和天气区域；
- 输出 `GameStartMap`；
- 为规则结算提供节点、边、路线类型、处理站点和资源分布。

当前实现：

- `GameMapLoader`
- `GameStartMap`
- `GameMapNode`
- `GameMapEdge`
- `GenericGameMap`
- `map_config.xlsx`
- `ui_map_config_unity_full_coverage_v2.json`
- `lychee-rule-set.json`

建议边界：

- `MapRepository` 统一加载入口；
- `MapValidator` 独立校验；
- `RuleSetLoader` 只加载和校验规则参数；
- 地图中的 `processType/processRound/canWindow` 与规则配置的覆盖关系需要文档化。

### 2.5 运行时状态模块

目标职责：

- 保存比赛权威状态；
- 保存队伍状态、节点状态、任务、悬赏、窗口、小分队、天气和事件；
- 对规则模块提供统一读写接口。

当前实现：

- `LycheeMatchState`
- `LycheeTeamState`
- `LycheeNodeState`
- `LycheeTaskState`
- `LycheeBountyState`
- `LycheeContestState`
- `LycheeSquadOrder`
- `LycheeWeatherEvent`
- `LycheeRoundEvents`

建议边界：

- `MatchStateStore` 负责状态访问；
- 状态对象保持纯数据；
- 复杂计算从状态对象迁入规则模块或 projector；
- 回放事件作为规则副产物统一产生。

### 2.6 Tick 规则编排模块

定稿 Tick 结算顺序应作为服务端最高优先级约束：

1. 收集双方 action；
2. 校验动作；
3. 处理失联、退赛和系统 WAIT；
4. 处理上一个 Tick 到期的小分队战术；
5. 刷新任务、悬赏和 RUSH 状态；
6. 结算瞬发动作；
7. 推进移动和读条；
8. 生成并推进窗口争夺；
9. 结算窗口出牌成本；
10. 结算资源、任务、设卡、攻坚、宫门验核等读条完成；
11. 天气和鲜度损耗；
12. 好果转坏果；
13. 计分、事件、Replay 和下发状态。

当前实现：

- 主要集中在 `LycheeGameRoleKeeper.action()` 及其私有方法中；
- 已实现大量顺序约束测试，但模块边界尚未拆开。

建议拆分：

- `ActionNormalizer`
- `ActionValidator`
- `SquadRule`
- `TaskRule`
- `RushRule`
- `ResourceRule`
- `MovementRule`
- `ProcessRule`
- `GuardRule`
- `ContestRule`
- `FreshnessRule`
- `ScoreCalculator`
- `EventPublisher`

### 2.7 移动与运输模块

目标职责：

- 使用路线边 `edge.distance` 和路线类型计算移动耗时；
- 维护 `currentNodeId/nextNodeId/routeEdgeId/edgeProgressMs/edgeTotalMs/edgeProgressPermille`；
- 支持主动 WAIT 暂停、系统 WAIT 惯性滑行；
- 支持天气、马类资源和 RUSH_SPEED 对移动成本的影响；
- 到达终点后允许 DELIVER。

当前实现：

- `LycheeGameRoleKeeper.move`
- `advanceProcess`
- `applyFreshnessLoss`
- `PlayerInquire` 移动字段
- `ReplayPlayer` 移动字段

建议边界：

- 抽出 `MovementRule`；
- 将旧 `moveProgress/currentEdgeCost` 设为过渡字段；
- Replay 播放工具切到 `edgeProgressPermille` 后再删除旧字段。

### 2.8 资源与 Buff 模块

目标职责：

- 处理资源领取读条；
- 处理资源使用；
- ICE_BOX 在天气损耗前生效；
- 马类 Buff 覆盖刷新，不叠加；
- BOAT_RIGHT 仅作为水路换运资源标记，不提供窗口加成。

当前实现：

- `claimResource`
- `completeClaimResource`
- `useResource`
- `LycheeBuffState`
- `lychee-rule-set.json.resourceEffects`

建议边界：

- 抽出 `ResourceRule` 和 `BuffRule`；
- 明确资源效果枚举；
- 将 BOAT_RIGHT 与窗口加成逻辑解耦。

### 2.9 关隘、设卡、攻坚与强制通行模块

目标职责：

- SET_GUARD 设置节点防守；
- BREAK_GUARD 消耗好果/坏果攻坚；
- FORCED_PASS 支付时间税通过；
- 节点风化降低防守值；
- 触发破关悬赏；
- 安全区限制攻击类动作。

当前实现：

- `setGuard`
- `completeSetGuard`
- `breakGuard`
- `forcedPass`
- `weatherGuards`
- `triggerGuardHoldBounties`
- `claimBountyReward`

建议边界：

- 抽出 `GuardRule`；
- 悬赏奖励从资源奖励收敛为固定分值；
- 将安全区校验前置到 `ActionValidator`。

### 2.10 小分队模块

目标职责：

- 每队初始 8 人；
- 每 round 最多 1 个小分队动作；
- 按切比雪夫距离计算延迟；
- 提交时锁定延迟；
- 到达时重新校验；
- 固定落地顺序：REINFORCE、WEAKEN、CLEAR、SCOUT；
- RUSH 后禁止新小分队动作，已在途动作继续落地。

当前实现：

- `dispatchSquadActions`
- `resolveSquadOrders`
- `resolveSquadOrder`
- `LycheeSquadOrder`

建议边界：

- 抽出 `SquadRule`；
- 增加小分队状态投影，供客户端展示；
- 单独维护小分队事件 schema。

### 2.11 窗口争夺模块

目标职责：

- 同 Tick 争夺同一资源、任务、船班、验核、清障或通行权时生成窗口；
- 固定 3 拍；
- 处理 WINDOW_CARD 出牌；
- 结算卡牌克制；
- 平局按定稿统一无收益处理；
- 争夺期间冻结任务或资源自然过期；
- 胜方在保护期内获得一次完整读条机会。

当前实现：

- `detect*Contests`
- `resolveWindowCards`
- `finishContest`
- `applyExtremeTie`
- `LycheeContestState`

建议边界：

- 抽出 `ContestRule`；
- 移除多场景 extremeTie 分支；
- 将窗口保护期做成显式状态；
- 对 RESOURCE/TASK/DOCK/GATE/OBSTACLE/PASS 窗口建立统一测试矩阵。

### 2.12 皇榜任务、悬赏与 RUSH 模块

目标职责：

- 按配置刷新普通任务；
- 按公平规则选择任务目标；
- 完成任务给分；
- RUSH 触发时刷新 T09；
- 已 verified 或 delivered 的队伍追溯完成 T09；
- 终局急策每队限用。

当前实现：

- `refreshTasks`
- `claimTask`
- `completeTask`
- `updateRushPhase`
- `completeRushRetroTasks`
- `useRushTactic`
- `useBreakOrder`

建议边界：

- `TaskRule` 处理任务刷新、认领、过期、完成；
- `RushRule` 处理 RUSH 触发和急策；
- RUSH 追溯任务应绑定明确 taskTemplateId 或 taskId，减少 processType 匹配歧义。

### 2.13 状态投影、Replay 与审计模块

目标职责：

- `inquire` 下发实时可见状态；
- Replay start 包含完整 seed 和天气；
- Replay round 与 inquire 使用同一套玩家状态；
- Replay 不重新计算规则；
- debug replay 可包含完整审计信息；
- result 输出最终结算。

当前实现：

- `Director.inquire`
- `LycheeGameRoleKeeper.toReplayPlayers`
- `ReplayMachine`
- `BattleRecorder`

建议边界：

- 抽出 `StateProjector`；
- 抽出 `ReplayProjector`；
- `ReplayPlayer` 与 `PlayerInquire` 统一字段来源；
- result 输出对齐 over 帧结构。

## 3. 当前实现覆盖情况

| 领域 | 当前状态 | 说明 |
|---|---|---|
| 两客户端对战生命周期 | 已实现 | registration/start/ready/inquire/action/over 已存在 |
| 地图加载 | 已实现 | 支持 Unity JSON、xlsx 和旧 JSON |
| 主车队移动 | 已实现 | 已有毫秒进度字段，也保留旧兼容字段 |
| 鲜度与好果转坏果 | 已实现 | 有阈值与天气/Buff 影响测试 |
| 资源领取与使用 | 已实现 | ICE_BOX、马类覆盖、INTEL 等已覆盖 |
| 设卡、攻坚、强制通行 | 已实现 | 包含风化、悬赏、安全区约束 |
| 小分队 | 已实现 | 包含延迟、落地校验、同类冲突 |
| 窗口争夺 | 部分偏差 | 3 拍已实现，但平局与 BOAT_RIGHT 口径和定稿不一致 |
| 皇榜任务 | 部分偏差 | T05/T07 仍作为任务模板存在 |
| RUSH | 已实现 | 触发、急策、T09 追溯已有测试 |
| Replay | 部分偏差 | start/round/over 已有，但 players 未完全对齐 inquire |
| 协议 framing | 部分偏差 | 入站按 UTF-8 字节计算，出站仍 Unicode 转义并按字符串长度 |
| 模块化 | 待优化 | 规则主要集中在 `LycheeGameRoleKeeper` |

## 4. 与定稿设计文档的主要差异

### 4.1 高优先级规则差异

| 差异 | 定稿设计 | 当前实现 | 建议 |
|---|---|---|---|
| BOAT_RIGHT | 只作为水路换运资源标记，不提供窗口加成 | `resourceEffects.BOAT_RIGHT` 为 `DOCK_RIGHT`，提供码头窗口点数加成 | 移除 DOCK_RIGHT 加成逻辑和测试，保留 BOAT_RIGHT 作为任务/处理标记 |
| 窗口平局 | 所有窗口平局统一无收益，资源/任务/船班/验核/清障均不完成 | `window.extremeTie` 按类型做资源销毁、休整、通行权等分支 | 删除 `applyExtremeTie` 场景分支，统一 DRAW 结果 |
| 破关悬赏 | 只提供固定分值奖励，不再随机发资源 | `bounty.randomRewardPool` 和 `resourcePool` 仍存在，代码可发资源奖励 | 调整悬赏模型为 score-only，删除资源池 |
| 皇榜任务 T05/T07 | 文档说明 T05 合并到资源争夺，T07 合并到窗口 YAN_DIE | 规则配置仍保留 T05 `WIN_RESOURCE_WINDOW`、T07 `PERMIT_PROCESS` | 按定稿移除或改为事件型成就，不作为普通任务刷新 |

### 4.2 协议与可见性差异

| 差异 | 定稿设计 | 当前实现 | 建议 |
|---|---|---|---|
| 5 位长度前缀 | JSON body 使用 UTF-8 字节长度 | `MessageUtils.format` 先 Unicode 转义，再按字符串长度算前缀 | 出站改为 UTF-8 byte length；删除 `string2Unicode` |
| Netty 拆包 | 应在字节层处理粘包/半包 | pipeline 先使用 `StringDecoder/StringEncoder` | 改为 ByteBuf decoder/encoder |
| Replay players | round.players 必须与 inquire.players 对齐 | `ReplayPlayer` 缺少 resources/buffs/currentProcess/squad/guardActionPoint 等字段，仍有 totalGold/progress 等旧字段 | 建立共同 `PlayerStateView` |
| Replay round 字段 | 与 inquire 对齐，事件字段统一 | 当前 Replay 使用 `messages`，inquire 使用 `events` | 增加 `events` 或统一命名，保留兼容别名过渡 |
| rulesVersion | 应标识定稿规则版本 | `GameConfig/GameStart` 默认 4.1，`ReplayStart` 默认 3.9 | 统一配置版本到定稿版本 |
| 旧动作兼容 | 附录动作空间不包含 `dock` | `ActionType.dock` 仍保留，规则配置也引用 | 迁移为 `PROCESS + processType=BOARD` |

### 4.3 架构与维护差异

| 差异 | 影响 | 建议 |
|---|---|---|
| `LycheeGameRoleKeeper` 过大 | 移动、资源、任务、窗口、小分队、计分耦合，后续改规则风险高 | 按规则模块拆分，先抽纯函数和 projector |
| `Director` 同时负责生命周期和投影 | inquire/replay 投影分散，字段对齐成本高 | 抽 `StateProjector` 和 `ReplayProjector` |
| 规则配置和地图配置存在兼容字段 | 定稿口径容易被旧字段带偏 | 建立配置 schema 和验收测试 |
| Replay 工具仍使用 `moveProgress` | 阻碍删除旧移动字段 | 前端/工具切到 `edgeProgressPermille` |
| 旧消息配置类仍存在 | `ReplayMessage/MessageType/MessageConfig` 偏旧英雄/城市语义 | 若无运行依赖，后续清理 |

## 5. 推荐后续实施顺序

### P0：先收敛规则口径

1. 移除 BOAT_RIGHT 窗口加成；
2. 移除窗口 extremeTie 场景化分支；
3. 悬赏改为固定分值，不再发资源；
4. 清理 T05/T07 普通任务模板；
5. 补充对应回归测试。

### P1：收敛协议和 Replay

1. 出站协议改为 UTF-8 byte length；
2. Netty 改 ByteBuf framing；
3. 建立 Replay JSON Schema；
4. `ReplayPlayer` 与 `PlayerInquire` 共用投影；
5. `messages/events` 命名做兼容过渡。

### P2：拆分规则模块

1. 从 `LycheeGameRoleKeeper` 抽 `MovementRule`；
2. 抽 `ResourceRule` 和 `BuffRule`；
3. 抽 `ContestRule`；
4. 抽 `SquadRule`；
5. 抽 `TaskRule/RushRule`；
6. 抽 `ScoreCalculator`；
7. 每次拆分保持行为不变，并用现有 128 个测试兜底。

### P3：兼容字段清理

1. `dock` 迁移到 `PROCESS`；
2. 删除 `moveProgress/currentEdgeCost` 等旧移动字段；
3. 清理旧 `Position/GameRoleType/ReplayMessage` 等遗留模型；
4. 整理已有 `backend-design.md` 编码问题，决定是否迁移到本文件。

## 6. 验收建议

后续每个改造批次至少满足：

- `mvn -pl server test` 通过；
- 新增或更新对应规则测试；
- Replay start/round/over schema 校验通过；
- 两个客户端可以完成一局真实对战；
- 正式实时协议不暴露 seed、完整天气未来序列、debug replay；
- 运行时协议和 Replay 不输出旧 `players[].position/players[].objs/action.x/action.y`。

