# 功能范围与实施状态

## 当前稳定批次（2027-01-02，`8ac69d9`）

- Agent 多步工具批次先写入消息树；每个已完成工具结果立即进入 conversation history。执行前持久化“结果可能不确定”标记，取消或进程重启后跳过可能已产生副作用的调用，并继续把全部结果交回模型。聊天消息显示针对当前工具批次的继续执行按钮，防止重复展示在历史消息。
- Android 会话 capsule 导出现在写出新设置的 favorite 节点，即使源 Android 节点没有旧 `isFavorite` 扩展字段。Skills 开关为 VoiceOver 增加技能名、下一个操作和启用状态播报；MCP 过期资源读取、AgentLoop 混合审批/结果恢复增加回归覆盖。
- 共享 JVM `shared-core` 521/521、AI 315/315 通过；`:shared-core:compileAndroidMain` 与 `:shared-ui:compileAndroidMain` 通过。#90 对旧 SHA `c584700` 的五路 Apple 验证全通过；#91 对 `8ac69d9` 已派发，五个 Job 排队，当前 SHA 尚无 Apple 验证。

## 最新功能批次（2027-01-01）

- Apple 构建发现并修复 Skill 平台存储 common source 中 JVM-only `toSortedMap()`；改为通用排序迭代，新增稳定资源路径 JSON 顺序测试。Android CMP compile 通过，Apple 修复后的新 SHA 仍待验证。
- MCP HTTP 404 表示缓存 session 过期时，tools/resources/prompts 的幂等操作会销毁旧 session、重新初始化并只重试一次；有副作用的 tools/call 不自动重试。Settings backup restore payload 现在保留原版九类默认模型与 favorites 偏好。
- Provider 历史工具映射测试补强 Anthropic/Gemini 的工具名称和逐项结果 payload；OpenAI-compatible 已有 ID 与结果内容覆盖，无生产代码变化。
- 共享 JVM 此前 **487/487** 通过，`:shared-ui:compileAndroidMain` 通过；新增 PlatformSkillStore common test 还需 Apple Simulator 验证。

- Agent 工具执行恢复增加回归：一个获批调用完成并持久化后，下一个调用被取消时，恢复会保留首个结果、只重跑未完成调用，并继续将两项结果交回模型。
- Skills 的 Agent 上下文现在提供有界、XML 转义的已导入资源路径索引；启用的 Skill 可按已导入相对路径实际读取附属 references/examples，未启用内容不曝光。
- MCP 资源及提示请求覆盖服务器凭据变更：缓存会话失效、重新初始化并使用新凭据。
- Android full-backup 会话 UUID 按 UUID 大小写无关身份检查重复；冲突在附件暂存前失败，避免重复 stage 副作用。
- JVM **485/485** 通过，Android CMP 编译通过。以上新改动尚未通过 Apple ARM64；#81 是旧 SHA 的失败结果，不计入当前 tip。

## 最新功能批次（2027-01-01）

- **本轮功能集成：** 搜索工具接入 20 个原版服务：Exa、Brave、Tavily、Kimi、SearXNG、Serper、Bing、智谱、DeepSeek、Doubao、Bocha、Firecrawl、Jina、LinkUp、Metaso、Ollama、Perplexity、Tinyfish、RikkaHub 与 Grok。Grok 采用原版 xAI Responses API，设置可编辑模型/端点/提示词并用 Keychain 保存密钥；调用 web_search/x_search、映射 URL citations，不提供 scrape。Provider 新增 OpenAI Responses 协议，支持流式 text/reasoning/function calls/usage，profile 路由和模型发现接入。助手 Mode Injection/Lorebook 支持多条目 CRUD、助手绑定并进入真实请求；Skills 支持文件/目录导入；MCP 支持限长文本资源复制和安全展示 401 授权提示。当前共享回归 **472/472**，`:shared-ui:compileAndroidMain` 通过。#78 对 `d8dd3e1` 的共享测试通过，四个 Apple job 仍排队；#79 对 `922cce6` 等待 #78 结束。本段代码未提交，Apple 未验证。

- **聊天/恢复：** 会话库保存 last-known-good 多会话快照；损坏快照恢复优先用完整备份，旧 `primary` 作为兼容后备，并保留损坏原件。历史列表可以按更新时间或创建时间排序，置顶仍优先。
- **Provider：** Gemini chat 和模型发现优先使用 OAuth Bearer，401 时刷新并仅重试一次；Provider 编辑页未保存的 API Key 草稿可直接用于模型发现，空草稿回退到已存凭据。
- **MCP/导入：** SSE 广告的相对消息地址限制在配置服务器同源，避免认证头泄漏；Android 3.4.1 备份设置导入现在包含 MCP 配置，重复 ID/请求头/凭据冲突受阻，写入失败回滚。
- **验证：** `:shared-core:testAndroidHostTest` 374/374、MCP 相关定向测试 30/30、`:shared-ui:compileAndroidMain` 通过。#68 的 iOS Simulator core/UI tests 与 Release ARM64 Framework 通过；Swift App 编译修复等待新 Apple run。#70 正验证 `790aa69`。

## 最新功能状态增量（2026-12-31）

- **当前冲刺增量：** iOS 附件聊天新增 PDFKit 有界文本提取和图片系统分享/保存；Agent Skills 改为目录摘要加按需 `use_skill` 白名单；助手记忆支持本机 Markdown 文件 CRUD、聊天 profile/preferences 注入与版本化 memory tools（自动后台整理、Android Room 迁入仍未完成）；Function Calling 对每轮超过 32 个调用的整批响应在执行前拒绝，并限制工具参数/结果大小；iPhone 窄屏工具栏可横向访问。shared JVM harness **495/495**、Android shared Compose 编译通过；iOS 原生路径尚无 Apple ARM64 结果。

- **当前验证批（2026-12-31）：** Provider 网页搜索设置可指定已配置服务优先项，默认仍按固定顺序选择；Android 会话导入投影保留模型名快照、token usage、生成时长与检查点；SKILL.md 文件上限在 common 验证器统一为 1 MiB。DOCX/PPTX/EPUB 附件上下文明确指出截断。Android/iOS 系统朗读先去除 code/math/image payload 并保留链接标签。共享 JVM harness **471/471** 与 `:shared-ui:compileAndroidMain` 通过；新增 Apple 原生路径待 ARM64 CI，#58 的两处 iOS compile 错误已修复。

- **本轮集成增量（2026-12-31）：** MCP 可分页列出 Resources 并查看有界文本内容；EPUB 沿 spine 顺序提取文本并进入 Provider 附件上下文，iOS/Android 文件读取仅对此格式放宽到 16 MiB；SearXNG 作为可选自托管搜索 provider，URL 与可选 Basic Auth 凭据经 CredentialVault 管理。共享 JVM harness 451/451、Android host 275/275、`:shared-ui:compileAndroidMain` 通过。以上实现尚未通过 Apple ARM64；#57 的 iOS 编译问题已修复，需新 workflow 验证。
- **附件后续增量（2026-12-31）：** DOCX 正文段落和 PPTX 按 presentation relationship 顺序提取已接入同一 Provider 附件路由；三类封装文档均受文件、条目和累计解压限制。当前共享 JVM harness 459/459、Android host 275/275、`:shared-ui:compileAndroidMain` 通过。新文档解析尚未通过 Apple ARM64 验证。
- **MCP 增量（2026-12-31）：** 服务器资源模板现在支持分页发现、模板变量编辑为具体 URI 和读取文本资源；binary 仍只报告存在，不把无界载荷复制到 UI。共享 JVM harness 461/461，Android host 275/275，CMP Android source compile 通过；Apple validation pending.

- 聊天：消息卡片现可收藏，收藏面板列出真实收藏快照，点击会打开对应会话并定位消息，也可取消收藏；复制全部后的按钮与无障碍反馈同步更新。fork 从目标用户/助手节点创建并持久化新会话，复用消息前缀和所选回答分支。收藏基于 Apple 快照，不声称已迁移 Android 独立 FavoriteEntity；fork 不复制附件文件。
- BetterText：多段 `<details>` 内容作为一个折叠块解析且保留后续源码偏移；新增流式 display math 展示。GFM、LaTeX、高亮整体仍需 Apple 原生编译/视觉验证。
- Apple 适配：iOS Settings 权限入口、附件 picker 的取消/添加数量及文档动作 VoiceOver 反馈、受限 app-owned 分享和常规文件播放检查已接入。iOS workflow 保留 Simulator tests、ARM64 Framework 和 Xcode Release `.app` 检查；当前阶段不生成 IPA。
- 后续增量：iOS Speech capture adapter 区分权限拒绝、recognizer unavailable 与识别失败，并覆盖等待授权时取消的竞态；聊天 composer 支持 Cmd/Ctrl+Enter 发送、Cmd/Ctrl+N 新建会话、Cmd/Ctrl+F 历史/搜索。助手设置可从已安装 skill 多选且保留未知快照项，Agent 只注入助手明确选择的已安装技能。OpenAI-compatible/Anthropic chat 与 discovery 有 401 refresh + 单次 retry tests；MCP 有限分页 tools/list 及 prompts/list/get。shared JVM **435/435**、Android shared Compose compile 通过；Apple Native/Xcode/设备仍待验证。

**范围决定：原版实际存在的普通用户与高级功能均保留在目标中。** 移植阶段按依赖顺序推进；阶段里程碑不构成 Lite/MVP 交付。尚未从源码确认的用户清单项标为“待源码定位”，不会据此臆造原版实现。

| 功能组 | 范围 | 源码线索 | 当前移植状态 |
|---|---|---|---|
| 聊天、消息树、分支、重新生成、停止生成、流式处理 | 保留 | `app/`、`ai/`；`Conversation.kt`、`ConversationSession.kt`、`ChatService` | 已接入多会话创建、按标题和全部消息分支内容搜索、重命名、删除确认、切换、消息树及所选分支恢复；消息分支导航含 VoiceOver 操作描述。最新纯文本用户消息可编辑并生成消息树新分支，保留旧问答分支；只有末尾 user→assistant 结构可编辑，含工具回合的消息仍不可编辑。草稿逐会话存入 conversation library snapshot，并处理流式快照与并发输入的写入合并。设备重启、流式切换和大历史性能验收待做。 |
| 多 Provider、多模型、认证与 OAuth | 保留 | `ai/`、`oauth/`、`app/` | OpenAI Compatible、OpenAI Responses、Anthropic Messages 和 Gemini 原生 SSE 均接入配置页和聊天路由。Responses 有独立请求转换、文本/图像/工具历史映射、SSE decoder 和 MockEngine transport tests。Provider editor 接入真实分页模型发现，未保存 API Key 草稿也可用于发现；网络错误给可恢复提示。OAuth access token 用于 OpenAI-compatible、Anthropic 和 Gemini chat/model discovery 的 Bearer 认证，401 自动刷新并单次重试。OAuth identity 更新会事务性清理旧令牌；用户可二次确认断开授权且保留 client secret 与配置。PKCE S256、auth-code/refresh exchange、state 校验、one-shot callback、token secure-store transaction 有 common tests；Apple Swift target 和真实 Provider/redirect 验证待 ARM64/设备验证。 |
| 多助手、提示词、记忆、注入和配置快照 | 保留 | `app/`；`Assistant.kt`、`ConversationConfig.kt` | 已有保留完整 envelope/nested unknown fields 的 JSON snapshot、类型化部分更新、助手 catalog CRUD/active selection repository 和 Android assistant→新会话默认配置映射；Root 已接入 CMP assistant editor 与持久化。Mode injection/Lorebook 已支持 Android wire JSON 往返、CRUD、助手绑定、触发与安全注入真实 Provider 请求；memory 与 Android 后台记忆整理仍未完整移植。 |
| Markdown、LaTeX、代码高亮、推理和选择能力 | 保留，BetterText 核心能力不可降级 | `app/`；BetterText Gradle catalog entries | 聊天正文接入 CMP Markdown 0.43.0 的 GFM、语法高亮和选择容器；消息文本复制保留 Markdown 原文和原版分隔语义，代码块复制控件无障碍名称带 fenced language，inline code 合法 HEX/RGB/RGBA 颜色展示随字体缩放且可读的色块。GFM inline `$…$`/block `$$…$$` 使用 Orcex 0.5.0 parser/layout/render API，并通过共享适配器覆盖行内与块级布局及解析失败源码回退；Android citation 格式支持可信 HTTPS 来源点击，旧 citation ID 显示来源域名但不虚构跳转目标；无效 citation 会被抑制。LaTeX 持久化开关默认开启。新增 common tests 尚待运行，Compose/Kotlin Native 实际编译仍待 ARM64 CI。 |
| 图片、文档、OCR、附件和文件处理 | 保留 | `document/`、`app/`、`mediagen/` | 已有 Android conversation capsule ZIP 导入审核 UI、批量导入与附件 staged commit/rollback；冲突会话默认取消并禁用选择，可全选可导入项；所选 capsule 显示分支文本有界预览，缺失引用附件和归档失败有 Android 重新导出/本地空间恢复提示。聊天附件可多选并在发送前移除；文档消息可经 Android FileProvider/iOS share sheet 打开或分享，URI 限定在 app-private attachment roots。Android full-backup ZIP 有界读取，可展示只读摘要并明确 SQLite/Room 仍未恢复。Native 编译、OCR 和 media generation 尚缺。 |
| 联网搜索、网页读取 | 保留 | `search/`、`web/` | shared-core 已有 Exa、Brave、Tavily、Kimi、SearXNG、Serper、Bing、智谱、DeepSeek、Doubao、Bocha、Firecrawl、Jina、LinkUp、Metaso、Ollama、Perplexity、Tinyfish、RikkaHub、Grok Ktor 适配器；已接入 Root 工具路由和对应 Keychain 设置，适配器有 MockEngine tests。原版剩余服务与 Custom JS 能力、真实服务账户验收仍未完成。 |
| 语音输入、TTS | 保留 | `speech/` | Android RecognizerIntent 与 iOS Speech capture 均接入 CMP composer；partial/final 会替换当前语音草稿后缀，取消保留原草稿，授权拒绝/识别不可用/识别失败分别给恢复反馈。Android TTS 与 iOS AVSpeechSynthesizer 已接入 assistant message 动作，支持停止与朗读速度调节，朗读文本会排除 code/math/image payload。Apple 原生编译和设备语音体验待 #78 验证/真机验收。 |
| 图片/视频生成及其他媒体功能 | 保留 | `mediagen/`、`app/` | 尚未移植 |
| Function Calling | 保留 | `ai/`、`app/`；需按实际调用链逐项映射 | OpenAI-compatible、Anthropic、Gemini 原生工具 schema、工具调用 ID/结果历史与流式事件有 JVM 覆盖。`StreamingChatSession` 有界多轮执行 registry 工具、回传结果、每工具审批、取消后恢复已完成调用结果；Root `FunctionToolApprovalCard` 接入批准/拒绝，Android 搜索分别映射 Anthropic `web_search_20250305` 和 Gemini `googleSearch`。真实 Provider 端行为与 Native UI 尚未验证。 |
| Agent 自主执行 | 保留；执行循环与权限/平台能力适配分层 | `app/`、`workspace/`、工具调用代码待定位 | 部分实现：多轮 Function Calling、Skills `use_skill`、memory/search/MCP tool registry 已走真实聊天链，工具审批/恢复有持久化状态。缺少原版 Agent 计划/子 Agent、长任务后台调度、Workspace/文件编辑执行能力与 Apple UI 验收。 |
| MCP 客户端与服务器管理 | 保留 | `mcp` Gradle dependency、`app/` | shared-core 接入 MCP tools/list/call、prompts 与 resources；CMP 支持 server CRUD、资源浏览/限长复制、提示调用及连接测试。401 challenge 按 server 隔离显示；配置变化清理旧 session，幂等查询遇 HTTP 404 重建并最多重试一次，tools/call 不自动重试。完整 OAuth/动态注册/所有原版 MCP 交互仍待对照移植。 |
| Skills 技能系统 | 保留 | Android `data/skills/SkillFrontmatterParser.kt`、`SkillValidator.kt`；shared `skills/SkillFrontmatter.kt` | shared-core 有 SKILL.md parser/validation、受限文件/目录导入、持久化与 enabled 状态；assistant 设置多选已装 Skills 并注入 `use_skill`。上下文列出有界 XML 转义资源路径，工具只读精确导入相对路径。批量更新/删除、完整原版 UI parity 及 Apple 文件/Native 验证仍缺。 |
| SSH、Terminal、Shell、Git、Workspace、文件编辑 | 保留 | `terminal/`、`workspace/`、`app/` | 尚未移植；需适配 iOS 沙盒和进程边界 |
| 备份、恢复、知识库和自动化任务 | 保留 | `app/`、`document/`、`workspace/`；待逐项定位 | Apple 会话库有多会话持久化和 capsule batch import；Android full-backup ZIP 可有界解包 settings/database/WAL/允许文件，设置 decoder 保留未知 key。数据库仍未喂给 SQLite/Room，也未迁移到 Apple 会话库；知识库和自动化任务未移植。 |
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

## 2026-12-27 集成更新

- **状态级别：** shared JVM tests 187/187 通过；这只代表 common/JVM 覆盖，不代表 Compose Native/Xcode、Android host tests 或真机验收。
- **Android capsule：** ArchiveKodec 0.2.0 ZIP reader 现可在 commonMain 编译并成功解析 DEFLATE；限制压缩输入、条目数、附件及累计解压大小、manifest 大小，拒绝重复条目、危险路径、加密/链接条目。common ZIP tests 通过；Apple/Android 文件 picker、manifest 预览/选择 UI、Room adapter 和 Native 编译仍待完成。Android app-private attachment store 有 host tests，但本机 Android SDK/AGP lane 尚未运行。
- **Function Calling / Provider：** 参数化 AUTO/审批流程、approve/deny/resume、最大 tool-round carryover 已在 common tests 通过。OpenAI-compatible、Anthropic 和 Gemini transport 有多工具调用/结果测试；Gemini 缺失 call ID、模型 capability 过滤、page size 和坏 model record 跳过行为已按 Android 适配。完整 Provider CRUD、真实 API 与 Native 编译仍待验证。
- **OAuth：** Provider profile 保存非秘密授权元数据，客户端密钥及 access/refresh/id token 走 Keychain vault；PKCE、state/one-shot callback、token vault transaction 和配置入口均有 JVM 覆盖。当前 iOS Swift/Native 与真实授权回调尚未构建/验证。
- **BetterText：** GFM、语法高亮、选择/复制、代码 fence、链接安全过滤、宽表格横向阅读和历史预览已加入；187 tests 覆盖纯 helper/布局。LaTeX 仍未实现：Orcex 0.5.0 有 iOS target 发布资料，但未获得 Kotlin 2.5/CMP 1.13 精确兼容证据；仓库没有离线 KaTeX bundle，Android BetterText v0.1.6 是 Android-only 依赖。不能把该能力标为完成。
- **本轮未完成：** OCR、PDF/DOCX/PPTX/EPUB 实际 parser、语音/TTS、媒体生成、其余搜索 providers、MCP/Agent 执行环境、Workspace/Terminal/Shell/SSH/Git、知识库和真机完整聊天仍未移植或验收。

## 2026-12-27 latest feature checkpoint

- **Chat/voice:** Android and iOS native speech recognition controls are connected to the CMP composer. Partial/final results replace one draft suffix, cancellation preserves the draft, and recoverable failures are surfaced. Implemented in source; Apple/Android compile and device validation pending.
- **BetterText/GFM:** task list checkboxes are read-only and expose checked state to accessibility; a table copy control exports the selected table as Markdown. Shared logic tests pass; Native renderer validation pending.
- **Provider/search:** OAuth Bearer takes precedence for OpenAI-compatible and Anthropic profiles; Gemini generic API auth remains API-key based. Exa search and scrape are wired to FunctionToolRegistry as read-only automatic tools with structured result metadata. 272/272 shared JVM tests passed; real API and Native verification pending.
- **OAuth settings:** literal URI authority is validated before the Ktor parsed host, preventing empty-authority custom schemes from being accepted.
- Overall migration remains partial. PDF/DOCX/PPTX/EPUB parsers, TTS, media generation, MCP/Agent/Skills runtime, Workspace/Terminal/Shell/SSH/Git, and real-device acceptance remain outstanding.

## Current sprint checkpoint — `782bb64`

- **Chat UI:** added direct copy alongside select-and-copy; reasoning remains excluded by the existing copy policy. Branch navigation is hidden when there are zero or one alternatives. Editing multimodal messages is under implementation so non-text parts can be retained.
- **Provider:** model discovery supports name/model-ID filtering, hit/empty-state feedback and stable case-insensitive ID order. Shared interaction tests pass; Native screen and live Provider connection are pending.
- **BetterText:** Markdown image labels and plain-text color swatches now preserve parsed source semantics; common tests pass. iOS renderer compilation is awaiting ARM64 validation; formula rendering is not complete.
- Overall migration remains partial; JVM tests do not establish Apple platform builds or device behavior.

- **Chat editing:** CMP edit-and-regenerate preserves non-text attachments in their original order and supports attachment-only user messages. Focused common tests passed 5/5; Native UI validation is pending.

## Current feature checkpoint — `f884f88`

- **Attachments:** capsule roots are accepted across platforms under strict canonical path checks. Import review exposes message/attachment and conflict counts. iOS replacement URIs are percent-encoded. Persistence-failure/cancellation rollback tests were added for Android, but Android host tests have not completed in this environment.
- **Chat/BetterText:** multimodal user-message edit retains attachment parts; direct copy and code-block collapse state announce useful VoiceOver feedback; Markdown image failures display alt text. Common/JVM checks passed; Apple renderer and device validation remain pending.
- **Provider/OAuth:** stale unsaved OAuth settings cannot launch authorization, and duplicate pending starts are disabled. No unsupported authentication-method fields were added because Android only uses that metadata for dynamic registration.
- Overall migration remains partial and is not device-verified.

## Current feature checkpoint — 2026-12-27

- **Assistant config:** time reminder toggle and positive minute interval plus workspace ID can be edited and persisted through typed patches. Shared round-trip assertions are present.
- **Attachments:** capsule archive picking accepts ZIP MIME/type only. Import size/empty-file and export missing/unreadable/size failures produce recoverable Chinese feedback while unknown failures retain a safe generic message.
- **Verification:** 306/306 shared JVM tests passed at `a7c662e`; `84e9afd` is newer and pending rerun. No current-tip Apple Native build/device result yet.

## Integration update — 2026-12-27

- **Capsule import:** review shows sanitized document names and image/audio/video counts. If preview fails partway, staged files are rolled back, stale review state is cleared, and the user can retry.
- **Verification:** shared JVM suite passed 307/307 at `b610334`. #46 targets pushed `5c8c9da`, not these attachment changes. Apple Native and device status remains pending.

## Latest integration — 2026-12-27

- **Chat:** user messages have a separate confirmed regenerate action that preserves message parts and old answer alternatives.
- **Provider:** disabling assistant web search now removes web search/scrape tools while preserving unrelated tools.
- **Import:** safe localized validation feedback and cancellation-safe rollback complete the current review flow improvements.
- **Verification:** 309/309 shared JVM tests pass; Apple Native build is still pending.

## Integration checkpoint — 2026-12-27

- **Chat:** final assistant answer regeneration requires confirmation and preserves prior answer branches; reasoning defaults collapsed with accessible disclosure.
- **OAuth/Provider:** profile switching cannot lose a pending flow; a 401 can force one refresh and retry with the new Bearer token.
- **Attachments/migration:** picker copy failures are reported and cleaned up; common MIME fallback and capsule importer/exporter byte budgets match; cancellation rollback is non-cancellable cleanup.
- **Verification:** 312/312 shared JVM tests passed at `a30b13f`. Native, system picker and device remain pending.

## Latest progress — 2026-12-27

- **History:** uses the device timezone, groups by local date and labels today/yesterday plus older dates; UTC-midnight and year-boundary cases are covered.
- **Function calling:** disabled web search is enforced both when tools are listed and when returned calls are handled; missing executors return safe correlated denial results.
- **Attachments:** image preview retry and differentiated document open/share failures improve recovery; capsule import/export budget parity remains covered.
- **Verification:** 317/317 shared JVM tests passed. Apple Native/device verification is pending.

## Current integration — 2027-01-01

- **Memory:** common consolidation collects completed turns after a checkpoint, applies bounded context, and advances the checkpoint only after successful memory writes. iOS persistence writes a same-directory temporary snapshot and atomically renames it; the API correction awaits Apple CI.
- **Chat:** Command-N creates a conversation, Command-F opens history, and Command-L focuses the composer. Existing send shortcut remains on the composer.
- **MCP / documents:** responses validate JSON-RPC version, matching ID, and exclusive result/error envelope; EPUB content follows spine order and retains headings, lists, emphasis, and image alt text.
- **Backup import:** Android 3.4.1 Room-row adapter has shared tests. iOS SQLite/WAL decode and user-facing import flow are still in progress; this is not yet a complete Android backup restore.
- **Verification:** shared JVM **514/514 passed** and `:shared-ui:compileAndroidMain` passed. #61 got an ARM64 runner and core iOS Simulator tests passed, but shared UI failed on an Apple `NSData` call; current correction has not run on Apple yet. No current-tip Framework/Xcode/device validation; no IPA.

## Stable batch follow-up — 2027-01-01

- **Android backup restore:** import UI now decodes the backed-up Room database and optional WAL through isolated platform SQLite readers, preserves row/node payloads and unknown primitive fields, stages referenced attachments, and allows conversation selection plus ID-conflict review. Unsafe/missing attachments and unsupported schema/data fail closed. Android settings currently show a preview only and are not restored.
- **BetterText:** inline and display LaTeX use the existing Orcex Compose renderer. Streaming math-span parsing now follows the same normalized source passed to CMP Markdown.
- **Apple verification:** run #62 acquired `xcode-27`; core iOS Simulator tests passed, then UI compilation found the unavailable `getPointer` symbol in the iOS atomic store. Local fix uses `.cstr.ptr`; the next stable SHA must re-run Apple validation.
- **Build policy:** the Apple workflow no longer cancels in-progress runs. No IPA or Apple Framework/Xcode result exists for these later local edits.

## Native failure fix and settings import — 2027-01-01

- Run #63 reached Apple ARM64 but failed during shared-core Native compile, before iOS Simulator tests. The first error was missing opaque SQLite type imports; the correct Kotlin/Native names are `cnames.structs.sqlite3` and `cnames.structs.sqlite3_stmt`. The same compile also showed `ByteArray.isNullOrEmpty` is unsupported and `addressOf` was not imported. These source fixes are local and await a new Apple run.
- Android backup settings import is now user-triggered and separately confirmed: raw assistant data is retained, compatible OpenAI/Gemini/Claude model profiles are added, and API keys/custom headers go through CredentialVault with rollback. Unsupported account-token mappings are reported rather than copied. The known preference whitelist currently previews only; no portable settings preference store is wired, and V1-V5 SettingsJsonMigrator is not implemented.
- Targeted settings import tests **3/3 passed** and Android shared UI compilation passed. Native cinterop and UI behavior remain unverified on Apple.

- Android backup settings import now applies V1–V5 JSON migrations before planning compatible assistants, providers, and credentials; 526/526 shared JVM tests pass.
- MCP header removal preserves the vault secret if profile persistence fails. UI commonTest is added; local JVM test target is unavailable, while Android main compilation passes.

### 2027-01-01 latest batch

- **Chat:** after an asynchronous session snapshot saves, the collector merges any newer composer draft before publishing the saved state, preventing text typed during the write from being lost.
- **MCP:** failed initial Resource/Prompt listing now exposes retry actions; retry clears stale selection/results and reloads. Header credential save/rollback paths are covered by common tests.
- **Validation:** shared JVM **533/533 passed**, MCP state **11/11 passed**, and `:shared-ui:compileAndroidMain` passed. Apple #66 passed core Simulator tests but failed UI compile at the QuickLook super initializer; designated initializer fix is pending the next Apple ARM64 run.
- **Provider:** model discovery no longer duplicates list-path suffixes for OpenAI-compatible, Anthropic, or Gemini profiles whose Base URL already includes the endpoint. Shared JVM is now **534/534**; Apple workflow #67 for the previous stable batch is still running.
