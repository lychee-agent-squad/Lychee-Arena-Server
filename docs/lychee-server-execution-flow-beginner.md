# 荔枝竞技服务端执行流程图和设计图

面向小白版。本文按“客户端发包 -> 服务端收包 -> 回合统一结算 -> 回推快照 -> 下一回合继续”的顺序讲清楚当前服务端是怎么跑一场对战的。

本文基于当前代码状态整理，重点覆盖：

- 服务端每一局、每一回合的执行顺序。
- Java 同步锁和游戏规则里的逻辑锁。
- 对象锁、窗口争夺、读条、移动边、强制通行、小分队等细节。
- L5 客户端如何接收快照、做决策、提交动作。
- 常见对战场景怎么在代码里一步步落地。

## 0. 先建立几个概念

### Tick 和 Round

代码里更多使用 `round`，业务上可以理解成一个 Tick。

- 第 1 回合：服务端下发第 1 次 `inquire`，客户端回 `action`。
- 每回合有固定等待窗口，当前默认不是双方提前提交就立刻结算，而是等 `roundMaxTimeout` 到期。
- 超时后，没提交的玩家会被服务端补一个 `WAIT`。
- 然后服务端统一结算本回合，再下发下一回合 `inquire`。

### 主动作和补充动作

客户端一个回合只能提交一次 `action` 包。包里有一个 `actions[]` 数组。

常见结构：

```json
{
  "matchId": "match_xxx",
  "playerId": 1002,
  "round": 175,
  "actions": [
    {"action": "WAIT"},
    {"action": "WINDOW_CARD", "contestId": "C_174_001", "card": "XIAN_GONG"}
  ]
}
```

服务端会把它理解成：

- 第一个普通主动作：本回合主车队要做什么。
- 补充动作：窗口牌、小分队等可以和主动作放在同一个包里。

注意：客户端同一回合重复发第二个 `action` 包会被 `DUPLICATE_ACTION` 拒绝。

## 1. 代码入口索引

| 作用 | 代码位置 | 关键点 |
|---|---|---|
| 比赛总控 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\server\Director.java` | 注册、开始、ready、收 action、超时推进、下发 inquire/over |
| 回合动作缓存 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\Game\GameRoundManager.java` | 保存每回合每玩家动作、记录回合开始时间 |
| 荔枝规则核心 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\Game\LycheeGameRoleKeeper.java` | 每回合真正结算规则 |
| 对象锁 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\Game\LycheeObjectProcessLockService.java` | 同对象读条、同帧抢占、公平裁决 |
| 窗口争夺 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\Game\LycheeWindowContestService.java` | RESOURCE/TASK/OBSTACLE/GATE/DOCK/PASS 窗口 |
| 设卡/破卡/强制通行/验核 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\Game\LycheeGuardService.java` | SET_GUARD、BREAK_GUARD、FORCED_PASS、VERIFY_GATE |
| 公平顺序 | `E:\Lychee-Arena-Server\server\src\main\java\com\huawei\game\Game\FairResolveOrderPolicy.java` | seed + round + phase + objectKey，防固定阵营先手 |
| 规则配置 | `E:\Lychee-Arena-Server\server\src\main\resources\lychee-rule-set.json` | 路线耗时、窗口牌、小分队、残留税、RUSH 等配置 |
| L5 客户端入口 | `E:\Lychee-Demo\Lychee-Arena-L5-Client\src\main\java\com\huawei\game\client\l5\LycheeNettyClient.java` | 收 start/inquire/over/error，发送 ready/action |
| L5 客户端策略 | `E:\Lychee-Demo\Lychee-Arena-L5-Client\src\main\java\com\huawei\game\client\l5\strategy\L5Strategy.java` | 根据快照决定本回合动作 |
| L5 动作构造 | `E:\Lychee-Demo\Lychee-Arena-L5-Client\src\main\java\com\huawei\game\client\l5\model\ActionCommand.java` | 生成 `GameActions` JSON |

### 关键代码行索引

行号会随代码改动而变化，但当前版本可以按下面的位置快速定位。

| 流程 | 文件 | 当前大概行号 |
|---|---|---:|
| 开始比赛、加载地图、下发 start | `Director.java` | 273-299 |
| 收 ready 并下发第 1 回合 inquire | `Director.java` | 407-441 |
| 收 action 包并缓存 | `Director.java` | 444-475 |
| 校验 matchId、round、重复提交 | `Director.java` | 491-503 |
| 回合定时器和超时推进 | `Director.java` | 568-584 |
| 缺失动作补 WAIT | `Director.java` | 588-607 |
| 统一执行一回合 directPlay | `Director.java` | 612-667 |
| 生成 inquire 快照 | `Director.java` | 932-956 |
| 生成玩家快照字段 | `Director.java` | 1587-1665 |
| 回合动作存储 | `GameRoundManager.java` | 22-100 |
| 每回合规则总顺序 | `LycheeGameRoleKeeper.java` | 146-206 |
| 普通主动作选择 | `LycheeGameRoleKeeper.java` | 2237-2250 |
| 普通主动作分发 | `LycheeGameRoleKeeper.java` | 375-467 |
| 移动 MOVE 处理 | `LycheeGameRoleKeeper.java` | 568-669 |
| 强通总回合、启动、排队 | `LycheeGameRoleKeeper.java` | 710-737 |
| 强通阻挡快照锁定 | `LycheeGameRoleKeeper.java` | 759-805 |
| 强通读条重算 | `LycheeGameRoleKeeper.java` | 2256-2324 |
| 读条推进和完成回调 | `LycheeGameRoleKeeper.java` | 2033-2104 |
| startProcess 立刻推进 | `LycheeGameRoleKeeper.java` | 2327-2339 |
| queueProcess 只排队 | `LycheeGameRoleKeeper.java` | 2341-2361 |
| 小分队派发 | `LycheeGameRoleKeeper.java` | 1526-1595 |
| 小分队到期结算和排序 | `LycheeGameRoleKeeper.java` | 1639-1745 |
| 探路标记新增、过期、应用、消耗 | `LycheeGameRoleKeeper.java` | 1892-2025 |
| 对象锁刷新和同帧预裁决 | `LycheeObjectProcessLockService.java` | 40-97 |
| 对象锁候选生成 | `LycheeObjectProcessLockService.java` | 149-182 |
| 强制通行对象 key | `LycheeObjectProcessLockService.java` | 504-518 |
| 窗口牌揭示和三拍推进 | `LycheeWindowContestService.java` | 430-470 |
| 窗口结束后胜负效果 | `LycheeWindowContestService.java` | 501-651 |
| 窗口创建基础字段 | `LycheeWindowContestService.java` | 867-879 |
| 窗口出牌消耗和克制 | `LycheeWindowContestService.java` | 1196-1340 |
| 设卡 SET_GUARD | `LycheeGuardService.java` | 53-88 |
| 设卡合法性预检 | `LycheeGuardService.java` | 91-110 |
| 破卡 BREAK_GUARD | `LycheeGuardService.java` | 121-180 |
| 强制通行 FORCED_PASS | `LycheeGuardService.java` | 183-214 |
| 宫门验核 VERIFY_GATE | `LycheeGuardService.java` | 302-329 |
| 客户端收 start/inquire/over/error | `LycheeNettyClient.java` | 120-172 |
| 客户端帧协议 | `ArenaProtocol.java` | 15-40 |
| L5 策略总入口 | `L5Strategy.java` | 36-61 |
| 客户端动作包生成 | `ActionCommand.java` | 160-192 |

## 2. 一场比赛的总流程图

```mermaid
sequenceDiagram
    participant C1 as 红方客户端
    participant C2 as 蓝方客户端
    participant D as Director
    participant R as GameRoundManager
    participant K as LycheeGameRoleKeeper

    C1->>D: registration
    C2->>D: registration
    D->>D: startMatch()
    D->>C1: start
    D->>C2: start
    C1->>D: ready(matchId, round=1)
    C2->>D: ready(matchId, round=1)
    D->>R: recordTimeStamp(1)
    D->>C1: inquire(round=1)
    D->>C2: inquire(round=1)

    loop 每一个 round
        C1->>D: action(round=N)
        C2->>D: action(round=N)
        D->>R: appendActions()
        D->>D: 等 roundMaxTimeout 到期
        D->>R: 给缺失玩家补 WAIT
        D->>K: beforeAction()
        D->>K: action()
        D->>K: afterAction()
        D->>D: replayRound() + 审计日志
        alt 比赛结束
            D->>C1: over
            D->>C2: over
        else 继续
            D->>R: nextRound()
            D->>R: recordTimeStamp(N+1)
            D->>C1: inquire(round=N+1)
            D->>C2: inquire(round=N+1)
        end
    end
```

对应代码：

- `Director.startMatch()`：加载地图、初始化 Keeper、下发 `start`。
- `Director.playerReady()`：收齐 ready 后进入 RUNNING，并下发第 1 回合 `inquire`。
- `Director.playerAction()`：校验 action 包并存入 `GameRoundManager`。
- `Director.initTaskTimer()`：定时检查是否到回合超时。
- `Director.directPlay()`：统一执行 `beforeAction/action/afterAction`，写 replay，并下发下一回合。

## 3. 服务端每回合最核心的执行顺序

核心方法是 `LycheeGameRoleKeeper.action()`。

```mermaid
flowchart TD
    A["开始结算 round=N"] --> B["读取本回合 actionMap"]
    B --> C["天气和 buff Tick"]
    C --> D["清理过期探路标记"]
    D --> E["设卡天气损耗和悬赏检查"]
    E --> F["判断是否进入 RUSH"]
    F --> G["任务过期检查"]
    G --> H["结算到期小分队订单"]
    H --> I["结算已经存在的窗口牌"]
    I --> J["派发本回合新小分队"]
    J --> K["创建本回合新窗口"]
    K --> L["刷新正在读条的对象锁快照"]
    L --> M["同帧同对象预裁决"]
    M --> N["按公平顺序执行普通主动作"]
    N --> O["每个玩家结算鲜度损耗"]
    O --> P["刷新任务"]
    P --> Q["本回合结束"]
```

更细的代码顺序：

1. `weatherFreshnessService.tickBuffs()`：处理 buff 剩余时间。
2. `pruneExpiredScoutMarkers()`：清理过期探路标记。
3. `preWeatherGuardDefenseSnapshot()` 和 `weatherGuards()`：设卡受天气/风化影响。
4. `updateRushPhase()`：判断是否进入终局急策 `RUSH`。
5. `taskService.expireTasks()`：任务自然过期。
6. `bountyService.expireInvalidBounties()` 和 `triggerGuardHoldBounties()`：悬赏刷新。
7. `resolveSquadOrders()`：先结算之前派出去、现在到达的小分队。
8. `windowContestService.resolveWindowCards()`：结算已经存在的窗口争夺。
9. `dispatchSquadActions()`：把本回合新派的小分队变成未来订单。
10. `createResourceContests()`。
11. `createTaskContests()`。
12. `createObstacleContests()`。
13. `createGateContests()`。
14. `createDockContests()`。
15. `createPassContests()`。
16. `objectProcessLockService.refreshRoundLocks()`。
17. `objectProcessLockService.rejectSameRoundObjectConflicts()`。
18. 按 `mainActionResolveOrder()` 执行双方普通主动作。
19. `weatherFreshnessService.applyFreshnessLoss()`：每个玩家按状态扣鲜度。
20. `taskService.refreshTasks()`：按配置刷新/补充任务。

## 4. 为什么服务端不是“谁先发包谁先执行”

服务端收包和服务端结算是两件事。

客户端发来的包先存在 `GameRoundManager`：

- key 是 `round`。
- value 是 `playerId -> GameActions`。

真正结算要等回合超时，然后服务端统一看本回合双方动作。

普通主动作执行顺序由 `FairResolveOrderPolicy` 生成，不是按红方、蓝方、playerId 或连接先后固定处理。

公平顺序使用这些因素：

- `GameConfig.seed`
- `ResolvePhase`
- `round`
- `objectKey`
- 玩家 ID 集合

真实冲突时还会记录三层公平账本：

- 全局账本：同一批玩家谁经常赢。
- 阶段账本：比如对象锁阶段谁经常赢。
- 对象账本：比如同一个 `TASK:T_003` 或 `RESOURCE:S09:FAST_HORSE` 谁经常赢。

所以镜像策略中，服务端尽量避免长期固定红方或蓝方先处理。

## 5. 所有“锁”的总览

这里的“锁”分两类。

第一类是真正的 Java 同步锁，防止多线程同时修改状态。

第二类是游戏规则里的逻辑锁，表示某个玩家正在占用某个对象、读条、窗口或边。

| 锁类型 | 是 Java 锁吗 | 代码位置 | 作用 |
|---|---:|---|---|
| `Director.synchronized` | 是 | `Director.registerPlayer/playerReady/playerAction/breakDown/gameOver` | 防止多个网络线程同时改比赛状态 |
| 回合动作包校验 | 否 | `Director.validateActionPackage()` | 同一玩家同一回合只能提交一次 action 包 |
| 移动边锁 | 否 | `LycheeTeamState.routeEdgeId/nextNodeId` | 玩家在路线上时，禁止大部分节点动作 |
| 主读条锁 | 否 | `currentProcessType/processRemainingRound` | 一个队伍同一时间只能有一个主读条 |
| 对象读条锁 | 否 | `LycheeObjectProcessLockService` | 同一个任务、资源、障碍、宫门等公共对象不能被多人同时普通读条 |
| 窗口争夺锁 | 否 | `LycheeContestState` | 双方争同一对象时，先进入三拍窗口，期间普通动作跳过 |
| 冻结好果锁 | 否 | `frozenGoodFruit` | 清障、设卡等读条期间把成本冻结，完成时再扣 |
| 强制通行阻挡快照 | 否 | `forcedPassLocked...` 字段 | 强通开始时锁定当时的设卡/障碍税，后续可重算 |
| 窗口平局冷却 | 否 | `windowDrawSuppressUntilRound` | 同对象反复平局后暂时拒绝再次开窗口 |
| 小分队公平对象 key | 否 | `squadFairObjectKey()` | 同类型同对象小分队按配置顺序和公平名次结算 |
| Replay 写入同步 | 是 | `ReplayMachine.synchronized` | 防止回放帧写入交叉 |

## 6. Java 同步入口

`Director` 的外部入口方法用了 `synchronized`。

```mermaid
flowchart TD
    A["Netty 网络线程收到消息"] --> B{"消息类型"}
    B -->|registration| C["Director.registerPlayer() synchronized"]
    B -->|ready| D["Director.playerReady() synchronized"]
    B -->|action| E["Director.playerAction() synchronized"]
    B -->|断线| F["Director.breakDown() synchronized"]
    C --> G["串行修改 GameContext"]
    D --> G
    E --> G
    F --> G
```

这类锁解决的是多线程问题。比如红蓝客户端几乎同时发 action，Netty 可能用不同线程进入服务端。`synchronized` 保证同一时刻只有一个线程在改 `Director` 里的比赛状态。

但注意：这个锁不决定游戏胜负先后，它只保证内存安全。游戏胜负先后由后面的公平裁决和规则流程决定。

## 7. 回合动作包如何进入服务端

```mermaid
flowchart TD
    A["客户端发送 action"] --> B["Director.playerAction()"]
    B --> C["clearGameActions()"]
    C --> D{"validateActionPackage()"}
    D -->|matchId 错| E["error: MATCH_ID_MISMATCH"]
    D -->|round 不是当前回合| F["error: ACTION_TOO_LATE"]
    D -->|本回合已提交过| G["error: DUPLICATE_ACTION"]
    D -->|通过| H["GameRoundManager.appendActions()"]
    H --> I["缓存到 playerGameActions[round][playerId]"]
    I --> J["等待回合超时统一结算"]
```

校验重点：

- `matchId` 必须匹配当前比赛。
- `round` 必须等于服务端当前 round。
- 同一个玩家当前 round 不能已经有动作包。

`GameRoundManager.appendActionsToRound()` 底层支持追加同玩家动作列表，但正常网络入口已经用 `DUPLICATE_ACTION` 拦住重复提交。所以客户端要把主动作、窗口牌、小分队一次性塞进同一个 `actions[]`。

## 8. 服务端下发给客户端的快照内容

`Director.inquire()` 负责生成每回合客户端看到的状态。

关键字段：

- `matchId`：比赛 ID。
- `rulesVersion`：规则版本。
- `round`：当前回合。
- `tick`：通常是 `round - 1`。
- `phase`：`NORMAL` 或 `RUSH` 等阶段。
- `players`：双方状态。
- `nodes`：节点状态，包括资源、障碍、设卡、可见性等。
- `edges`：地图边。
- `weather`：当前天气和预告。
- `tasks`：任务列表。
- `bounties`：悬赏。
- `contests`：窗口争夺和窗口平局冷却视图。
- `events`：上一回合产生的事件。
- `actionResults`：动作结果。
- `scorePreview`：当前分数预览。
- `debug`：调试信息。

`players` 中每个玩家会带：

- 位置：`currentNodeId`、`nextNodeId`、`routeEdgeId`、`routeType`。
- 移动进度：`moveProgress`、`edgeProgressPermille`、`edgeProgressMs`、`edgeTotalMs`。
- 鲜度和果子：`freshness`、`goodFruit`、`badFruit`。
- 状态：`state`、`verified`、`delivered`、`retired`。
- 当前读条：`currentProcess`。
- 冻结成本：`frozenGoodFruit`。
- 小分队：`squadAvailable`、`squadInFlight`。
- 资源、buff、分数明细。

## 9. 主动作分发流程

主动作由 `mainAction()` 挑出来。它会过滤掉 `WINDOW_CARD`，并检查本回合是否有多个普通主动作。

```mermaid
flowchart TD
    A["玩家 action 包"] --> B["过滤出 MAIN_ACTIONS"]
    B --> C{"主动作数量"}
    C -->|0| D["本回合无主动作，按 WAIT/空动作处理"]
    C -->|1| E["执行这个主动作"]
    C -->|大于 1| F["INVALID_ACTION_CONFLICT"]
    F --> G["本回合主动作降级 WAIT"]
```

`executeAction()` 的核心分发顺序：

```mermaid
flowchart TD
    A["executeAction()"] --> B{"当前有读条剩余?"}
    B -->|是| C["advanceProcess()"]
    C --> Z["本回合主动作结束"]
    B -->|否| D{"正在路线上移动?"}
    D -->|是且动作不允许移动中执行| E["ACTION_REJECTED MOVING_ACTION_FORBIDDEN"]
    D -->|否或允许| F{"对象是否忙?"}
    F -->|忙| G["ACTION_REJECTED OBJECT_BUSY"]
    F -->|不忙| H{"安全区是否禁止?"}
    H -->|禁止| I["ACTION_REJECTED SAFE_ZONE_FORBIDDEN"]
    H -->|允许| J{"动作类型"}
    J -->|DELIVER| K["deliver()"]
    J -->|VERIFY_GATE| L["guardService.verifyGate()"]
    J -->|CLAIM_RESOURCE| M["claimResource()"]
    J -->|USE_RESOURCE| N["useResource()，可能同帧继续移动"]
    J -->|CLAIM_TASK| O["taskService.claimTask()"]
    J -->|CLEAR| P["clearObstacle()"]
    J -->|PROCESS/DOCK/dock| Q["processNode()"]
    J -->|SET_GUARD| R["guardService.setGuard()"]
    J -->|BREAK_GUARD| S["guardService.breakGuard()"]
    J -->|FORCED_PASS| T["guardService.forcedPass()"]
    J -->|RUSH_SPEED/RUSH_PROTECT| U["useRushTactic()，疾行可同帧继续移动"]
    J -->|BREAK_ORDER| V["useBreakOrder()"]
    J -->|MOVE| W["move()"]
    J -->|WAIT/其他| X["WAIT"]
```

## 10. 移动边锁

玩家从一个节点走向另一个节点时，不是瞬移。服务端会把玩家放在一条边上：

- `currentNodeId`：出发节点，直到到达前仍保持原节点。
- `nextNodeId`：目标节点。
- `routeEdgeId`：当前边 ID。
- `edgeProgressMs`：已经走了多少毫秒进度。
- `edgeTotalMs`：总共需要多少毫秒进度。

只要 `routeEdgeId` 不为空，就说明玩家正在路线上。

此时只有少数动作允许：

- `WAIT`
- `MOVE`，一般用于继续向 `nextNodeId` 推进
- `RUSH_SPEED`
- 使用移动类资源，比如快马、短程马

其他节点动作会被拒绝：

- `DELIVER`
- `CLAIM_RESOURCE`
- `CLAIM_TASK`
- `CLEAR`
- `PROCESS`
- `SET_GUARD`
- `BREAK_GUARD`
- `FORCED_PASS`

这就是“移动边锁”：玩家还没落地，就不能当作已经在节点上做节点动作。

移动流程：

```mermaid
flowchart TD
    A["MOVE targetNodeId"] --> B{"目标是否为空"}
    B -->|空| C["INVALID_ACTION MOVE_MISSING_TARGET"]
    B -->|不空| D{"当前节点是否必须先处理"}
    D -->|必须处理| E["拒绝移动"]
    D -->|不用| F{"边是否存在"}
    F -->|不存在| G["INVALID_ACTION MOVE_EDGE_NOT_FOUND"]
    F -->|存在| H{"进宫门是否需要验核"}
    H -->|需要| I["ACTION_REJECTED VERIFY_REQUIRED"]
    H -->|不需要| J{"目标是否有障碍或敌方设卡"}
    J -->|有且无强通准备| K["拒绝进入"]
    J -->|无或已有强通准备| L["初始化或继续边进度"]
    L --> M["MOVE_PROGRESS 事件"]
    M --> N{"进度 >= 总进度"}
    N -->|否| O["保持 MOVING"]
    N -->|是| P["currentNodeId=目标，清空 routeEdgeId"]
    P --> Q["NODE_ENTER 事件"]
```

## 11. 主读条锁

主读条指的是一个队伍正在处理某件需要多回合完成的事情。

典型读条：

- `CLAIM_RESOURCE`
- `CLAIM_TASK`
- `CLEAR_OBSTACLE`
- `SET_GUARD`
- `VERIFY_GATE`
- `FORCED_PASS`
- `RESTING`
- 配置化站点处理，比如 `BOARD`、`WATER_TRANSFER`、`TRANSFER`

状态字段：

- `currentProcessType`
- `processTargetNodeId`
- `processRemainingRound`
- `processTotalRound`
- `processStartedRound`
- `processResourceType`
- `processTaskId`
- `processDefense`

### startProcess 和 queueProcess 的区别

`startProcess()`：启动读条并在当前帧立刻推进一次。

```mermaid
flowchart TD
    A["startProcess(totalRound=6, round=414)"] --> B["写入 currentProcessType"]
    B --> C["processRemainingRound=6"]
    C --> D["processStartedRound=414"]
    D --> E["立刻 advanceProcess()"]
    E --> F["remainingRound 变成 5"]
```

`queueProcess()`：只把读条写入状态，不立刻推进。

```mermaid
flowchart TD
    A["窗口胜出后 queueProcess(totalRound=6, round=176)"] --> B["写入 currentProcessType"]
    B --> C["processRemainingRound=6"]
    C --> D["processStartedRound=176"]
    D --> E["本回合不减进度"]
    E --> F["下一回合 executeAction() 开始 advanceProcess()"]
```

为什么要分开：

- 普通动作本回合发起，本回合就消耗一帧处理。
- 窗口胜出已经在本回合完成了一段窗口逻辑，如果又立刻推进读条，会多吃一帧优势。

### 读条完成回调

`advanceProcess()` 每回合做这些事：

1. 如果是 `FORCED_PASS`，先重新计算强通税和总回合。
2. 设置玩家状态：`VERIFYING`、`FORCED_PASSING`、`RESTING` 或 `PROCESSING`。
3. `processRemainingRound -= 1`。
4. 发送 `PROCESS_PROGRESS`。
5. 如果剩余回合归零，按类型触发完成逻辑：
   - `VERIFY_GATE`：`verified=true`，发 `VERIFY_GATE_COMPLETE`。
   - `CLAIM_RESOURCE`：扣节点库存，加玩家资源。
   - `SET_GUARD`：完成设卡。
   - `CLAIM_TASK`：完成任务。
   - `CLEAR_OBSTACLE`：清障，并记录残留税。
   - `FORCED_PASS`：直接落到目标节点，发 `FORCED_PASS_END` 和 `NODE_ENTER`。
   - `RESTING`：回到 `IDLE`。
   - 其他处理点：写入 `processedNodeIds`，发 `PROCESS_COMPLETE`。
6. 清空冻结成本、读条字段、强通段字段、探路锁定字段。

## 12. 对象读条锁

对象读条锁解决的是“同一个公共对象不能被两个人普通读条同时占用”。

比如：

- 双方同时领取同一个资源。
- 双方同时抢同一个任务。
- 一方正在验核宫门，另一方也来验核同一个宫门。
- 一方正在清同一个障碍。
- 一方正在设同一个节点的卡。

### 对象锁 key

| 对象 | key 例子 |
---|---|
| 任务 | `TASK:T_003` |
| 资源 | `RESOURCE:S09:FAST_HORSE` |
| 宫门验核 | `GATE:S14` |
| 普通处理点 | `PROCESS:S04:BOARD` |
| 障碍 | `OBSTACLE:S08` |
| 设卡/破卡 | `GUARD:S10` |
| 敌方设卡强通 | `PASS:S10:RED` |
| 障碍强通 | `PASS:S08:OBSTACLE:BLUE` |

### 对象锁结算流程

```mermaid
flowchart TD
    A["窗口创建结束"] --> B["refreshRoundLocks()"]
    B --> C["扫描双方当前读条"]
    C --> D["得到已占用对象锁快照"]
    D --> E["rejectSameRoundObjectConflicts()"]
    E --> F["扫描本回合双方第一主动作"]
    F --> G{"是否同对象多方争用"}
    G -->|否| H["进入普通主动作执行"]
    G -->|是| I["winnerClaim() 使用公平账本选一方"]
    I --> J["胜方保留动作"]
    I --> K["败方 ACTION_REJECTED OBJECT_BUSY"]
    J --> L["普通主动作阶段继续"]
    K --> L
```

注意两个拦截时机：

1. 同帧预筛：双方同一回合同时要启动同一个对象。
2. 主动作前检查：某对象已经被别人的读条占用。

对象锁不是窗口。可窗口化的争夺优先进入窗口，比如资源、任务、障碍、宫门、码头、PASS 等。对象锁主要兜底“不可窗口化”或“没有被窗口接管”的公共对象。

## 13. 窗口争夺锁

窗口争夺是双方对同一对象发生争夺时创建的三拍小游戏。

当前窗口类型：

- `RESOURCE`
- `TASK`
- `OBSTACLE`
- `GATE`
- `DOCK`
- `PASS`

窗口状态类是 `LycheeContestState`。

重要字段：

- `contestId`：例如 `C_174_001`。
- `contestType`
- `targetNodeId`
- `resourceType`
- `taskId`
- `redPlayerId`
- `bluePlayerId`
- `initiatorPlayerId`
- `roundIndex`：第几拍，默认 1。
- `totalRounds`：总拍数，配置为 3。
- `deadlineRound`：下一次揭牌回合，创建时是 `round + 1`。
- `redPoint/bluePoint`
- `redCostCount/blueCostCount`
- `winnerTeamId`
- `resolved`

### 窗口生命周期

```mermaid
flowchart TD
    A["双方同回合争同对象"] --> B["createXxxContests()"]
    B --> C["创建 LycheeContestState"]
    C --> D["deadlineRound = 当前 round + 1"]
    D --> E["本回合双方不再执行普通主动作"]
    E --> F["下个 deadline round 收 WINDOW_CARD"]
    F --> G["consumeWindowCard()"]
    G --> H["cardWinner()"]
    H --> I["WINDOW_CARD_REVEAL"]
    I --> J{"roundIndex >= totalRounds"}
    J -->|否| K["roundIndex + 1, deadlineRound + 1"]
    K --> F
    J -->|是| L["finishContest()"]
    L --> M["按窗口类型发放胜方效果或平局效果"]
    M --> N["WINDOW_CONTEST_END"]
```

### 出牌规则

每个窗口揭牌回合：

- 没有提交 `WINDOW_CARD`：当 `ABSTAIN`。
- 同一个窗口提交多张牌：`INVALID_ACTION_CONFLICT`，当 `ABSTAIN`。
- 未知牌：`INVALID_ACTION_TYPE`，当 `ABSTAIN`。
- 成本不够：`ACTION_REJECTED RESOURCE_NOT_ENOUGH`，当 `ABSTAIN`。
- 双方同牌：`DRAW`。
- 一方弃权：另一方赢本拍。
- 双方都有效出牌：按配置 `window.beats` 判胜。

当前配置：

```json
{
  "YAN_DIE": ["QIANG_XING"],
  "QIANG_XING": ["XIAN_GONG"],
  "BING_ZHENG": ["YAN_DIE", "QIANG_XING"],
  "XIAN_GONG": ["YAN_DIE", "BING_ZHENG"]
}
```

牌成本：

| 牌 | 成本 |
---|---|
| `ABSTAIN` | 0 |
| `BING_ZHENG` | 1 点 `guardActionPoint` |
| `QIANG_XING` | 快马或短程马，已有疾行/马 buff 时可免费 |
| `YAN_DIE` | `PASS_TOKEN` 或 `OFFICIAL_PERMIT` 或 `WINDOW_COST` 资源 |
| `XIAN_GONG` | 鲜度至少 80，且有 1 个非冻结好果 |

### 窗口结束后的效果

| 窗口类型 | 胜方效果 |
---|---|
| `RESOURCE` | 胜方排入资源领取读条 |
| `TASK` | 胜方消耗任务启动成本并排入任务读条 |
| `OBSTACLE` | 胜方排入清障或任务读条 |
| `GATE` | 胜方排入 `VERIFY_GATE` 读条 |
| `DOCK` | 胜方排入对应站点处理读条 |
| `PASS` | 攻方赢则排入强通读条，守方赢则攻方休整 |
| `DRAW` | 双方休整，可能触发同对象平局冷却 |

窗口结束后，大多数业务不是立即完成，而是进入 `queueProcess()`，从下一 Tick 开始推进读条。

## 14. 窗口平局冷却

平局冷却解决的是镜像策略反复开同一个窗口，导致长时间无推进。

流程：

```mermaid
flowchart TD
    A["窗口三拍结束"] --> B{"红蓝点数相同?"}
    B -->|否| C["胜方获得后续读条/效果"]
    B -->|是| D["winnerTeamId=DRAW"]
    D --> E["双方进入 RESTING"]
    E --> F["registerDrawRepeatSuppression()"]
    F --> G["同对象重复平局达到阈值"]
    G --> H["写 windowDrawSuppressUntilRound"]
    H --> I["之后再抢同对象会被 WINDOW_DRAW_RETRY_LIMIT 拒绝"]
```

客户端在 `contests` 里能看到 `status=SUPPRESSED` 的伪窗口视图，用来知道该对象暂时不适合继续争。

## 15. 设卡、破卡、强制通行

### SET_GUARD

设卡流程：

```mermaid
flowchart TD
    A["SET_GUARD targetNodeId"] --> B{"target 是否为当前节点"}
    B -->|否| C["NOT_AT_TARGET_NODE"]
    B -->|是| D{"节点存在?"}
    D -->|否| E["TARGET_NOT_FOUND"]
    D -->|是| F{"已有有效设卡?"}
    F -->|是| G["OBJECT_BUSY GUARD:node"]
    F -->|否| H{"extraGoodFruit 是否 0..2"}
    H -->|否| I["PARAM_OUT_OF_RANGE"]
    H -->|是| J{"好果是否够成本"}
    J -->|否| K["RESOURCE_NOT_ENOUGH"]
    J -->|是| L["冻结好果 frozenGoodFruit += cost"]
    L --> M["计算 defense"]
    M --> N["startProcess SET_GUARD"]
    N --> O["完成时 completeSetGuard 写入节点 guard"]
```

重要点：

- 非法 SET_GUARD 不会参与同帧对象锁，因为对象锁候选也会先调用 `canStartSetGuardProcess()`。
- 成本先冻结，不是马上扣。完成时再扣。

### BREAK_GUARD

破卡流程：

1. 目标节点必须存在。
2. 目标必须相邻，不能远程破卡。
3. 目标必须有敌方有效设卡。
4. `goodFruit` 和 `badFruit` 必须在 0..2。
5. 资源够才扣。
6. 可绑定 `BREAK_ORDER` 增加攻击。
7. 攻击值 `goodFruit * 2 + badFruit * 3 + breakOrderBonus`。
8. 攻击值大于等于防御，设卡被破。
9. 攻击值不足但大于 0，设卡防御下降，破卡方进入 `RESTING` 5 回合。

### FORCED_PASS

强制通行不是直接移动。它把“绕过障碍/设卡”的过程变成读条。

```mermaid
flowchart TD
    A["FORCED_PASS targetNodeId"] --> B{"是否重复强通同节点"}
    B -->|是| C["FORCED_PASS_REPEAT"]
    B -->|否| D{"目标存在且相邻?"}
    D -->|否| E["TARGET_NOT_FOUND 或 TARGET_NOT_REACHABLE"]
    D -->|是| F{"有敌方设卡或障碍?"}
    F -->|否| G["TARGET_NOT_FOUND"]
    F -->|是| H["计算 activeForcedPassTax"]
    H --> I["forcedPassTotalRound = 路程回合 + 时间税"]
    I --> J["锁定当前设卡/障碍快照"]
    J --> K["startForcedPassProcess()"]
    K --> L["读条完成后直接落到目标节点"]
```

强通对象锁 key：

- 敌方设卡：`PASS:{targetNodeId}:{guardOwnerTeamId}`
- 障碍：`PASS:{targetNodeId}:OBSTACLE:{teamId}`
- 兜底：`PASS:{targetNodeId}`

强通开始时会锁定：

- 设卡归属队伍。
- 设卡完成回合。
- 当时的设卡税。
- 是否有障碍。
- 障碍类型。
- 当时的障碍税。

后续 `advanceProcess()` 会用这些快照判断阻挡是否仍然存在，并可能发 `FORCED_PASS_RECALCULATE`。

## 16. 宫门验核和 RUSH

`VERIFY_GATE` 只能在 `RUSH` 阶段使用。

宫门节点：

- 固定 `S14`。
- 或节点类型是 `GATE`。

流程：

```mermaid
flowchart TD
    A["玩家到达 S14"] --> B{"当前 phase 是否 RUSH"}
    B -->|否| C["VERIFY_GATE 是 INVALID_ACTION_TYPE"]
    B -->|是| D{"是否在宫门节点"}
    D -->|否| E["NOT_AT_TARGET_NODE"]
    D -->|是| F{"是否已经 verified"}
    F -->|是| G["ALREADY_VERIFIED"]
    F -->|否| H["可消耗 BREAK_ORDER 减少验核回合"]
    H --> I["startProcess VERIFY_GATE"]
    I --> J["读条完成 VERIFY_GATE_COMPLETE"]
    J --> K["verified=true"]
```

RUSH 阶段由 `updateRushPhase()` 检查触发。配置中有：

- `minRound: 390`
- `forceRound: 450`
- `gateNodeId: S14`
- `remainingDeliveryRound: 60`
- 排除触发节点：`S11/S12/S13`

所以玩家在 413 到达 S14，414 发 VERIFY_GATE，按当前代码必须已经是 RUSH 才会开始读条；否则服务端会拒绝。之前你看到“419 完成验核，430 才 RUSH_START”的情况，从当前服务端设计看不应该直接成立：如果当时快照 `phase=NORMAL` 但 VERIFY_GATE 真的跑完了，需要继续对照服务端事件和快照投影，检查是日志/客户端显示延迟，还是服务端验核入口和 phase 口径存在不一致。当前代码里 `guardService.verifyGate()` 首行检查 `isRushPhase()`，非 RUSH 会拒绝。

## 17. 清障残留税

配置：

```json
"obstacles": {
  "residualPassTaxRound": 6,
  "residualPassTaxDurationRound": 30
}
```

清障完成时：

- 记录清障玩家和队伍。
- `residualPassTaxClearRound = X`
- `residualPassTaxUntilRound = X + 30`
- `residualPassTaxRound = 6`

通过时判断：

- 如果当前 round 大于 `untilRound`，不付税。
- 清障本人不付。
- 清障同队不付。
- 其他队伍在有效期内通过，移动总耗时增加 6 回合。

边界口径：

- 如果第 X 回合完成清障，`untilRound = X + 30`。
- 代码判断是 `round > untilRound` 才过期。
- 所以 X+1 到 X+30 肯定有效，X+30 仍有效，X+31 开始无效。

## 18. 探路标记

配置：

```json
"scoutMarkerTtlRound": 45,
"scoutMarkerTriggerCount": 1,
"scoutMarkerProcessReduceRound": 3,
"scoutMarkerMinProcessRound": 2
```

探路标记由小分队 `SQUAD_SCOUT` 生成。

生成时：

- `expireRound = round + 45`
- `remainingTriggers = 1`
- `processReduceRound = 3`

每回合开头清理过期标记：

- 代码判断 `round > expireRound` 才过期。
- 所以第 X 回合生成，`expireRound = X + 45`。
- X 到 X+45 仍可用。
- X+46 开始被视为过期。

使用时：

1. 某个适用读条开始前调用 `applyScoutMarkerToProcess()`。
2. 如果节点有可用探路标记，读条时间减少 3，但不能低于 2。
3. 本次读条把 `currentScoutMarkerNodeId` 锁定。
4. 读条成功完成时才消耗触发次数。
5. 读条失败或中断时，只解除本次锁定，不扣触发次数。

## 19. 小分队流程

小分队不是立即生效，而是本回合派出，未来某个回合到达。

可用动作：

- `SQUAD_REINFORCE`
- `SQUAD_WEAKEN`
- `SQUAD_CLEAR`
- `SQUAD_SCOUT`

配置顺序：

```json
"resolveOrder": [
  "SQUAD_REINFORCE",
  "SQUAD_WEAKEN",
  "SQUAD_CLEAR",
  "SQUAD_SCOUT"
]
```

派出流程：

```mermaid
flowchart TD
    A["本回合 actions[] 中含小分队动作"] --> B["dispatchSquadActions()"]
    B --> C{"是否 RESTING"}
    C -->|是| D["RESTING_ACTION_FORBIDDEN"]
    C -->|否| E{"本回合小分队动作数量是否超过上限"}
    E -->|超过| F["INVALID_ACTION_CONFLICT"]
    E -->|正常| G{"RUSH 阶段?"}
    G -->|是| H["INVALID_ACTION_TYPE"]
    G -->|否| I["校验目标和人力"]
    I --> J["生成 LycheeSquadOrder"]
    J --> K["completeRound = 当前 round + delay"]
    K --> L["扣 squadAvailable，加 squadInFlight"]
    L --> M["SQUAD_DISPATCH"]
```

到达结算：

```mermaid
flowchart TD
    A["每回合前半段 resolveSquadOrders()"] --> B["筛选 completeRound <= 当前 round"]
    B --> C["按配置类型顺序排序"]
    C --> D["同对象同效果用公平账本排名"]
    D --> E{"效果类型"}
    E -->|GUARD_DEFENSE_DELTA| F["增援或削弱设卡防御"]
    E -->|CLEAR_OBSTACLE| G["清障"]
    E -->|SCOUT| H["添加探路标记"]
    F --> I["移除已到达订单"]
    G --> I
    H --> I
```

同类型内部不是简单合并。当前实现是逐个订单排序后逐个应用；排序里会对同对象冲突用公平账本名次。

## 20. 鲜度、好果、坏果和冻结成本

每个普通主动作结算后，服务端都会根据状态扣鲜度。

配置里不同状态/路线有不同损耗：

- 移动中按路线类型：`ROAD/WATER/MOUNTAIN/BRANCH`。
- 不动或读条中按状态：`IDLE/PROCESSING/WAITING/RESTING/CONTESTING/VERIFYING/FORCED_PASSING` 等。

冻结成本例子：

- 设卡时 `frozenGoodFruit += cost`。
- 清障时也会冻结本次待支付好果。
- 窗口牌 `XIAN_GONG` 只看非冻结好果：`goodFruit - frozenGoodFruit`。

冻结的意义：

- 防止读条过程中同一份好果被重复拿去支付别的动作。
- 如果读条完成，完成逻辑扣掉成本或释放状态。
- 如果读条取消，`cancelProcessForWindow()` 等会清空冻结。

## 21. 客户端 L5 对战流程

L5 客户端入口是 `LycheeNettyClient`。

消息协议：

- TCP 上发送字符串。
- 每帧是 `5 位长度前缀 + JSON`。
- JSON 外层字段是：
  - `msg_name`
  - `msg_data`

### 客户端消息循环

```mermaid
sequenceDiagram
    participant S as 服务端
    participant N as LycheeNettyClient
    participant P as ArenaProtocol
    participant G as GameSnapshot
    participant AI as L5Strategy

    N->>S: registration
    S->>N: start
    N->>G: updateStart()
    N->>S: ready
    loop 每回合
        S->>N: inquire
        N->>P: receive()
        N->>G: updateInquire()
        N->>AI: decide(snapshot)
        AI-->>N: ActionCommand
        N->>N: toGameActions()
        N->>S: action
    end
    S->>N: over/error
```

### L5 策略大致顺序

`L5Strategy.decide()`：

1. 如果自己不存在、已退赛、已交付，返回 `WAIT`。
2. `DynamicMapAdapter.apply()`：适配动态地图。
3. `windowMemory.observe()`：记录窗口信息。
4. 如果自己参与了未决窗口，优先规划 `WINDOW_CARD`。
5. 没有窗口时，尝试处理争抢资源。
6. 再调用 `MainConvoyPlanner.plan()` 规划主车队动作。
7. 没有窗口且没有资源争抢时，附加小分队动作。
8. 有窗口牌时，主动作通常是 `WAIT`，窗口牌作为补充动作一起发。

`MainConvoyPlanner.plan()` 大致顺序：

1. 忙碌中就 `WAIT`。
2. 正在移动就继续 `MOVE nextNodeId`。
3. 到 S14 且未验核，考虑先做任务分路线，否则 `VERIFY_GATE`。
4. 到 S15 且已验核，`DELIVER`。
5. 紧急交付收口。
6. 当前节点任务启动资源。
7. 当前节点限时任务。
8. 当前节点普通任务。
9. 已持有资源使用或领取。
10. 站点处理。
11. 为更多任务分改道。
12. 为窗口成本拿资源。
13. 终局加速/保护。
14. 路线选择。
15. 设卡/破卡/强制通行。
16. 清障或移动到下一跳。
17. 否则 `WAIT`。

### ActionCommand 怎么变成 JSON

`ActionCommand.toGameActions()` 会生成：

- `matchId`
- `playerId`
- `round`
- `actions[]`

主动作先进 `actions[]`，补充动作通过 `withSupplemental()` 追加。

例如窗口中：

```json
{
  "actions": [
    {"action": "WAIT"},
    {"action": "WINDOW_CARD", "contestId": "C_174_001", "card": "XIAN_GONG"}
  ]
}
```

例如主动作加小分队：

```json
{
  "actions": [
    {"action": "MOVE", "targetNodeId": "S07"},
    {"action": "SQUAD_SCOUT", "targetNodeId": "S10"}
  ]
}
```

## 22. 典型对战场景一：普通移动

玩家在 `S01`，客户端发：

```json
{"action": "MOVE", "targetNodeId": "S02"}
```

服务端步骤：

1. `Director.playerAction()` 存包。
2. 回合超时后 `directPlay()`。
3. `LycheeGameRoleKeeper.action()` 进入普通主动作阶段。
4. `mainAction()` 取出 `MOVE`。
5. `executeAction()` 调用 `move()`。
6. `move()` 查 `S01 -> S02` 边。
7. 计算 `travelCostMs = edge.distance * routeCostMultiplier * 1000`。
8. 写入：
   - `nextNodeId=S02`
   - `routeEdgeId=E01`
   - `routeType=ROAD`
   - `edgeTotalMs`
9. 本回合推进 `edgeProgressMs`。
10. 发 `MOVE_PROGRESS`。
11. 如果进度满，落地 `S02`，发 `NODE_ENTER`。
12. 应用鲜度损耗。
13. 下一回合快照里客户端看到新的移动进度或新节点。

## 23. 典型对战场景二：双方抢同一资源

红蓝都在 `S09`，都抢 `FAST_HORSE`。

```json
{"action": "CLAIM_RESOURCE", "targetNodeId": "S09", "resourceType": "FAST_HORSE"}
```

服务端步骤：

1. `createResourceContests()` 发现同节点同资源有多方争抢。
2. 创建 `RESOURCE` 窗口。
3. 发 `WINDOW_CONTEST_START`。
4. 双方本回合被加入 `windowHandledPlayers`，普通主动作不继续执行。
5. 下一回合开始按 `deadlineRound` 收窗口牌。
6. 三拍结束后：
   - 胜方 `queueResourceClaimAfterWindow()`。
   - 后续读条完成才真正扣资源库存。
   - 平局则双方休整，可能触发平局冷却。

## 24. 典型对战场景三：双方同时设卡同节点

双方都在同一节点，且都发：

```json
{"action": "SET_GUARD", "targetNodeId": "S10", "extraGoodFruit": 1}
```

服务端步骤：

1. 窗口创建阶段不会为普通同节点设卡创建窗口。
2. `objectProcessLockService.rejectSameRoundObjectConflicts()` 扫描双方第一主动作。
3. `setGuardClaimLock()` 先调用 `canStartSetGuardProcess()`：
   - 必须在目标节点。
   - 节点存在。
   - 没有有效设卡。
   - `extraGoodFruit` 在 0..2。
   - 好果足够。
4. 双方都合法，生成同一个对象锁 key：`GUARD:S10`。
5. `winnerClaim()` 使用公平账本选一方。
6. 败方收到 `ACTION_REJECTED/OBJECT_BUSY`。
7. 胜方普通主动作阶段执行 `setGuard()`。
8. 成本冻结，进入 `SET_GUARD` 读条。
9. 读条完成后，节点写入 guard。

## 25. 典型对战场景四：强制通行遇到敌方设卡

蓝方要过红方在 `S10` 的设卡，蓝方发：

```json
{"action": "FORCED_PASS", "targetNodeId": "S10"}
```

服务端步骤：

1. `forcedPassClaimLock()` 生成 `PASS:S10:RED`。
2. 如果同帧有别的强通同一红方设卡，可能对象锁公平裁决。
3. `guardService.forcedPass()` 校验目标存在且相邻。
4. 检查有敌方设卡或障碍。
5. 计算强通税。
6. `startForcedPassProcess()`：
   - 配置强通路线段和税段。
   - 锁定当前设卡快照。
   - 启动 `FORCED_PASS` 读条。
7. 读条中每回合 `advanceProcess()`。
8. 如果设卡被破或障碍消失，强通可能重算总回合。
9. 读条完成后，蓝方直接落到 `S10`，发 `FORCED_PASS_END` 和 `NODE_ENTER`。

## 26. 典型对战场景五：宫门窗口

红蓝都在 S14，RUSH 阶段都发：

```json
{"action": "VERIFY_GATE", "targetNodeId": "S14"}
```

服务端步骤：

1. `createGateContests()` 发现同一宫门验核争夺。
2. 创建 `GATE` 窗口。
3. 三拍窗口牌结算。
4. 胜方如果绑定了破关令，会尝试消耗保留成本。
5. 如果保留破关令成本已经失效，当前代码会直接返回，不会悄悄降级成普通验核。
6. 胜方 `queueProcess(VERIFY_GATE)`。
7. 后续读条完成后 `verified=true`。
8. 玩家到 S15 后才能 `DELIVER`。

## 27. 常见事件怎么读

| 事件 | 含义 |
---|---|
| `MOVE_PROGRESS` | 本回合移动推进了一段 |
| `NODE_ENTER` | 玩家进入节点 |
| `PROCESS_PROGRESS` | 读条推进了一格 |
| `PROCESS_COMPLETE` | 普通处理点完成 |
| `VERIFY_GATE_COMPLETE` | 宫门验核完成 |
| `RESOURCE_CLAIM` | 资源领取完成 |
| `OBSTACLE_CLEAR` | 清障完成 |
| `GUARD_SET` | 设卡完成 |
| `GUARD_BREAK` | 破卡结算 |
| `FORCED_PASS_START` | 强制通行开始 |
| `FORCED_PASS_RECALCULATE` | 强通过程中税或总时长重算 |
| `FORCED_PASS_END` | 强制通行完成并落点 |
| `WINDOW_CONTEST_START` | 窗口争夺开始 |
| `WINDOW_CARD_REVEAL` | 某一拍窗口牌揭示 |
| `WINDOW_CONTEST_END` | 窗口结束 |
| `WINDOW_CONTEST_REPEAT_SUPPRESSED` | 同对象重复平局被冷却拦截 |
| `SQUAD_DISPATCH` | 小分队派出 |
| `SQUAD_SCOUT` | 小分队探路生效 |
| `SCOUT_MARKER_ADD` | 添加探路标记 |
| `SCOUT_MARKER_APPLY` | 探路标记减少读条 |
| `SCOUT_MARKER_CONSUME` | 探路标记被成功消耗 |
| `ACTION_REJECTED` | 规则拒绝，但通常不算非法扣分 |
| `INVALID_ACTION` | 非法动作，可能计入非法惩罚 |
| `FRESHNESS_DROP` | 鲜度损耗 |
| `TASK_REFRESH` | 任务刷新 |
| `RUSH_START` | 进入终局急策阶段 |

## 28. 审计日志 ROUND_RESOLVE_END 怎么读

例子：

```json
{
  "eventName": "完成回合结算",
  "round": 1,
  "eventCount": 9,
  "eventTypes": {
    "SQUAD_DISPATCH": 2,
    "MOVE_PROGRESS": 2,
    "FRESHNESS_DROP": 2,
    "TASK_REFRESH": 3
  }
}
```

含义：

- 第 1 回合已经完成结算。
- 这一回合总共生成 9 个事件。
- 事件类型统计：
  - 2 个小分队派出事件。
  - 2 个移动推进事件，通常红蓝各一个。
  - 2 个鲜度下降事件，通常红蓝各一个。
  - 3 个任务刷新事件。

这行日志是回合总结，不是新规则。它帮助你快速看这一回合发生了什么。

## 29. matchId 怎么读

例子：

```text
match_20260625_161654_642_2002_vs_1002_7357acb8
```

通常可以拆成：

- `match`：固定前缀。
- `20260625`：日期，2026 年 06 月 25 日。
- `161654`：时间，16:16:54。
- `642`：毫秒或短序列，用来避免同秒重复。
- `2002_vs_1002`：两名玩家 ID。
- `7357acb8`：随机/哈希后缀，用来进一步保证唯一。

精确生成逻辑以 `MatchIdGenerator` 为准。

## 30. 新手调试建议

如果你要查“一回合为什么这样”，按这个顺序看：

1. 看客户端发出的 `actions[]`。
2. 看 `ROUND_RESOLVE_START` 里服务端收到哪些动作。
3. 看有没有 `WINDOW_CONTEST_START`。如果有，普通主动作大概率被窗口接管。
4. 看有没有 `ACTION_REJECTED` 或 `INVALID_ACTION`。
5. 看有没有 `OBJECT_BUSY`，并读取里面的 `objectKey`。
6. 看玩家是否有 `routeEdgeId`。如果有，说明在路线上，节点动作会被移动边锁拒绝。
7. 看玩家是否有 `currentProcess`。如果有，说明读条锁在生效。
8. 看 `PROCESS_PROGRESS.remainingRound`。
9. 看 `NODE_ENTER`，确认是否真正落地。
10. 看 `FRESHNESS_DROP`，确认鲜度变化。

## 31. 一句话总结

服务端不是实时谁先到谁赢，而是每回合收齐动作后统一结算。结算顺序先处理跨回合状态和窗口，再处理本回合新窗口和对象锁，最后按公平顺序执行普通主动作。客户端每回合只提交一次动作包，服务端通过移动边锁、读条锁、对象锁、窗口锁、冻结成本和强通快照来保证对战状态不会乱套。
