# 工程实施任务与依赖

## 最新验证增量（2027-01-01）

- 搜索 provider 已扩展到 19 项并接入 CMP 工具路由/Keychain 设置；Lorebook/Mode Injection 已支持多条目管理、持久化、助手绑定和请求注入，Skills 文件/目录导入及 MCP 安全授权提示/资源复制同步集成。
- 最近完整共享 JVM 回归 **458/458**，`:shared-ui:compileAndroidMain` 通过。#77 对 `8c4c93d` 的 Apple 五路实际编译发现 `PromptInjectionTransformer` 的 JVM-only `toSortedMap` 和 MCP challenge parser 的 `MutableMap.putIfAbsent` 不兼容 Kotlin/Native；当前工作区已改成 common Kotlin 排序/首次赋值并新增重复 challenge 首值回归。Apple 修复后需对新 SHA 重新验证。
- 本机 Gradle 需 JDK 21；测试用全局 Gradle cache 已授权使用。Maven DNS 当前失败，本轮全套测试可用缓存完成；GitHub DNS 仍待恢复，当前批尚未推送。不生成 IPA。

## 最新验证增量（2026-12-31）

- 当前共享 JVM harness **495/495**，`:shared-ui:compileAndroidMain` 通过。Apple Native、iOS Simulator、Framework 与 Xcode 仍待 ARM64 CI；未生成 IPA。
- 当前批增加 iOS PDFKit/图片分享、Agent Skills 按需激活、助手记忆文件/工具/聊天注入、工具调用/参数/结果边界和窄屏聊天工具可达性。#58 的源码错误已修复；#59 结束时未取得 hosted ARM64 Runner，GitHub 注释说明多次未分配 Runner 和容量限制。
- 下一步：提交并推送此批，为最新 SHA 启动一次免费 ARM64 Apple workflow。

此表用于跟踪正式移植，不改变已批准的完整功能范围。阶段节点用于降低风险和尽早获得真实可用能力；不是单独 Lite/MVP 发布计划。

最新验收优先于历史阶段描述。P2–P5 的编译阻塞已在 #32（81fbfd1）解除，26 项模拟器测试全过，聊天切片 IPA 已下载。P7-schema 后续 e040bfa 仅 JVM 验证。下一步关注真实服务、设备、原版导入和渲染接入。

2026-12-27 进度：当前集成 shared JVM suite 141/141 通过。Android/iOS picker 接入 composer，图片/文档按 MIME 分流，HEIF/AVIF 识别、app-private 本地图片/文本解析和三种 provider 的图片/纯文本附件编码源码完成，root 已注入；Native 编译待测。另有可搜索/日期分组/置顶历史列表、未知 capsule fields round-trip、Android encoded URI 安全处理、PKCE SHA-256 vectors 和 Function Calling 有界循环。#35 对 `1cc4cf0` 的 ARM64 编译在 Foundation file store 和 `CommonCrypto` API 处失败；修复待新 ARM64 run 验证。Android 本地 compile 因离线缓存缺少 Gradle `kotlin-dsl:6.6.4` 无法配置；在线尝试无输出后停止。#33 是旧 HEAD 成功，#34 是旧 HEAD 取消。

| ID | 任务 | 依赖 | 当前状态 | 完成证据 |
|---|---|---|---|---|
| P0 | 导入源码、保留许可证、建立映射和本地 Git | 用户批准 | 完成；仓库级 author 已配置，private remote 已建立并推送 | `BASELINE.md`、`SOURCE_MAP.csv`、`51c578d`、`c1b81ca` |
| P1 | 决定 Intel Runner/Xcode/Kotlin 工具链路线 | P0 | 完成：方案 A | 用户决定 + 官方兼容矩阵记录 |
| P2 | 接入 KMP/CMP plugin、iOS target、Xcode app integration | P1 | 基础链路与 #33 已验证到 `0dd9e6e`；#34 已取消；当前 HEAD 未 Native 编译 | #25 真机启动、#32/#33 云构建；当前 HEAD 待 iOS Simulator、Framework、Xcode 复验 |
| P3 | 建立手动 GitHub Actions 工作流、缓存、日志和 ARM64 artifact | P1、P2、remote/免费额度路径 | #33 ARM64 IPA/test report 已验证；#34 取消前使用约 4 分钟 Runner。当前代码批次待推送后只触发一次免费 ARM64 run，不启用付费服务 | `BUILD_AND_RUNNERS.md` Run #32/#33/#34 记录 |
| P4 | 逐模块建立 commonMain/androidMain/iosMain 边界 | P2 | shared-core 有多会话库、Android capsule round-trip、Function Calling registry/循环、文档与图片 attachment resolver、OAuth/SHA-256；JVM 141/141 通过。#35 早于此批且报 iOS store/crypto 错误，新实现仍待 Native CI 验证 | 141/141 JVM；需 iOS Simulator test 和 ARM64 framework link |
| P5 | 复用原版主题、图标资源和通用 Compose 组件 | P2、P4 | 原版 `CardGroup`、颜色辅助实现已迁入，CMP theme 与 GFM/高亮/选择 renderer 已接入；#32 只证明旧提交真机基础显示。当前 UI 编译与设备交互待验证；视觉资源许可清单仍未完成 | 当前目标编译、原版组件截图对照、资源许可证记录 |
| P6 | 保留 BetterText 完整能力并完成流式文本渲染 | P2、P4 | 部分实现：CMP Markdown 0.43.0 提供 GFM、语法高亮、选择容器；代码块已启用语言标题与复制控件，消息复制和 fenced code 边界有测试。原版 `MarkdownBlock` 的 inline `$…$`/block `$$…$$` 按设置调用 `LatexInline.cached`/`LatexBlock`；当前 shared `ChatMarkdown` 只覆写 codeBlock/codeFence，0.43 `MarkdownComponents` 没有 math callback。Orcex 0.5.0 有 iOS Compose renderer 和 Apache-2.0 发布资料，但 Kotlin 2.5/CMP 1.13 兼容证据及本地 Gradle 编译结果缺失，未加入。LaTeX/原版 BetterText 适配、表格交互、增量性能和设备验证待做 | 原版 transformer/renderer 源码；Orcex KMP/Compose publication docs；依赖兼容和编译需 macOS CI 验证 |
| P7 | 完成聊天核心与多轮消息树 | P4、P6 | 部分实现：多会话库 CRUD、标题搜索/重命名/删除确认、分支切换与精确位置、草稿持久化及 JSON 恢复已有；JVM 覆盖旧快照草稿默认值、消息树与流状态。真实 API 和设备恢复待验收 | Native 模拟器测试、真实 Provider API、多轮切换和 iPad 真机验收 |
| P8 | 数据库、恢复和 Android 历史导入 | P4、P7 | 部分实现：会话 JSON 持久化、坏快照保护/旧 primary 恢复；Android capsule round-trip 保留 alternatives、消息/part/raw JSON、未知 manifest/conversation fields，且未知 row/node fields 不再被内部包装字段污染；新增批量 ConversationLibrary import coordinator：冲突 ID 保留现有项并稳定跳过、选择最后新增项、附件先 commit 再保存库，失败回滚；Android app-private capsule file store 已实现 bounded staging、canonical containment、once-only abandoned batch cleanup 和 reversible rename commit，并有 Android unit tests。ZIP reader/picker/UI 与 Room adapter 尚未接入；iOS store Native 验证待做 | capsule/library common tests 167 pass before Android store; Android store unit tests pending Android target lane; 需 ZIP decoder、Room/schema integration、导入 UI、Native 与设备验收 |
| P9 | Provider、OAuth、模型与助手设置 | P4、P7 | 部分实现：OpenAI Compatible/Anthropic/Gemini transport、发现、分页、Function Calling registry 与有界执行循环、每工具参数化审批 lifecycle 已实现并补 common tests；assistant snapshot patch 已测试。shared config 新增 OFF/AUTO/LOW/MEDIUM/HIGH/XHIGH/MAX reasoning level，旧 Boolean 兼容；三家 transport 显式级别 wire fields 有测试。ChatPanel 已接入 reasoning picker，改动走 session config + library snapshot 持久化 collector，生成中禁用并复用持久化错误提示。Provider profile 可保存 OAuth endpoint/client/redirect/scope/resources，客户端密钥及 access/refresh/id token 仅存 Keychain；Authorization Code + PKCE 经系统浏览器和 iOS `rikkahub://oauth/callback` bridge 完成，common mock tests 覆盖 PKCE/state/one-shot/token store；Native 编译与真 Provider 验证待做。Android/iOS attachment readers 已接入 root，Native 编译待做 | OAuth/profile/vault common tests pending integrated JVM lane；UI/Native 构建待集成 lane；需 iOS Native、真实 Provider/redirect 验证、Android callback route、Provider CRUD/错误恢复与 iPad 测试 |
| P10 | 附件、文档、图像、搜索、语音和媒体生成 | P2、P4、平台桥接 | 部分实现：Android 原版 capsule/encoded attachment URI round-trip、文档 MIME/UTF-8 importer 与 stage；Android/iOS picker 接入 composer，图片按 MIME 成 `ChatPart.Image`，HEIF/AVIF 保留 MIME，shared preview 和 provider image resolver 已接入。image reader 限 24 MiB，文本 reader 限 1 MiB，均限 app-private roots，root 已注入。新增 PDF/DOCX/PPTX/EPUB common parser adapter contract、显式 parser unavailable/parse failure、输入/输出边界和文件名标签测试；实际格式 parser 尚未接入。Search 新增 Exa 单 provider Ktor search/scrape adapter、options/result 映射和 MockEngine tests；其他 Android SearchService providers、实际工具接入与 UI 尚未覆盖，测试待 integrated JVM lane。KitePDF 0.15.0 有 Kotlin 2.5.0/iOS 发布证据，但本环境 Maven DNS 失败，尚未编译验证，故没有添加依赖。OCR、其余搜索服务、语音/TTS、媒体生成仍未覆盖；Picker/Resolver Native 编译和设备验收待做 | Exa MockEngine tests pending integrated JVM lane；KitePDF compile blocked by Maven DNS; Picker/Native bridge 需 ARM64 编译和设备验收 |
| P11 | MCP、Agent、Skills、Workspace、Git、SSH、Terminal、Shell | P4、P7、P9、权限设计 | 部分实现：MCP list-tools/call-tool 到 allowlist FunctionToolRegistry 的 shared boundary adapter 和授权/错误测试已添加；Skills 已新增 SKILL.md YAML frontmatter 的 common parser/validator，支持 Android 要用的 name/description/compatibility、folded description 及目录名规则；仍无文件导入、技能执行/agent 环境、Workspace、SSH、Terminal 等平台实现 | common parser fixtures; 连接状态和授权 UI、失败恢复、每种工具的平台替代验收 |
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
| P6-render | Luna，shared-ui ChatMarkdown | 先证明 Orcex 0.5.0 与 Kotlin 2.5/CMP 1.13 元数据兼容；解析并渲染 `$…$`/`$$…$$`，保留 fenced/inline code 与 Markdown 上下文；若不兼容再做离线 iOS WKWebView KaTeX bundle adapter，不允许在线 CDN 作为运行依赖 | LaTeX 当前阻塞于兼容证据与 Markdown 公式 AST 插入点；Android 原版 BetterText 保持原路 |

## 2026-12-27 集成状态校正

- **P6 BetterText/GFM**：shared JVM suite 187/187 通过。GFM、语法高亮、选择与复制、代码 fence、链接 destination allowlist、宽表格横向阅读和会话列表 markdown preview 已实现并测试。LaTeX 仍未实现；Orcex iOS target 有发布资料，但没有 Kotlin 2.5/CMP 1.13 精确兼容证据，现有 Android BetterText v0.1.6 没有 iOS 变体，仓库无离线 KaTeX bundle。
- **P8 附件/导入**：common ArchiveKodec 0.2.0 ZIP reader 和实际 DEFLATE fixture、安全限制测试已纳入 186/186 suite；Android 私有 attachment file store 及 host tests 已写入源码但未运行 Android lane。下一步是 native capsule picker、导入预览与 ConversationLibrary 持久化；Room adapter 和设备恢复待做。
- **P9 Provider/OAuth/Tools**：parameterized function approval + resume 已通过；Anthropic/Gemini results batching、Gemini ID fallback、model capability/pagination behaviors 有 common tests。OAuth metadata/profile UI、PKCE/state callback/token-vault transaction common tests 已通过，平台 Swift/Native build 与真授权待验证。完整 Provider CRUD 和真实 API 仍待做。
- **验证边界**：186 JVM tests 不涵盖 Compose Native、Xcode、Android host tests、系统文件 picker、真实 OAuth 服务或 iPad 真机。

### P6-render 路线（基于 Android 源码静态核查）

- 版本在 `gradle/libs.versions.toml`：BetterText BOM `v0.1.6`；Android app 通过 BOM 引入 `text`、`markdown`、`latex`、`highlight` 四个模块。
- 先核验这些版本是否发布 common/iOS variants；当前 Android catalog 和源码不能证明 Apple target 可解析或 API 可用，不先加 shared-ui 依赖。
- renderer 入口是 `ui/components/richtext/Markdown.kt` 的 `MarkdownBlock`；`MaterialMarkdown.kt` 负责 Material block/inline 映射，`MarkdownWeb.kt` 是独立 WebView 预览路径。
- Markdown 还依赖 `HighlightCodeBlock.kt` / `CodeHighlightText.kt`、`MathBlock.kt` 和 `SelectableContent.kt`；按 text → markdown → LaTeX/highlight → selection 分层迁移并逐层编译。
- 适配点：`citationWidget`、workspace 图片 URL 解析、表格复制/展示和 Android workspace/Coil 资源加载；为 Apple 定义窄平台边界，不复制 Android 实现。
- 验收覆盖分块与流式 Markdown、GFM 链接/表格、公式、高亮、长文选择及平台图片；依赖缺少 iOS variant 时先记录证据和替代方案，再更新状态。

### P7-schema 第一批

Luna models 已按原版 MessageNodeEntity 和 UIMessage 完成只读节点行结构校验，6 项 JVM 测试通过。下一步用脱敏的上游导出夹具验证完整 JSON 兼容性，并映射 ConversationEntity。尚无数据库连接、写入或恢复入口。

## 2026-12-27 active integration status

- **P6:** GFM inline/display math and persisted user toggle are wired to chat. Common parser/layout tests passed. Compose Native compilation and visual comparison remain pending.
- **P8:** Capsule ZIP import review is wired to Root; Android full-backup ZIP/settings JSON are safely read and retained. Full Android SQLite/Room import is still absent. Capsule export dialog and Android/iOS platform save picker are integrated; Android attachment payload reads are bounded and path-restricted.
- **P9:** Provider native built-in search request mapping and assistant defaults mapping passed common tests; assistant system prompt and temperature/topP/maxTokens flow into provider request context/wire fields with common JVM tests; Root now exposes real provider model discovery, and accessible branch navigation and selectable completed tool output are connected. Conversation-history search/group helpers now run in the shared JVM lane.
- Latest integrated shared JVM suite: **231/231 passed**. This does not establish Native/Xcode, Android device, or iPad validation.

- ARM64 #39 blocker fix uses getByName("androidHostTest") because Gradle did not expose a type-safe accessor in this script. Local root configuration passes shared-core/shared-ui and then stops at missing Android SDK; next ARM64 run must verify the fix and current Compose/Native UI changes.

- Verification note: current Windows attempt cannot initialize Gradle `native-platform.dll`; the historical 231/231 count predates the escaped-table-pipe test. Latest-source ARM64 run remains pending.

## 2026-12-27 continued sprint

- Latest changes since `62650ac`: iOS document picker multi-select; OAuth redirect URI validation; Markdown escaped-pipe, long-link preview, and long-token table sizing fixes; last text-only prompt edit-and-regenerate with branch preservation; staged attachment removal. Root wired eligible chat editing and OAuth draft validation.
- OAuth pending transaction can now be cancelled explicitly; iOS scene return cancels a still-pending transaction when no deep-link callback arrived, while URL callback delivery is protected from that cancellation race.
- New common tests are not yet verified: prior `231/231` is an older batch only. ARM64 #41 (`52105356856`) failed at iOS simulator Kotlin/Native compilation; fixes are pushed as `cef2f05`, and #42 (`52107572979`) is queued on `macos-26` at that SHA. OAuth Bearer auth, native document actions, and code/citation/LaTeX improvements are newer than #42. Provider model discovery tests passed 6/6; a full shared-ui compile attempt stopped without output. Run current integrated tests and one current ARM64 build.
- Follow-up: run latest common JVM lane when the Windows Gradle native runtime is available, then schedule one ARM64 workflow on the coherent current commit. Keep chat edit limited to a final adjacent USER→ASSISTANT pair until tool-round edit semantics are modeled.

## 2026-12-27 latest sprint checkpoint

- P6: GFM task markers render as disabled/read-only checkboxes; a table copy action exports that table's Markdown source. Shared state tests are included in 272/272 JVM pass. Native Compose rendering and visual parity remain pending.
- P7: Android RecognizerIntent and iOS Speech/AVAudioEngine bridges are wired to the CMP composer. Partial/final transcript updates replace one recognized suffix; cancel preserves the draft. Platform compile, permission flows, and device validation are pending.
- P9: OAuth Bearer precedence is tested for OpenAI-compatible and Anthropic; Gemini generic API auth remains `x-goog-api-key`. Exa `search_web` and `scrape_web` are registered as read-only automatic Function Tools with structured result metadata. Real API and Native verification remain pending.
- OAuth redirect validation rejects custom-scheme URIs with an empty literal authority even if Ktor parses the first path segment as a host.
- #43 (`52109895073`, source `27634c3`) failed in the iOS Simulator UI test step; framework link and IPA packaging did not run. Latest-source ARM64 verification is pending.

## Current sprint status — `782bb64`

- **P6 chat/BetterText:** direct message copy and branch control visibility now match Android behavior. GFM image alt extraction and plain-text color scanning have shared coverage. Native Compose compile/visual parity remains unverified; LaTeX remains incomplete.
- **P7 attachments/speech:** native media actions and speech capture exist in source; recent interop fixes are awaiting ARM64 compilation. Import/export and Android data migration still need complete platform validation and Room restore.
- **P9 Provider:** discovered models can be case-insensitively filtered by name/ID and stably sorted; selecting one uses the existing profile save path. OAuth token refresh and tool transport common code are implemented, while full Provider CRUD, live service auth and Native verification remain incomplete.
- **Verification:** 294/294 shared JVM tests passed at `782bb64`. ARM64 #45 is queued at `fa282f1`, so it does not include the last two commits. No simulator UI, framework, IPA or device result is claimed for the current tip.

- **Chat edit:** multimodal edits retain image/document/audio/video parts in order; attachment-only user messages can be edited. `EditableMessageTest` passed 5/5. iOS UI validation remains pending.

## Current sprint update — `f884f88`

- Attachment import review reports all branch message counts and staged attachment counts; selected/importable/conflict/unimportable totals are visible without changing import transaction behavior. Android/iOS local resolver roots now include capsule-private attachments and use strict canonical descendant checks.
- Capsule failure/cancellation rollback has new Android host regression coverage, but `:shared-core:androidHostTest` hung without output on this Windows environment and remains unverified.
- Rich-message UI now has image-load fallback text, code-block remaining-line/state announcements, and multimodal edit retention. OAuth launch is blocked when the edited OAuth profile differs from the saved one or a flow is pending.
- Shared JVM suite passed 303/303. ARM64 #45 remains queued for older SHA `fa282f1`; no current-tip Native or device result is claimed.

## Current sprint checkpoint — 2026-12-27

- [x] Assistant time reminder enable/interval surfaced with typed persistence patch and validation assertions.
- [x] Assistant workspace ID surfaced with typed persistence patch and round-trip assertion.
- [x] Capsule picker filtered to ZIP archives; invalid/empty/over-limit selections receive actionable feedback; export expected failures map to recoverable user-facing text.
- [x] Shared JVM suite at `a7c662e`: **306/306 passed**, no failures/errors. The later `84e9afd` export message mapping is not included in that run.
- [ ] Push local commits and dispatch one free `macos-26` ARM64 build for the latest SHA; verify Native simulator tests, framework, Xcode app and IPA.
- [ ] Validate Android host attachment rollback tests and native picker/device behavior.

## Integration update — 2026-12-27

- [x] Capsule import review displays sanitized document names and image/audio/video counts; preview failures roll back earlier staged files and leave selection retryable.
- [x] Shared JVM suite passed **307/307** at `b610334`.
- [ ] Push current local commits; #46 is already queued at older pushed SHA `5c8c9da`.
- [ ] Verify a current-tip ARM64 build after #46 releases capacity; run Android host rollback tests and native/device validation.

## Latest integration — 2026-12-27

- [x] Confirmed regenerate action added for user messages; web-search tool registry follows the saved assistant conversation setting.
- [x] Capsule import review includes useful safe error text and rollback across cancellation.
- [x] Shared JVM suite **309/309 passed**; Native and device validation remain open.
- [ ] Push `12e6d16` batch and obtain a latest-tip free ARM64 build after queued #46 releases capacity.

## Integration checkpoint — 2026-12-27

- [x] Shared JVM suite passed **312/312** at `a30b13f`.
- [x] Confirmed final assistant-answer regeneration and collapsed reasoning; 401-triggered OAuth refresh/retry; picker cleanup/partial failure feedback; MIME and capsule byte-budget parity.
- [ ] Wait for ARM64 #47 at `9279d38`; then build current pushed tip once on the free `macos-26` runner.
- [ ] Complete Native UI, Xcode/IPA, Android host rollback and device verification.

## Latest progress — 2026-12-27

- [x] Local date history grouping and labels have timezone-boundary tests; shared JVM suite **317/317 passed** at `d6533b7`.
- [x] Web-search disable policy blocks tool advertisement and execution; unregistered calls receive correlated safe results.
- [x] Document and image attachment failure paths now offer specific feedback/retry.
- [ ] Check #47 (`9279d38`); push current tip and run one ARM64 workflow after capacity releases.
- [ ] Validate current Native UI, framework/Xcode/IPA, Android host rollback and real device behavior.

### Runner policy and current integrated work — 2027-01-01

- #60 (`52984329588`, `8780578`, `macos-26`) ended without obtaining a runner. The single alternate #61 (`53094888815`, same SHA, `xcode-27`) acquired an ARM64 runner; core iOS Simulator tests passed, then shared UI compilation failed on the Apple memory store `NSData.writeToFile` call. A same-directory temporary-file + POSIX atomic rename fix is in the working tree and has not yet been Apple-verified.
- JDK 21 shared JVM suite: **514/514 passed**. `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL**. An initial Android compile attempt hit a Kotlin incremental classpath snapshot error; one non-incremental retry passed. These do not verify iOS/Native.
- Current code adds bounded memory consolidation, stricter MCP JSON-RPC response checks, EPUB spine text extraction, and Command-key chat shortcuts. Android full-backup row mapping is tested; the iOS SQLite/WAL decoder and import UI remain in progress and unverified on Apple.
- Runner policy: at most 120 seconds of active queue waiting. Use one compatible `xcode-27` attempt for a new stable SHA; if it remains queued after the limit, leave it in the background and resume development. Do not cancel an acquired runner or produce an IPA.

### Stable batch follow-up — 2027-01-01

- Run #62 (`53097048463`, `xcode-27`, SHA `e59a9924150da69f94c498509baccd55cdf45179`) acquired an ARM64 runner. Core iOS Simulator tests passed. Shared UI compilation failed at `PlatformMemoryFileStore.ios.kt` because `kotlinx.cinterop.getPointer` is unavailable; the first error is now fixed locally with `String.cstr.ptr`. Framework and Xcode Release did not run.
- Android full-backup import now reads the Room database plus optional WAL from a unique temporary copy, preserves known message-tree rows and unknown scalar columns, stages referenced attachments, and exposes per-conversation selection/conflict review. Settings are preview-only; bad schema, missing/unsafe files, BLOB columns, or size-limit violations reject import instead of silently dropping data.
- LaTeX already uses Orcex's Compose math renderer for inline and display spans; the streaming display-math scan now uses the same completed Markdown source as the renderer. JVM **514/514** and Android shared Compose compile passed after these changes; Apple Native remains pending.
- Workflow concurrency now preserves in-progress jobs (`cancel-in-progress: false`). No build is cancelled and no IPA is generated.

### Native SQLite interop and settings import — 2027-01-01

- Run #63 (`53098058774`, `xcode-27`, SHA `2fbed0864a9da948756e2f3630eeec2bc1cd531e`) acquired a runner and failed in `:shared-core:compileKotlinIosSimulatorArm64` before simulator tests. First errors: opaque SQLite forward declarations were imported from the generated package instead of `cnames.structs.sqlite3` / `sqlite3_stmt`; later diagnostics also found unsupported `ByteArray.isNullOrEmpty()` and a missing `addressOf` import. The local fixes use forward-declaration imports, `walBytes != null && walBytes.isNotEmpty()`, and `addressOf`; Kotlin/Native still needs a new-run confirmation.
- Android backup settings now have an explicit second-confirmation import action. It retains assistant JSON, maps supported OpenAI/Gemini/Claude models, stores API keys/custom header values in CredentialVault with rollback, and reports incompatible account/token/provider modes. A whitelist of stable preferences is previewed but not persisted because no shared settings store exists; Android SettingsJsonMigrator V1-V5 is also not ported.
- Settings adapter targeted tests: **3/3 passed**. `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL**. No current-source Apple validation; no IPA.

- [x] Android backup SettingsJsonMigrator V1–V5 snapshot migration and settings-import integration.
- [x] MCP header credential removal rolls back the vault secret when profile save fails.
- [x] Shared JVM regression suite **526/526 passed**; Android UI main compiled. MCP test target awaits Apple simulator CI because the Windows project has no `shared-ui:jvmTest` task.
- [x] Backup settings import refuses stale previews and prevents duplicate profile IDs from misassigning imported credentials; targeted adapter suite **5/5 passed**.
- [x] MCP header-secret save reports rollback failure and attempts to preserve the prior vault value; four regression tests added, execution pending a working common JVM harness.
- [x] Chat session writes merge the latest concurrently typed draft instead of overwriting it with an older snapshot; `ConversationLibraryTest` 10/10 passed.
- [x] MCP resource and prompt dialogs offer retry after initial listing failures; state tests included in MCP suite 11/11.
- [x] Shared harness filters nested fixtures correctly; **533/533 passed**. Android shared UI compile passed.
- [ ] Apple verification of #66's QuickLook initializer correction and the latest batch; one new `xcode-27` run after stable push.
- [x] Provider discovery treats protocol model endpoints idempotently when profile Base URL already includes the list path; targeted **13/13**, shared **534/534**.
- [x] Provider profile deletion removes associated API/OAuth/header credentials transactionally; Provider repository regressions included in shared suite.
- [x] Chat history rejects duplicate message IDs across nodes; corrupted library recovery preserves original bytes and is available from the chat load error UI.
- [x] OAuth callback redirect query bindings and reserved authorization/token parameters are validated; MCP prompt insertion rejects empty or oversized drafts.
- [x] MCP resource-content failures expose in-place retry. Latest complete shared JVM suite: **546/546**; latest `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL**.
- [ ] Apple ARM64 validation for current source. #68 is testing SHA `0772076e7d14820526212bdee37ffc1cfa9fec04`; newer local changes need a separate stable SHA/run after #68 is terminal.
- [x] Chat history/session switch merges the final outgoing snapshot while preserving its draft.
- [x] Provider selection updates only provider/model fields and retains assistant-level generation, Agent, search, MCP, and Skills settings.
- [x] MCP Prompt previews reject stale async responses; MCP server deletion transactionally cleans up header secrets and reports rollback failure.
- [x] Latest shared JVM suite **554/554 passed** and Android shared UI compile succeeded. New local batch awaits push and one Apple validation after current runner work.
## 2027-01-01 稳定集成候选

- [x] 增加 Agent 多工具批次中途取消恢复回归，确认已完成工具结果保留、未完成项续跑、结果回传模型。
- [x] Skills Agent 上下文枚举导入资源相对路径，并覆盖资源范围与 XML 转义测试。
- [x] MCP 服务器认证配置变更后重建缓存会话，资源及 Prompt 请求使用新凭据。
- [x] Android backup 重复 UUID 按大小写无关比较，并在附件暂存前拒绝冲突。
- [x] 完整共享 JVM **485/485**；`:shared-ui:compileAndroidMain` 通过。
- [ ] 将本候选批次提交推送，并在该稳定 SHA 上完成 Apple Simulator、Framework、Xcode Release、Apple interop 验证。

## 2027-01-01 Apple 修复批次

- [x] 修正 Skill common JSON encoder 的 JVM-only `toSortedMap` 调用，使用 common 排序迭代；Android CMP compile 通过。
- [x] MCP 过期 HTTP session 404 有界恢复；不重试 `tools/call`，定向 suite 通过。
- [x] Android Settings restore payload 保留 9 类模型/favorites preference；定向 adapter test 通过。
- [x] Provider tool result payload 映射定向测试扩充；OpenAI-compatible、Anthropic、Gemini 测试通过。
- [ ] 推送 Apple 编译修复及当前稳定批，并以新 SHA 启动一次 Apple 验证；#82 是旧 SHA `d762857`，不可代表新代码。
