# Replay Viewer 设计文档

## 1. 目标

Replay Viewer 用于根据地图 JSON 文件和服务端生成的 reply 文件重现一场对战流程。它面向裁判、Demo 开发者和参赛选手，核心目标不是重新计算游戏规则，而是以较好的 UI 播放服务端已经产出的权威状态，帮助定位移动、验核、交付、资源、天气、设卡、窗口争夺等流程是否符合预期。

第一版做成独立前端工具，建议放在后端仓库的 `tools/replay-viewer` 目录。用户打开页面后选择 reply txt，浏览器本地完成解析、索引和播放；外部 map JSON 只作为可选补全。该方式不依赖服务端在线，不改变当前 TCP 裁判服务，后续可以平滑扩展为服务端内置页面或单文件 HTML 复盘报告。

## 2. 使用方式

初版使用流程：

1. 打开 Replay Viewer 页面。
2. 选择 reply 文件，例如服务端生成的 `reply.txt`。
3. 页面从 reply 的 `start` 帧还原地图，并显示比赛基本信息、总帧数和双方队伍。
4. 如果 reply 的 `start` 帧地图信息不完整，可以再选择外部地图 JSON 作为可选补全。
5. 用户通过播放器控制条播放、暂停、倍速、前进、后退、拖动时间轴或点击事件跳转。

后续增强：

- 服务端启动后提供 `/replay-viewer` 静态页面，并默认加载最近一场 `reply.txt`。
- 实时模式通过轮询一个可访问的 reply JSONL URL 追帧，不直接监听本地文件系统，也不连接 TCP 参赛协议。
- 比赛结束后导出单文件 HTML，把地图、reply 和 Viewer 打包到一个文件里，便于离线分享。

## 3. 输入文件

### 3.1 地图文件

地图文件沿用当前 Unity 渲染契约：

- `schemaVersion`
- `mapId`
- `mapName`
- `grid`
- `map`
- `layers`
- `legend`
- `nodes`
- `edges`
- `routePaths`
- `weatherRegionRule`
- `assetMapping`
- `dynamicRenderContract`

Viewer 初版必须消费：

- `grid`：确定地图画布尺寸、坐标缩放和 tile 尺寸。
- `map/layers/legend`：绘制底图、地形和障碍。
- `nodes`：绘制节点、节点名称和图标。
- `edges/routePaths`：绘制道路、移动路径和车辆沿路线的插值位置。

`assetMapping` 和 `dynamicRenderContract` 初版可以作为样式提示读取；如果字段缺失，Viewer 使用内置默认样式。

第一版以 reply 为主输入。完整 reply 的 `start` 帧应携带 `map/nodes/edges/routePaths`；外部地图 JSON 只作为补全或调试入口。

### 3.2 Reply 文件

reply 文件是一行一帧的 JSONL 格式：

- 第一帧为 `type=start`，包含静态地图快照、玩家初始状态、天气完整 schedule 等。
- 中间帧为 `type=round`，包含每回合权威状态。
- 最后一帧为 `type=over`，包含比赛结果。

Viewer 初版必须消费：

- `start.players`
- `start.nodes`
- `start.edges`
- `start.routePaths`
- `start.weatherSchedule`
- `round.round`
- `round.players`
- `round.nodes`
- `round.weather`
- `round.tasks`
- `round.bounties`
- `round.contests`
- `round.messages`
- `round.scores`
- `over`

关键原则：Viewer 不重新模拟规则，不根据 action 反推状态。所有展示都以 reply 当前帧为准。

## 4. 总体架构

```text
map JSON + reply txt
        |
        v
ReplayLoader
  - 读取 File 对象
  - 逐行解析 reply JSONL
  - 校验 start/round/over 基本结构
        |
        v
ReplayNormalizer
  - 兼容字段别名
  - 合并外部 map 文件与 start 内置 map 快照
  - 补默认值，避免 UI 因缺字段崩溃
        |
        v
ReplayIndexer
  - round -> frameIndex
  - eventId/message -> frameIndex
  - playerId/camp -> player timeline
  - nodeId -> node timeline
  - contestId -> contest timeline
        |
        v
EventPresentation
  - message -> category/mood/title/detail
  - message -> callout/intensity
  - 当前帧关键事件
  - 时间轴关键帧
        |
        v
PlaybackStore
  - currentFrameIndex
  - playing
  - speed
  - selectedObject
  - visibleLayers
        |
        v
UI Views
  - Broadcast Scoreboard
  - Map View
  - Team Status Panel
  - Event Panel
  - Timeline Controls
  - Frame Inspector
```

模块边界要保持简单：Loader 只负责读文件，Normalizer 只负责兼容数据，Indexer 只负责查找，PlaybackStore 只负责播放状态，UI 只从当前帧派生展示。

## 5. UI 信息架构

第一版采用“裁判台布局”。

### 5.1 中央地图区

中央地图是主视图，负责展示：

- 地形、道路、节点和路线。
- 红蓝双方当前位置。
- 移动中车辆的路线、目标节点和进度。
- 资源点、设卡、障碍、窗口争夺、天气区域等动态覆盖层。
- 当前选中对象的高亮，例如选中玩家、节点、事件或窗口。

地图区提供图层开关：

- 地形：来自 `map.layers.terrainData`。
- 对象：来自 `map.layers.objectData`。
- 天气区：来自 `map.layers.weatherRegionData`，兼容 reply 中的 `map.layers.weatherData`。
- 资源：来自当前 round 的 `nodes[].resourceVisible/resourceStock`。
- 设卡：来自当前 round 的 `nodes[].guard`。
- 窗口：来自当前 round 的 `contests[]` 和 `nodes[].canWindow`。

地图实现建议使用 Canvas 或 SVG。初版地图节点数量较少，SVG 开发效率更高，便于 hover、click 和 tooltip；如果后续地图变大或需要大量动画，再切到 Canvas。

当前实现采用 SVG + CSS 的“事件导演层”：

- 节点类型、红蓝车队、资源、设卡、窗口、任务、悬赏、小分队和天气标记由 SVG/CSS 生成，不依赖外部图片。
- 当前帧关键事件会生成中央转播镜头，例如窗口出牌、资源领取、验关、急策、交付、异常动作。
- 事件 payload 或 contestId 能关联到节点时，地图节点会出现脉冲高亮。
- 红蓝车队按 `position`、`routeEdgeId + edgeProgressPermille/progress/moveProgress` 或 `currentNodeId` 定位。
- 路线使用 SVG 流光层表达行军方向和比赛节奏，活跃路线优先高亮。

### 5.1.1 赛事比分牌

顶部赛事比分牌是观赛主 HUD，展示：

- 红蓝总分、队名、鲜度、当前节点和状态。
- 当前 round、比赛 phase、领先方和分差。
- 当前帧最重要事件的解说式 callout。
- 全局播放进度条。

比分牌只读取 reply 当前帧，不重新计算规则。`EventPresentation` 为比分牌提供 `callout` 和 `intensity`，高强度事件会触发更明显的视觉反馈。

### 5.2 左侧状态面板

左侧面板展示双方核心状态：

- 队伍名、阵营、在线状态。
- 当前节点、目标节点、移动进度。
- 鲜度、好果、坏果、冻结好果。
- 得分、是否验核、是否交付、是否退赛。
- 资源库存、buff、小分队状态、设卡行动点。

面板下方显示局势摘要：

- 当前天气和 30 秒内 forecast。
- 活跃 contest。
- 当前任务、悬赏、资源争夺和设卡概况。
- 活跃窗口的类型、目标节点、三拍进度和红蓝比分。
- 活跃任务/悬赏的节点和奖励概况。

### 5.3 右侧事件与详情面板

右侧面板分为事件流和当前帧详情：

- 战报按回合列出 `messages/events/actionResults`，但展示层使用解说式文案，不直接暴露原始事件名作为主文本。
- 当前帧事件固定显示在“本帧反馈”，避免跳到早期帧时只看到最新历史事件。
- 点击事件后跳转到对应帧，并在地图上高亮相关玩家、节点或 contest。
- 事件通过统一表现层归类为行军、资源、窗口、任务、悬赏、小分队、关隘、天气、急策、交付、异常。
- 每条事件带 `intensity`，用于驱动战报能量条、时间轴高度和地图/比分牌动效强弱。
- 当前帧详情显示 frame source、round、phase、scores、changed fields。
- 支持查看当前选中对象的 JSON 摘要，用于开发调试。

“changed fields” 可以通过当前帧和上一帧做浅层 diff 得到，初版只对 `players/nodes/scores/weather/contests/messages` 做可读摘要，不做完整 JSON diff。

### 5.4 底部播放器控制条

底部控制条必须支持：

- 播放 / 暂停。
- 跳到第一帧 / 最后一帧。
- 后退一帧 / 前进一帧。
- 后退 10 帧 / 前进 10 帧。
- 倍速：`0.5x`、`1x`、`2x`、`4x`、`8x`。
- 时间轴拖动。
- 关键帧标记：资源、窗口、任务、悬赏、小分队、关隘、急策、交付和异常事件会以彩色 marker 标在时间轴上。
- 关键帧 marker 高度按事件强度变化，让用户能一眼看到比赛高潮位置。
- 当前 round、当前帧、总帧数、播放时间显示。

播放行为以 frame 为单位推进。`1x` 默认每秒播放 1 个 round 帧；如果 reply 中出现非 round 帧，仍按 frame 推进。这个设定和当前服务端 1 秒 Tick 语义一致，也方便人工观察。

## 6. 播放控制模型

PlaybackStore 只维护少量状态：

```ts
type PlaybackState = {
  currentFrameIndex: number;
  playing: boolean;
  speed: 0.5 | 1 | 2 | 4 | 8;
  selectedObject?: {
    type: "player" | "node" | "event" | "contest";
    id: string;
  };
  visibleLayers: {
    terrain: boolean;
    routes: boolean;
    nodes: boolean;
    players: boolean;
    resources: boolean;
    guards: boolean;
    weather: boolean;
    contests: boolean;
  };
};
```

派生状态：

- `currentFrame = frames[currentFrameIndex]`
- `currentRound = currentFrame.round ?? 0`
- `currentPlayers = currentFrame.players ?? start.players`
- `currentNodes = currentFrame.nodes ?? start.nodes`
- `currentScores = currentFrame.scores`
- `currentEvents = currentFrame.messages ?? []`

前进和后退都是纯索引变化：

- `stepForward()`：`currentFrameIndex = min(currentFrameIndex + 1, frames.length - 1)`
- `stepBackward()`：`currentFrameIndex = max(currentFrameIndex - 1, 0)`
- `seekFrame(index)`：clamp 到合法范围。
- `seekRound(round)`：通过索引表跳到对应 round 的第一帧。
- `seekEvent(eventId)`：通过事件索引跳到事件所在帧。

## 7. 地图渲染策略

坐标处理：

- 使用地图 `grid.width/height/tileSize` 建立 viewBox。
- 节点使用 `nodes[].x/y` 定位。
- 路径优先使用 `routePaths[].points`，缺失时退化为 edge 两端节点直线。

玩家位置：

- 如果当前帧玩家有 `position.x/y`，直接使用该坐标。
- 如果没有 `position` 但有 `currentNodeId`，放在节点中心。
- 如果有 `routeEdgeId` 和 `moveProgress`，优先沿 `routePaths` 插值计算位置。
- 红蓝双方在同一节点或同一路径重叠时，使用轻微 offset，避免图标完全遮挡。

动态覆盖层：

- 资源：根据 `round.nodes[].resourceVisible/resourceStock` 展示资源标记。
- 设卡：根据 `round.nodes[].guard` 展示阵营、防御值和剩余状态。
- 窗口：根据 `round.contests[]` 高亮目标节点和窗口进度。
- 天气：根据 `round.weather.active` 或 `start.weatherSchedule` 渲染半透明区域。
- 事件：选中事件时临时高亮 payload 中涉及的节点和玩家。

## 8. 错误处理

文件级错误：

- map JSON 解析失败：提示“地图文件不是合法 JSON”。
- reply 解析失败：提示具体行号和错误片段。
- reply 缺少 start 帧：拒绝加载。
- reply 没有 round 帧：允许加载，但提示“没有可播放回合”。

兼容级错误：

- 缺少 routePaths：路线退化为直线。
- 缺少 layers：只画节点和边。
- 缺少 weather：隐藏天气层。
- 某帧字段缺失：使用上一帧或 start 默认值，右侧显示 warning。

这些错误不能导致白屏。Viewer 必须尽量显示可用部分，并把问题集中列在加载结果面板中。

## 9. 推荐技术栈

初版建议：

- Vite + TypeScript。
- React 或 Vue 二选一；如果后端仓库没有前端技术约束，推荐 React，因为播放器状态和组件拆分更直接。
- SVG 地图渲染。
- Zustand 或轻量自写 store 管理播放状态。
- 不引入大型地图引擎。

跨平台约束：

- 不在源码中写入 macOS/Linux/Windows 的本机绝对路径。
- 运行命令只使用 `npm install`、`npm run dev`、`npm test`、`npm run build`，避免 Bash 专属脚本。
- 用户文件通过浏览器 File API 读取，不依赖本地路径分隔符。
- 内置样例通过 Vite 静态资源 URL 打包，Windows 下同样可用。

目录建议：

```text
tools/replay-viewer/
  package.json
  index.html
  src/
    main.tsx
    app/
      ReplayViewerApp.tsx
      playbackStore.ts
    replay/
      ReplayLoader.ts
      ReplayNormalizer.ts
      ReplayIndexer.ts
      eventPresentation.ts
      replayTypes.ts
      replayDiff.ts
    map/
      MapView.tsx
      mapTypes.ts
      pathGeometry.ts
    panels/
      BroadcastScoreboard.tsx
      TeamStatusPanel.tsx
      EventPanel.tsx
      FrameInspector.tsx
      TimelineControls.tsx
    styles/
      app.css
  tests/
    ReplayLoader.test.ts
    ReplayIndexer.test.ts
    pathGeometry.test.ts
```

## 10. 测试计划

单元测试：

- map JSON 基础结构解析。
- reply JSONL 逐行解析，覆盖 start/round/over。
- 非法 JSON 行返回带行号错误。
- `round -> frameIndex` 索引正确。
- `eventId -> frameIndex` 索引正确。
- routePath 插值位置正确。
- 事件表现层能正确归类窗口、交付、急策、异常和关键帧，并生成 callout/intensity。
- step/seek/speed 的播放状态变化正确。

集成测试：

- 使用 `tools/replay-viewer/public/reply.txt` 加载成功。
- 第一帧显示 start 信息。
- 中间 round 能正确显示玩家、节点、天气、事件、比分。
- 拖动时间轴后地图和左右面板同步更新。
- 点击事件能跳到对应帧。

视觉回归/人工验收：

- 1280px 宽度下三栏布局不重叠。
- 1920px 宽度下地图区域占主视觉。
- 控制条按钮、倍速和时间轴可点击。
- 文件解析失败时有明确错误提示，不白屏。

## 11. 分阶段实施

### Phase 1：离线播放器 MVP

- 文件选择和加载。
- JSONL reply 解析。
- 基础地图、节点、边和玩家位置。
- 播放、暂停、前进、后退、倍速、拖动时间轴。
- 左右基础面板。

### Phase 2：调试增强

- 事件点击跳转。
- 当前帧 diff 摘要。
- 资源、设卡、天气、contest、任务、悬赏、小分队和策略支路覆盖层。
- 事件导演层：战况浮层、本帧反馈、节点脉冲高亮、时间轴关键帧。
- 赛事转播层：比分牌、解说式 callout、事件强度、路线流光、中央镜头。
- Live URL 轮询模式，每秒拉取一次 reply JSONL，支持跟随最新帧和停在当前帧检查。
- 选中玩家、节点、事件后的详情面板。

### Phase 3：服务端集成

- 后端静态托管 Viewer。
- 默认加载最近一场 reply。
- 支持打开 debug reply。
- 支持导出单文件 HTML 报告。

## 12. 非目标

初版不做：

- 不重新执行后端规则。
- 不编辑 reply。
- 不支持多人同时在线协作标注。
- 不做 3D 地图。
- 不做实时比赛观战，只做赛后或本地文件回放。

实时观战可以作为后续能力，通过服务端把每个 round frame 推送给 Viewer，但不应进入第一版。
