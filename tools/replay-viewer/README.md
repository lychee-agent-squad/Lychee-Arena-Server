# Lychee Replay Viewer

离线复盘播放器，用 reply JSONL 重现一场对战流程。正常情况下只需要服务端生成的 reply 文件；外部地图 JSON 只是可选补全。

## 运行

```bash
npm install
npm run dev
```

打开终端输出的本地地址，通常是 `http://127.0.0.1:5173/`。

Windows 下使用 PowerShell、Windows Terminal、cmd 或 Git Bash 都可以，命令相同。项目不依赖 macOS/Linux 绝对路径，也不需要 Bash 专属脚本。

## 使用

- 点击“内置样例”可以加载仓库附带的样例 reply。
- 点击“Reply JSONL”选择服务端生成的 `reply.txt` 或其他一行一帧 replay 文件。
- 点击“可选地图 JSON”可以用外部地图文件补全或覆盖 reply start 中的地图信息。

Viewer 会从 reply 的第一帧 `type=start` 读取 `map/nodes/edges/routePaths/weatherSchedule` 来还原地图，后续 `round` 帧负责动态状态。

加载后可以：

- 播放 / 暂停。
- 前进 / 后退一帧。
- 前进 / 后退十帧。
- 跳到第一帧 / 最后一帧。
- 拖动时间轴。
- 切换 `0.5x`、`1x`、`2x`、`4x`、`8x` 倍速。
- 点击事件流跳到对应帧。
- 切换地图图层：地形、对象、天气区、资源、设卡、窗口。

地图上会展示：

- 静态地图设定层：地形格、对象格、天气区域、路线类型提示、节点类型。
- 动态状态层：资源数量、设卡、窗口标记、活跃天气、双方车队位置。

## 构建与测试

```bash
npm test
npm run build
```

构建产物输出到 `dist/`。`dist/`、`node_modules/` 和测试覆盖率目录不会提交到仓库。
