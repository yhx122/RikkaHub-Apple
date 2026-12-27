# 功能范围与实施状态

**范围决定：原版实际存在的普通用户与高级功能均保留在目标中。** 移植阶段按依赖顺序推进；阶段里程碑不构成 Lite/MVP 交付。尚未从源码确认的用户清单项标为“待源码定位”，不会据此臆造原版实现。

| 功能组 | 范围 | 源码线索 | 当前移植状态 |
|---|---|---|---|
| 聊天、消息树、分支、重新生成、停止生成、流式处理 | 保留 | `app/`、`ai/`；`Conversation.kt`、`ConversationSession.kt`、`ChatService` | 已接入多会话创建、按标题搜索、重命名、删除确认、切换、消息树及所选分支恢复。草稿按会话仅驻内存。JVM 覆盖库往返，尚待设备重启、流式切换和大历史性能验收。 |
| 多 Provider、多模型、认证与 OAuth | 保留 | `ai/`、`oauth/`、`app/` | OpenAI Compatible、Anthropic Messages 和 Gemini 原生 SSE 均接入配置页和聊天路由，支持保存前发现模型及原生分页。PKCE S256 helper 与 Android SecureRandom/MessageDigest、Apple Security/CommonCrypto adapters 已添加；OAuth authorization URL、auth-code/refresh exchange、callback state parser、one-shot flow coordinator 和注入式 secure-store 接口均有 JVM 测试。浏览器/deep-link 平台交付、Native 编译与真实服务待做。 |
| 多助手、提示词、记忆、注入和配置快照 | 保留 | `app/`；`Assistant.kt`、`ConversationConfig.kt` | 已有保留完整 envelope/nested unknown fields 的 JSON snapshot 和类型化部分更新 API；尚未接入助手 CRUD/配置 UI、内存/注入、skills 和数据仓库。 |
| Markdown、LaTeX、代码高亮、推理和选择能力 | 保留，BetterText 核心能力不可降级 | `app/`；BetterText Gradle catalog entries | 聊天正文接入 CMP Markdown 0.43.0 的 GFM、语法高亮和选择容器；消息文本复制保留 Markdown 原文和原版分隔语义。消息标题使用记录模型名、分支位置可见，链接限制协议且不自动加载图片。原版公式规则确认：inline `$…$` 与 block `$$…$$` 在设置启用时分别调用 `LatexInline.cached`/`LatexBlock`；shared `ChatMarkdown` 暂无 math callback。Orcex 0.5.0 有 iOS Compose target/Apache-2.0 发布证据，但 Kotlin 2.5/CMP 1.13 兼容性和编译待验证；未接入。 |
| 图片、文档、OCR、附件和文件处理 | 保留 | `document/`、`app/`、`mediagen/` | 已有 Android conversation capsule 附件导出/导入、显式 backup path resolver→export/import round-trip 与 iOS staged file store；纯文本/Markdown/JSON/XML/YAML importer 具 MIME allowlist、1 MiB 限制和严格 UTF-8 解码，校验通过的数据可暂存为 capsule 附件并获得重写后的 `ChatPart.Document` URI。完整图片/文档选择、OCR、媒体处理调用链和 UI 尚未移植。 |
| 联网搜索、网页读取 | 保留 | `search/`、`web/` | shared-core 已新增 Exa provider 的 Ktor search 与 scrape adapter，覆盖 Android Exa query/domain/date/age options、answer/items/images 与 scraped metadata；MockEngine tests 已添加但本地 JVM lane 尚未执行。其余 Android SearchService providers、实际工具调用、设置 UI 和网页读取仍未接入。 |
| 语音输入、TTS | 保留 | `speech/` | 尚未移植 |
| 图片/视频生成及其他媒体功能 | 保留 | `mediagen/`、`app/` | 尚未移植 |
| Function Calling | 保留 | `ai/`、`app/`；需按实际调用链逐项映射 | OpenAI-compatible 工具协议已有基础；Anthropic/Gemini 原生 tool schema、历史 tool call/result 编码与流式调用事件有 JVM 覆盖。新增显式 allowlist FunctionToolRegistry：按工具名路由、拒绝未知名/非对象参数/handler 异常，不执行任意脚本。Agent 执行与用户权限循环仍未完成。 |
| Agent 自主执行 | 保留；执行循环与权限/平台能力适配分层 | `app/`、`workspace/`、工具调用代码待定位 | 尚未移植；实际存在性和边界待源码定位 |
| MCP 客户端与服务器管理 | 保留 | `mcp` Gradle dependency、`app/` | shared-core 已有显式 MCP session/authorization boundary 到 FunctionToolRegistry 的适配契约和 JVM tests；连接状态机、OAuth、server CRUD、平台授权 UI、资源内容落地和实际客户端仍未移植。 |
| Skills 技能系统 | 保留 | Android `data/skills/SkillFrontmatterParser.kt`、`SkillValidator.kt`；shared `skills/SkillFrontmatter.kt` | shared-core 有 SKILL.md scalar YAML frontmatter parser 和 Android name/path validation；支持 folded description、compatibility、引用字符串、duplicate key 拒绝及 extra scalar metadata 保留。文件存储/导入、启用配置、Skills/Agent 执行与 UI 尚未移植。 |
| SSH、Terminal、Shell、Git、Workspace、文件编辑 | 保留 | `terminal/`、`workspace/`、`app/` | 尚未移植；需适配 iOS 沙盒和进程边界 |
| 备份、恢复、知识库和自动化任务 | 保留 | `app/`、`document/`、`workspace/`；待逐项定位 | Apple 会话库首次加载旧 primary 快照时保留原文件并建立新库，损坏数据拒绝覆盖。Android Room 行只读校验，未连库；capsule unknown row fields 以原字段名 round-trip，不泄漏内部包装字段。shared-core 支持批量导入已转换会话：保留现有 ID 冲突、一次持久化、附件 commit/rollback 和 active selection。Room 解析接线与导入 UI 尚未做。 |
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

## 2026-12-27 实现状态更新

- **附件/导入**：Android backup capsule 的 attachment resolver→exporter→importer round-trip 已有 JVM 测试；文档附件支持受限 MIME 与严格 UTF-8 导入、stage 并生成消息 part；shared composer 已接入 Android OpenDocument 与 iOS document picker。图片按 MIME 成 `ChatPart.Image`，HEIF/AVIF 按真实 `ftyp` brands 检查；图片预览和三种 Provider transport 已接入 Android/iOS 本地 resolver，限定 app-private 根目录与 24 MiB 上限。文本附件 common resolver 通过 OpenAI/Anthropic/Gemini wire tests，Android/iOS bounded readers 和 root injection 已实现，限 1 MiB。新增 PDF/DOCX/PPTX/EPUB parser adapter contract、typed unavailable/failure、bounded input/output 和文件名标签测试；实际格式 parser 尚未接入。KitePDF 0.15.0 具 Kotlin 2.5.0/iOS targets 发布证据，但当前环境 Maven DNS 不可用，依赖/编译未验证且未添加。OCR、搜索、语音/TTS、媒体生成仍待做。状态：部分实现，Native 编译和真机未验证。
- **聊天/持久化**：多会话 CRUD、消息树、per-session 草稿逻辑和消息分支选择已有共享实现及测试；附件 picker 已接入 composer；可搜索、置顶优先和日期分组历史列表已接入会话弹窗，并支持 pin/unpin、rename、delete 和 VoiceOver 选中/操作语义。状态：部分实现，iPad UI/数据库接入/设备持久化未验证。
- **Provider/Function Calling**：OpenAI-compatible、Anthropic、Gemini、模型发现、OAuth 交换逻辑及 allowlist 工具执行器均有共享测试；聊天 session 现可有限轮 dispatch 注册工具并回送结果；本地图片和受支持的文本附件 resolver 已接入 Android/iOS root。shared conversation config 现在保留 Android OFF/AUTO/LOW/MEDIUM/HIGH/XHIGH/MAX reasoning level，旧 `reasoningEnabled` 布尔快照兼容读入；OpenAI `reasoning_effort`、Anthropic `thinking`/`output_config.effort`、Gemini `thinkingConfig` 具 wire tests。聊天面板已接入七档推理选择，更新 `ConversationConfig` 后由现有 library snapshot collector 持久化；生成期间禁用，失败使用统一会话保存错误提示。状态：部分实现，Provider CRUD/模型选择、平台 OAuth redirect 真机验证、完整文档解析、真实 API 和 Native 编译未完成。
- **BetterText**：现有 CMP Markdown renderer 的 GFM/高亮/选择功能保留；代码块显示语言标题与复制控件。原版 LaTeX 使用 `$…$` inline、`$$…$$` block，并由 display setting 控制。shared CMP Markdown 0.43 `MarkdownComponents` 没有 math callback；Orcex 0.5.0 宣称有 iOS CMP renderer，但 Kotlin 2.5/CMP 1.13 兼容性与本地构建未证实。公式目前未渲染，仍未完成。
- **CI**：#35 在旧提交 `1cc4cf0` 的 iOS Native 编译失败；当前修复待新的 ARM64 macOS run。141 项 JVM 测试通过不代表 Compose、Native 或真机通过。
