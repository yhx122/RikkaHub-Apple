# RikkaHub Apple 移植工程

本目录是独立的 RikkaHub 3.4.1 iOS/iPadOS 移植工程。产品基线为原版 Android 源码；CMP-first 混合架构及完整功能目标见 `docs/porting/`。

## 当前状态

- 原版 3.4.1 源码快照已导入；上游目录和 Lite 工程未修改。
- 本地 Git `main` 已初始化，仓库级 author 已配置；提交 `51c578d` 与 `c1b81ca` 已推送到 private remote [`yhx122/RikkaHub-Apple`](https://github.com/yhx122/RikkaHub-Apple)。
- 已新增 `:shared-ui` KMP/CMP 模块并配置 Android、iOS ARM64 和 iOS Simulator ARM64 targets；首次真实编译尚未运行。
- 已迁移原版 `CardGroup` 与 Material 3 Expressive 颜色辅助实现；这不代表完整页面、聊天功能或 IPA 已完成。
- 所有原版功能仍在移植范围内；详见 `docs/porting/FEATURES.md`。
- iOS CI 使用 ARM64 `xcode-27` runner；Intel runner 用于兼容检查。首次云端尝试尚未到达 Gradle/Kotlin Native 编译；费用与逐次运行证据见 `docs/porting/BUILD_AND_RUNNERS.md`。

## 记录入口

- [源码基线与许可证](docs/porting/BASELINE.md)
- [源码映射](docs/porting/SOURCE_MAP.csv)
- [功能范围与状态](docs/porting/FEATURES.md)
- [构建机型与工具链](docs/porting/BUILD_AND_RUNNERS.md)
- [决策记录](docs/porting/DECISIONS.md)
- [实施日志](docs/porting/IMPLEMENTATION_LOG.md)

任何平台限制都必须留下证据、替代方案和用户决定；不得以构建通过代替功能验收。
