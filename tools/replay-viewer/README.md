# Lychee Replay Viewer

离线复盘播放器，用地图 JSON 和 reply JSONL 重现一场对战流程。

## 运行

```bash
npm install
npm run dev
```

打开终端输出的本地地址，通常是 `http://127.0.0.1:5173/`。

Windows 下使用 PowerShell、Windows Terminal、cmd 或 Git Bash 都可以，命令相同。项目不依赖 macOS/Linux 绝对路径，也不需要 Bash 专属脚本。

## 使用

- 点击“内置样例”可以加载仓库附带的样例地图和 reply。
- 点击“地图 JSON”选择自己的地图文件。
- 点击“Reply JSONL”选择服务端生成的 `reply.txt` 或其他一行一帧 replay 文件。

加载后可以：

- 播放 / 暂停。
- 前进 / 后退一帧。
- 前进 / 后退十帧。
- 跳到第一帧 / 最后一帧。
- 拖动时间轴。
- 切换 `0.5x`、`1x`、`2x`、`4x`、`8x` 倍速。
- 点击事件流跳到对应帧。

## 构建与测试

```bash
npm test
npm run build
```

构建产物输出到 `dist/`。`dist/`、`node_modules/` 和测试覆盖率目录不会提交到仓库。
