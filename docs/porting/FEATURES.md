# 功能范围与实施状态

**范围决定：原版实际存在的普通用户与高级功能均保留在目标中。** 移植阶段按依赖顺序推进；阶段里程碑不构成 Lite/MVP 交付。尚未从源码确认的用户清单项标为“待源码定位”，不会据此臆造原版实现。

| 功能组 | 范围 | 源码线索 | 当前移植状态 |
|---|---|---|---|
| 聊天、消息树、分支、重新生成、停止生成、流式处理 | 保留 | `app/`、`ai/`；`Conversation.kt`、`ConversationSession.kt`、`ChatService` | 已接入多会话创建、按标题搜索、重命名、删除确认、切换、消息树及所选分支恢复。草稿按会话仅驻内存。JVM 覆盖库往返，尚待设备重启、流式切换和大历史性能验收。 |
| 多 Provider、多模型、认证与 OAuth | 保留 | `ai/`、`oauth/`、`app/` | OpenAI Compatible、Anthropic Messages 和 Gemini 原生 SSE 均接入配置页和聊天路由，支持保存前发现模型及原生分页。PKCE S256 helper 与 Android SecureRandom/MessageDigest、Apple Security/CommonCrypto adapters 已添加；OAuth authorization URL、auth-code/refresh exchange、callback state parser、one-shot flow coordinator 和注入式 secure-store 接口均有 JVM 测试。浏览器/deep-link 平台交付、Native 编译与真实服务待做。 |
| 多助手、提示词、记忆、注入和配置快照 | 保留 | `app/`；`Assistant.kt`、`ConversationConfig.kt` | 已有保留完整 envelope/nested unknown fields 的 JSON snapshot 和类型化部分更新 API；尚未接入助手 CRUD/配置 UI、内存/注入、skills 和数据仓库。 |
| Markdown、LaTeX、代码高亮、推理和选择能力 | 保留，BetterText 核心能力不可降级 | `app/`；BetterText Gradle catalog entries | 聊天正文接入 CMP Markdown 0.43.0 的 GFM、语法高亮和选择容器；消息文本复制保留 Markdown 原文和原版分隔语义。消息标题使用记录模型名、分支位置可见，链接限制协议且不自动加载图片。LaTeX/原版 BetterText 适配、长文增量渲染和设备验收待做。 |
| 图片、文档、OCR、附件和文件处理 | 保留 | `document/`、`app/`、`mediagen/` | 已有 Android conversation capsule 附件导出/导入、显式 backup path resolver→export/import round-trip 与 iOS staged file store；纯文本/Markdown/JSON/XML/YAML importer 具 MIME allowlist、1 MiB 限制和严格 UTF-8 解码，校验通过的数据可暂存为 capsule 附件并获得重写后的 `ChatPart.Document` URI。完整图片/文档选择、OCR、媒体处理调用链和 UI 尚未移植。 |
| 联网搜索、网页读取 | 保留 | `search/`、`web/` | 尚未移植 |
| 语音输入、TTS | 保留 | `speech/` | 尚未移植 |
| 图片/视频生成及其他媒体功能 | 保留 | `mediagen/`、`app/` | 尚未移植 |
| Function Calling | 保留 | `ai/`、`app/`；需按实际调用链逐项映射 | OpenAI-compatible 工具协议已有基础；Anthropic/Gemini 原生 tool schema、历史 tool call/result 编码与流式调用事件有 JVM 覆盖。新增显式 allowlist FunctionToolRegistry：按工具名路由、拒绝未知名/非对象参数/handler 异常，不执行任意脚本。Agent 执行与用户权限循环仍未完成。 |
| Agent 自主执行 | 保留；执行循环与权限/平台能力适配分层 | `app/`、`workspace/`、工具调用代码待定位 | 尚未移植；实际存在性和边界待源码定位 |
| MCP 客户端与服务器管理 | 保留 | `mcp` Gradle dependency、`app/` | 尚未移植 |
| Skills 技能系统 | 保留 | `app/` 配置和工具链待定位 | 尚未移植；源码位置待定位 |
| SSH、Terminal、Shell、Git、Workspace、文件编辑 | 保留 | `terminal/`、`workspace/`、`app/` | 尚未移植；需适配 iOS 沙盒和进程边界 |
| 备份、恢复、知识库和自动化任务 | 保留 | `app/`、`document/`、`workspace/`；待逐项定位 | Apple 会话库首次加载旧 primary 快照时保留原文件并建立新库，损坏数据拒绝覆盖。Android Room 行只读校验，未连库。全量导入、导出、恢复、知识库和自动化待做。 |
| iPad 导航、多窗口、窗口尺寸及 Apple 系统交互 | 为 Apple 新增适配 | 新增 CMP/SwiftUI/UIKit 层 | 宽屏双列及窄屏布局均提供会话历史入口。独立窗口状态、Stage Manager、快捷键、触控板与 VoiceOver 待验收。 |

## 功能状态定义

- **尚未实现**：没有可用的 iOS/CMP 实现。
- **部分实现**：仅有一部分用户场景可用，缺失项必须列明。
- **实现完成**：该功能的批准范围内场景具备真实实现。
- **编译验证通过**：指定版本和目标构建成功，附构建日志。
- **自动化测试通过**：相关协议、持久化、工具流程等测试通过。
- **真机验证通过**：指定 iPhone/iPad 真实设备和实际服务通过。

编译通过不自动推进任何功能状态。删除、降级或以模拟数据替代都必须先取得用户决定。

## Agent 与 Function Calling 边界

Function Calling 描述一次或多次模型工具请求、工具执行结果及回传。Agent 还需管理跨轮任务状态、执行步骤、失败恢复和权限策略。两者使用同一工具协议时仍须分别记录实现和验收；iOS 文件、网络、Shell 等能力由平台执行适配器约束，不能由模型响应直接绕过权限边界。
