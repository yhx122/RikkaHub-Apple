# 工程实施任务与依赖

此表用于跟踪正式移植，不改变已批准的完整功能范围。阶段节点用于降低风险和尽早获得真实可用能力；不是单独 Lite/MVP 发布计划。

最新验收优先于历史阶段描述。P2–P5 的编译阻塞已在 #32（81fbfd1）解除，26 项模拟器测试全过，聊天切片 IPA 已下载。P7-schema 后续 e040bfa 仅 JVM 验证。下一步关注真实服务、设备、原版导入和渲染接入。

2026-12-27 本机进度：HEAD `0dd9e6e` 已包含多会话库/搜索/草稿、Anthropic/Gemini transport 和模型分页发现、原版 conversation JSON 导入校验、CMP GFM renderer。独立 JVM 工程对当前源码运行 58/58 通过；Actions #33 与远端 HEAD 因 DNS 不可用未核验，Apple 构建状态不能从 #32 外推。细节见 HANDOFF.md 和 IMPLEMENTATION_LOG.md 末尾。

| ID | 任务 | 依赖 | 当前状态 | 完成证据 |
|---|---|---|---|---|
| P0 | 导入源码、保留许可证、建立映射和本地 Git | 用户批准 | 完成；仓库级 author 已配置，private remote 已建立并推送 | `BASELINE.md`、`SOURCE_MAP.csv`、`51c578d`、`c1b81ca` |
| P1 | 决定 Intel Runner/Xcode/Kotlin 工具链路线 | P0 | 完成：方案 A | 用户决定 + 官方兼容矩阵记录 |
| P2 | 接入 KMP/CMP plugin、iOS target、Xcode app integration | P1 | 基础链路已由 Run #32 验证；Run #25 旧 IPA 真机启动也已确认。HEAD `0dd9e6e` 之后的 Native 编译状态未知，因 Actions #33 无法在线查询 | 旧版 Run #25/#32 证据；当前代码待 iOS Simulator、Framework、Xcode 复验 |
| P3 | 建立手动 GitHub Actions 工作流、缓存、日志和 ARM64 artifact | P1、P2、私有 remote/免费额度路径 | 手动 workflow、缓存和 #32 ARM64 IPA artifact 已验证；当前远端/Actions #33 无法查询。预算设置未更改，不启用付费 | `BUILD_AND_RUNNERS.md` Run #32 及本机网络限制记录 |
| P4 | 逐模块建立 commonMain/androidMain/iosMain 边界 | P2 | shared-core 已含聊天、多会话库、只读原版 JSON importer、OpenAI Compatible/Anthropic/Gemini transports 与模型发现；当前 JVM 全套 58/58 通过，iOS Native 编译待验证 | 本轮 JVM 报告；需 iOS Simulator test 和 ARM64 framework link |
| P5 | 复用原版主题、图标资源和通用 Compose 组件 | P2、P4 | 原版 `CardGroup`、颜色辅助实现已迁入，CMP theme 与 GFM/高亮/选择 renderer 已接入；#32 只证明旧提交真机基础显示。当前 UI 编译与设备交互待验证；视觉资源许可清单仍未完成 | 当前目标编译、原版组件截图对照、资源许可证记录 |
| P6 | 保留 BetterText 完整能力并完成流式文本渲染 | P2、P4 | 部分实现：CMP Markdown 0.43.0 已接入 GFM、语法高亮和选择容器；流式 fenced code 分段有 JVM 覆盖。BetterText v0.1.6 的 common/iOS variant 在本机无缓存元数据，未能核实；当前 KMP Markdown 无已验证 LaTeX companion。原版适配、LaTeX、表格交互、增量性能和设备验证待做 | iOS 编译、确认可用 KMP LaTeX renderer、长流和设备测试 |
| P7 | 完成聊天核心与多轮消息树 | P4、P6 | 部分实现：多会话库 CRUD、标题搜索/重命名/删除确认、会话切换与 JSON 恢复已接入；消息树、分支、草稿和流式状态已有 JVM 覆盖。草稿仅驻内存；真实 API、多轮切换和设备恢复待验收 | Native 模拟器测试、真实 Provider API、多轮和 iPad 真机验收 |
| P8 | 数据库、恢复和 Android 历史导入 | P4、P7 | 部分实现：会话库 JSON 持久化、坏快照保护及旧 primary 备份恢复；原版 Conversation / MessageNode 导入 JSON 有只读校验器与测试。无损会话导入还需所有分支引用的附件内容、路径映射和原子写入；方案见 `CONVERSATION_IMPORT_CONTRACT.md`。未连接 Room 或导入 UI | 附件 capsule、路径迁移、repository round-trip、失败恢复和设备验收 |
| P9 | Provider、OAuth、模型与助手设置 | P4、P7 | 部分实现：多 Provider profile/Keychain、OpenAI Compatible + Anthropic Messages + Gemini SSE、模型发现与原生分页已接入；MockEngine 验证 Anthropic cached usage 和 Gemini thought/text 顺序。OAuth、真实服务、助手配置 UI 待做 | iOS Native 编译、Provider CRUD/错误恢复、真实 API/iPad 测试 |
| P10 | 附件、文档、图像、搜索、语音和媒体生成 | P2、P4、平台桥接 | 未开始 | 每类输入/输出和权限真机验收 |
| P11 | MCP、Agent、Skills、Workspace、Git、SSH、Terminal、Shell | P4、P7、P9、权限设计 | 未开始 | 每个工具的安全边界、错误恢复和平台替代验收 |
| P12 | iPad 双栏、多窗口、键盘/触控板、VoiceOver | P2、P5、P7 | 未开始 | 指定设备和窗口尺寸测试记录 |
| P13 | 全量自动化测试、真实 API/局域网、安装和交付 | P3–P12 | 未开始 | 测试报告、已知问题、ARM64 IPA、Sideloadly 安装记录 |

## 重要验收约束

- 所有真实服务测试使用测试账户或用户配置，不把 API Key 写进日志、Git、工作流 YAML 或构建产物。
- 首轮兼容性工作流只验证构建链路；它不代表聊天、Provider 或平台功能完成。
- macOS Runner 架构是构建主机选择；iOS 真机产物目标仍固定为 `iosArm64` / ARM64。
- 公开分发和签名不是此阶段允许的动作；不得创建 public remote 或上传源码。

## 3af9426 后续任务（优先于上表历史构建状态）

| 任务 | 负责人和范围 | 依赖及验收 | 状态 |
|---|---|---|---|
| P4-URL | Luna host，ProviderProfileRepository 及测试 | #29，合法 URL 可保存，拒绝无主机和内嵌凭据 | ae02343 源码，CI 见 BUILD_AND_RUNNERS |
| P7-branch | Luna models，MessageNodeOperations 及测试 | P4，更新保留分支和后续节点 | ae02343 源码，未接入 UI |
| P6-text | Luna rich，richtext 包和测试 | P5，预览截断及引用判断 | ae02343 源码，待接入 |
| P3-public | 调度者，发布与 CI | BLOCKERS 全部通过 | 阻塞，维持私有 |
| P7-schema | 待分配，独占消息模型 | 原版 Conversation、UIMessagePart 夹具，往返保留未知字段 | 待做，不改现有快照 |
| P6-render | 待分配，shared-ui richtext | 核验 BetterText KMP 依赖，流式文本、链接、公式和选择测试 | 待做 |

### P6-render 路线（基于 Android 源码静态核查）

- 版本在 `gradle/libs.versions.toml`：BetterText BOM `v0.1.6`；Android app 通过 BOM 引入 `text`、`markdown`、`latex`、`highlight` 四个模块。
- 先核验这些版本是否发布 common/iOS variants；当前 Android catalog 和源码不能证明 Apple target 可解析或 API 可用，不先加 shared-ui 依赖。
- renderer 入口是 `ui/components/richtext/Markdown.kt` 的 `MarkdownBlock`；`MaterialMarkdown.kt` 负责 Material block/inline 映射，`MarkdownWeb.kt` 是独立 WebView 预览路径。
- Markdown 还依赖 `HighlightCodeBlock.kt` / `CodeHighlightText.kt`、`MathBlock.kt` 和 `SelectableContent.kt`；按 text → markdown → LaTeX/highlight → selection 分层迁移并逐层编译。
- 适配点：`citationWidget`、workspace 图片 URL 解析、表格复制/展示和 Android workspace/Coil 资源加载；为 Apple 定义窄平台边界，不复制 Android 实现。
- 验收覆盖分块与流式 Markdown、GFM 链接/表格、公式、高亮、长文选择及平台图片；依赖缺少 iOS variant 时先记录证据和替代方案，再更新状态。

### P7-schema 第一批

Luna models 已按原版 MessageNodeEntity 和 UIMessage 完成只读节点行结构校验，6 项 JVM 测试通过。下一步用脱敏的上游导出夹具验证完整 JSON 兼容性，并映射 ConversationEntity。尚无数据库连接、写入或恢复入口。
