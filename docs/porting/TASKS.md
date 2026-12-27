# 工程实施任务与依赖

此表用于跟踪正式移植，不改变已批准的完整功能范围。阶段节点用于降低风险和尽早获得真实可用能力；不是单独 Lite/MVP 发布计划。

| ID | 任务 | 依赖 | 当前状态 | 完成证据 |
|---|---|---|---|---|
| P0 | 导入源码、保留许可证、建立映射和本地 Git | 用户批准 | 完成；仓库级 author 已配置，private remote 已建立并推送 | `BASELINE.md`、`SOURCE_MAP.csv`、`51c578d`、`c1b81ca` |
| P1 | 决定 Intel Runner/Xcode/Kotlin 工具链路线 | P0 | 完成：方案 A | 用户决定 + 官方兼容矩阵记录 |
| P2 | 接入 KMP/CMP plugin、iOS target、Xcode app integration | P1 | 基础链路通过：KMP/CMP framework、Xcode ARM64 App、IPA 均已构建；用户确认 Run #25 IPA 在 iPad15,7 / iPadOS 27.2.1 安装并启动，CMP/Sakura/Material/中文显示正常 | Run #25 构建记录及用户真机验收；本次 shared-core 改动仍需新一轮 CI 编译 |
| P3 | 建立手动 GitHub Actions 工作流、缓存、日志和 ARM64 artifact | P1、P2、私有 remote/免费额度路径 | 手动工作流、ARM64 IPA artifact、日志留存已验证；保持 `$0` 预算保护和不签名构建；最新验证以 Run #25 为准 | `BUILD_AND_RUNNERS.md` 与 Actions run/artifact；不得发生超额收费 |
| P4 | 逐模块建立 commonMain/androidMain/iosMain 边界 | P2 | 进行中：新增 `:shared-core`，配置 Android、iOS ARM64 和 Simulator ARM64；commonMain 共享模型/HTTP，Android 用 Ktor OkHttp，Apple 用 Darwin；TLS 校验采用系统默认 | shared-core simulator tests 与 ARM64 framework build |
| P5 | 复用原版主题、图标资源和通用 Compose 组件 | P2、P4 | `CardGroup` 与纯 Compose Material 3 Expressive color helpers 已迁入 commonMain；其余页面/资源待迁移与许可核验 | 原版页面截图对照、资源许可证记录 |
| P6 | 保留 BetterText 完整能力并完成流式文本渲染 | P2、P4 | 未开始 | Markdown/GFM、LaTeX、高亮、选择和长流测试 |
| P7 | 完成聊天核心与多轮消息树 | P4、P6 | 进行中：已加入可序列化消息/分支模型、增量文本与推理更新、SSE parser、OpenAI Chat Completions 流式传输和工具事件；尚未接入页面、持久化或 Keychain，也未完成多 Provider | 新增 KMP tests、后续真实 Provider API 与 iPad 测试；完整聊天仍未完成 |
| P8 | 数据库、恢复和 Android 历史导入 | P4、P7 | 未开始 | schema 测试、导入/恢复和中断恢复结果 |
| P9 | Provider、OAuth、模型与助手设置 | P4、P7 | 未开始 | 原版配置场景逐项运行通过 |
| P10 | 附件、文档、图像、搜索、语音和媒体生成 | P2、P4、平台桥接 | 未开始 | 每类输入/输出和权限真机验收 |
| P11 | MCP、Agent、Skills、Workspace、Git、SSH、Terminal、Shell | P4、P7、P9、权限设计 | 未开始 | 每个工具的安全边界、错误恢复和平台替代验收 |
| P12 | iPad 双栏、多窗口、键盘/触控板、VoiceOver | P2、P5、P7 | 未开始 | 指定设备和窗口尺寸测试记录 |
| P13 | 全量自动化测试、真实 API/局域网、安装和交付 | P3–P12 | 未开始 | 测试报告、已知问题、ARM64 IPA、Sideloadly 安装记录 |

## 重要验收约束

- 所有真实服务测试使用测试账户或用户配置，不把 API Key 写进日志、Git、工作流 YAML 或构建产物。
- 首轮兼容性工作流只验证构建链路；它不代表聊天、Provider 或平台功能完成。
- macOS Runner 架构是构建主机选择；iOS 真机产物目标仍固定为 `iosArm64` / ARM64。
- 公开分发和签名不是此阶段允许的动作；不得创建 public remote 或上传源码。
