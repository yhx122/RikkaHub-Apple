# 工程实施任务与依赖

此表用于跟踪正式移植，不改变已批准的完整功能范围。阶段节点用于降低风险和尽早获得真实可用能力；不是单独 Lite/MVP 发布计划。

最新验收优先于历史阶段描述。P2–P5 的编译阻塞已在 #32（81fbfd1）解除，26 项模拟器测试全过，聊天切片 IPA 已下载。P7-schema 后续 e040bfa 仅 JVM 验证。下一步关注真实服务、设备、原版导入和渲染接入。

2026-12-27 进度：当前集成 shared JVM suite 114/114 通过。新增 Android backup attachment resolver→capsule exporter/importer round-trip、conversation draft 持久化、OAuth PKCE/授权 URL/token exchange/state callback coordinator、allowlist Function Tool Registry、document attachment builder/staged store bridge、消息 model/branch/usage UI helper。#35 已对 `1cc4cf0` 派发至免费 `macos-26`；该 run 不含后续 `e6fbc70` staged bridge。桥接提交待推送并纳入下一批 ARM64 验收。#33 是旧 HEAD 成功，#34 是旧 HEAD 取消。

| ID | 任务 | 依赖 | 当前状态 | 完成证据 |
|---|---|---|---|---|
| P0 | 导入源码、保留许可证、建立映射和本地 Git | 用户批准 | 完成；仓库级 author 已配置，private remote 已建立并推送 | `BASELINE.md`、`SOURCE_MAP.csv`、`51c578d`、`c1b81ca` |
| P1 | 决定 Intel Runner/Xcode/Kotlin 工具链路线 | P0 | 完成：方案 A | 用户决定 + 官方兼容矩阵记录 |
| P2 | 接入 KMP/CMP plugin、iOS target、Xcode app integration | P1 | 基础链路与 #33 已验证到 `0dd9e6e`；#34 已取消；当前 HEAD 未 Native 编译 | #25 真机启动、#32/#33 云构建；当前 HEAD 待 iOS Simulator、Framework、Xcode 复验 |
| P3 | 建立手动 GitHub Actions 工作流、缓存、日志和 ARM64 artifact | P1、P2、remote/免费额度路径 | #33 ARM64 IPA/test report 已验证；#34 取消前使用约 4 分钟 Runner。当前代码批次待推送后只触发一次免费 ARM64 run，不启用付费服务 | `BUILD_AND_RUNNERS.md` Run #32/#33/#34 记录 |
| P4 | 逐模块建立 commonMain/androidMain/iosMain 边界 | P2 | shared-core 已含多会话库、Android capsule exporter/importer/显式 backup attachment resolver、原生 Provider Function Calling、allowlist execution registry、assistant config patch、文档附件构建与 OAuth；独立 JVM 114/114 通过。iOS Foundation/Security/CommonCrypto adapter 未 Native 验证 | 本轮 JVM 报告；需 iOS Simulator test 和 ARM64 framework link |
| P5 | 复用原版主题、图标资源和通用 Compose 组件 | P2、P4 | 原版 `CardGroup`、颜色辅助实现已迁入，CMP theme 与 GFM/高亮/选择 renderer 已接入；#32 只证明旧提交真机基础显示。当前 UI 编译与设备交互待验证；视觉资源许可清单仍未完成 | 当前目标编译、原版组件截图对照、资源许可证记录 |
| P6 | 保留 BetterText 完整能力并完成流式文本渲染 | P2、P4 | 部分实现：CMP Markdown 0.43.0 提供 GFM、语法高亮、选择容器；消息复制和 fenced code 边界有测试。LaTeX/原版 BetterText 适配、表格交互、增量性能和设备验证待做 | iOS 编译、验证 KMP LaTeX renderer 兼容性、长流和设备测试 |
| P7 | 完成聊天核心与多轮消息树 | P4、P6 | 部分实现：多会话库 CRUD、标题搜索/重命名/删除确认、分支切换与精确位置、草稿持久化及 JSON 恢复已有；JVM 覆盖旧快照草稿默认值、消息树与流状态。真实 API 和设备恢复待验收 | Native 模拟器测试、真实 Provider API、多轮切换和 iPad 真机验收 |
| P8 | 数据库、恢复和 Android 历史导入 | P4、P7 | 部分实现：会话 JSON 持久化、坏快照保护/旧 primary 恢复；Android capsule exporter/importer 保留所有 alternatives 和未知 JSON；显式 backup path resolver 已接到 round-trip adapter。iOS store 需 Native 验证；尚未连接 Room 或导入 UI | 114/114 JVM suite；需 iOS Native、repository/Room integration、导入 UI 与设备验收 |
| P9 | Provider、OAuth、模型与助手设置 | P4、P7 | 部分实现：多 Provider、OpenAI Compatible/Anthropic/Gemini transport、发现、分页、原生 Function Calling 和 allowlist registry 有测试；assistant snapshot patch 已测试。PKCE 平台 crypto、授权 URL、auth-code/refresh exchange、callback state parser 和注入 secure-store coordinator 已有 114/114 JVM 验证；平台浏览器/回调 UI、真实服务和 Native 验证待做 | iOS Native 编译、OAuth platform UI/redirect delivery、Provider CRUD/错误恢复、真实 API/iPad 测试 |
| P10 | 附件、文档、图像、搜索、语音和媒体生成 | P2、P4、平台桥接 | 部分实现：capsule attachment store/export 和 Android backup 附件路径解析已有 round-trip；纯文本/Markdown/JSON/XML/YAML importer 具 MIME allowlist、1 MiB 上限、严格 UTF-8 校验；validated bytes 可 stage 到 capsule store 并返回重写后的 `ChatPart.Document` transaction。图片/文档 picker UI、OCR、联网搜索、语音/TTS、媒体生成未开始 | 本轮 114/114 suite；需 UIKit picker、文件大小/MIME/权限与 iPad 设备验收 |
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
