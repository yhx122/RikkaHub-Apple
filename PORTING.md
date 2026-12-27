# RikkaHub Apple 移植工程

本目录是独立的 RikkaHub 3.4.1 iOS/iPadOS 移植工程。产品基线为原版 Android 源码；CMP-first 混合架构及完整功能目标见 `docs/porting/`。

## 当前状态

- 原版 3.4.1 源码快照已导入；原版目录和旧版 Lite 未修改。当前进度见 HANDOFF.md 顶部，公开条件见 BLOCKERS.md。
- CMP-first 工程已走通完整构建链路；Run #25 的 ARM64 IPA 由用户在 iPad15,7 / iPadOS 27.2.1 侧载并确认正常启动。此证据只覆盖启动和基础 Compose 视觉，不代表聊天或完整功能已完成。
- `:shared-core`、`:shared-ui` 有聊天纵向切片源码；Run #32（81fbfd1）已通过模拟器 26 项测试、Framework、Xcode 及 ARM64 IPA 打包。新 IPA 尚未真机验收，构建证据见 BUILD_AND_RUNNERS.md。详细状态和接管建议见 [`docs/porting/HANDOFF.md`](docs/porting/HANDOFF.md)。
- 全部原版功能仍在目标范围；状态见 [`docs/porting/FEATURES.md`](docs/porting/FEATURES.md)。
- iOS 最低部署目标为 iOS 15.0。Actions 只手动触发，使用 ARM64 runner，保持零额外付费约束；逐次证据见 [`docs/porting/BUILD_AND_RUNNERS.md`](docs/porting/BUILD_AND_RUNNERS.md)。

## 记录入口

- [源码基线与许可证](docs/porting/BASELINE.md)
- [源码映射](docs/porting/SOURCE_MAP.csv)
- [功能范围与状态](docs/porting/FEATURES.md)
- [构建机型与工具链](docs/porting/BUILD_AND_RUNNERS.md)
- [决策记录](docs/porting/DECISIONS.md)
- [实施日志](docs/porting/IMPLEMENTATION_LOG.md)
- [总指挥交接](docs/porting/HANDOFF.md)

任何平台限制都必须留下证据、替代方案和用户决定；不得以构建通过代替功能验收。
