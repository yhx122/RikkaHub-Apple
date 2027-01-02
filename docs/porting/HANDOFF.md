# RikkaHub-Apple 总指挥交接

## 当前稳定交接（2027-01-02）

- 最新本地与远端 `main` 一致：`8ac69d95d8384359d46798f43f91559ec8c42513`，工作树干净。普通 push 在隔离网络中先遇到 DNS 超时，改用已授权的网络 push 成功；没有重写历史。
- Agent 工具序列现能逐步保存工具结果、在取消/重启后保守恢复并避免重放不确定副作用；用户可继续中断批次。另修复 capsule 新 favorite 导出、Skills Toggle VoiceOver 名称/状态，并补 Agent、Skills、MCP 和迁移回归。
- 完整共享验证：`:shared-core:testAndroidHostTest` 521/521、`:ai:testDebugUnitTest` 315/315；`:shared-core:compileAndroidMain`、`:shared-ui:compileAndroidMain` 通过。JDK 27 仍有 Kotlin JVM target 回退提示，iOS Native 在 Windows 上不可编译。
- Apple #90 对 `c584700` 五路全通过（19m47s）；#91 对当前 SHA `8ac69d9` 已成功派发，iOS Simulator、ARM64 Framework、Xcode Release app（无 IPA）、Apple API interop、共享/Android 五个 Job 均排队。没有对同 SHA 重复派发。
- 依据固定 18 组功能权重与 100/75/30/0 四档重新估算为 **42.3%**：Apple 验证 0%、实现未验 34%、部分实现 56%、未移植 10%。Agent 执行闭环从未移植转为部分实现，贡献 **1.5 个百分点**；其余 0.4 点来自按源码将已存在的 MCP 管理、备份、Provider 高级配置、iPad 适配和设置基础从“未移植”纠正为“部分实现”。完整 Agent 编排仍缺计划/长任务/Workspace。
- 下一批优先：当前 SHA #91 Apple 结果出来后处理首个真实错误；恢复开发后推进 Agent 计划与后台续跑，再补 iOS 文件夹可见管理、Android Room 数据表迁移和 BetterText/文档实际解析。暂不生成 IPA。

## 当前冲刺增量（2027-01-01）

- 基于 `d762857` 的 #82 (`53137575811`) 已派发到五路验证；Apple interop 首个真实错误是 shared-ui common `PlatformSkillStore.kt` 使用 JVM-only `Map.toSortedMap()`。已改为 `entries.sortedBy` 并在 store JSON 测试中覆盖稳定排序，Android CMP 编译通过。#82 上已经运行的其他 job 未取消。
- 后续本地批次补上 MCP HTTP 404 过期 session 的一次安全重建/重试（`tools/call` 不重试），Android SettingsJson 中九类默认模型/favorite preference 原样传给宿主恢复载荷，并补 Anthropic/Gemini 多工具结果 payload 断言。
- 本地稳定基线 `f344963eab3d1417b695eae245bf98cec92bd70b` 已推送；该 SHA 修复 iOS Room row mapper 的 Kotlin member-extension 方法引用。#81 在此前 `f5db98d` 上失败的首个真实错误已定位并修复；修复后的新 Apple run 尚未成功派发，Windows 本机不能验证 Kotlin/Native。
- 当前未提交批次：Agent 已批准的工具批次中途取消后可从已持久化结果继续（新增回归）；Skill 上下文列出已导入的安全相对资源路径，便于模型调用 `use_skill`；MCP 配置凭据变化后资源/提示请求重新初始化会话；Android full-backup 导入在附件暂存前拒绝大小写不同但 UUID 相同的重复会话。
- 当前完整共享 JVM **485/485** 通过，`:shared-ui:compileAndroidMain` 通过。新批次尚未提交及 Apple ARM64 验证；不生成 IPA。

## 最新集成状态（2027-01-01）

- 最新已推送稳定提交为 `922cce6e3f0cf8114c383ace29f86d3dd8c1e809`（Grok adapter 和 Keychain 注册/设置、Prompt Injection depth 顺序回归）。HEAD 后未提交批新增完整 OpenAI Responses streaming adapter 与 `OPENAI_RESPONSES` profile protocol/model discovery route，以及 Grok model/endpoint/prompt 设置。
- 本机 JDK 21 下 `:shared-core:testAndroidHostTest :shared-ui:compileAndroidMain --offline --no-configuration-cache` **472/472** 通过。Responses decoder+transport 定向测试 8/8，ProfileChatTransport route test 1/1；Android CMP compile 通过。#78 (`53130536346`, `d8dd3e1`) shared JVM/Android Job 已通过，其余 iOS Simulator、ARM64 Framework、Xcode Release app、Apple API interop job 仍排队。#79 (`53131639509`) 精确对应 `922cce6`，等待 #78 concurrency group 释放。当前未提交 batch 新增的 Responses route 及 Grok options 尚未 Apple 验证。
- #76 (`53117911475`) 五路 Apple 验证成功，对应旧 SHA `cc0eea384824d4b4ec71dea4150e2cbd5473b8d5`，不得计为当前 tip 验证。Windows 无法执行 iOS Simulator/Kotlin Native；当前不生成 IPA，也不重写 Git 历史。

## 当前冲刺交接（2026-12-31）

- 已推送基线为 `4414245`。当前本地批新增助手记忆 Markdown 持久化、编辑 UI、按需聊天上下文和六种版本化函数工具，另有 PDFKit、iOS 图片分享、Skills 按需激活与 Function Calling 容量边界。共享 JVM harness **495/495**；`:shared-ui:compileAndroidMain` 通过。iOS 原生代码尚未过 ARM64 编译。
- #58 真实失败是 Media 文案插值和 Speech enum 限定两处源码错误，已修复。#59 的 annotations 明确报告 hosted ARM64 Runner 多次无法取得任务，且提示容量限制；无任何构建步骤执行。
- 下一步：提交推送当前稳定批，为最新 SHA 安排一次免费 Apple workflow；不生成 IPA。

## 2026-12-29 最新集成状态

- 本轮代码提交包括消息 fork、收藏列表/跨会话定位/撤销、复制反馈、Markdown details/流式 math、附件/图像 VoiceOver、iOS speech capture、Cmd/Ctrl+Enter 发送、Cmd/Ctrl+N 新建会话、OpenAI/Anthropic OAuth 401 refresh 单次重试与模型发现、MCP tools/list 分页和 prompts/list/get。详见最新 Git history。
- 当前 JDK 21 shared JVM suite **435/435 通过**；`:shared-ui:compileAndroidMain` 成功。前者为共享逻辑测试，后者只证明 Android Compose source 编译。
- Apple workflow 保留 iOS Simulator tests、ARM64 Framework、Xcode Release `.app` build、Bundle ID/version/architecture 检查和日志 artifact；IPA 创建与上传步骤已移除。Settings、Speech、UIKit bindings 仍待 macOS 编译验证。
- macOS ARM64 run #53 (`52541093565`, SHA `ee35517`) 等待 15m03s 后因 hosted runner capacity 失败，未运行 Native / Framework / Xcode / IPA 步骤。当前较新代码尚待推送并在队列释放后进行一次免费 `macos-26` 构建。
- 仓库现为 Public；当前阶段禁止生成 IPA。Firebase 缺失配置不阻塞 shared/iOS 构建，本轮不生成 APK 或伪造配置。

更新日期：2026-12-27

## 当前接手回合（2026-12-27）

- 当前新增：Android backup 附件路径 resolver→capsule exporter/importer round-trip；conversation 草稿持久化且旧快照默认空；消息标题按记录模型名、精确分支位置和 usage 摘要；OAuth PKCE、授权 URL、auth-code/refresh exchange、state callback parser 与注入 secure-store coordinator；Function Tool Registry、plain-text document attachment builder 和 staged document-store bridge。独立 JVM 套件 114/114 通过。Native framework、iPad UI/真实 Provider 验收仍待 ARM64 CI。
- 本地新增提交包括 `e7ebc9a` PKCE、`2884edc` OAuth HTTP、`162ed83` callback state、`0707d84` Android 附件解析、`d6f1382` 模型标题、`826c2e7` 分支标记、`2cd5578` OAuth body content type、`2cc5580` OAuth coordinator、`8ae73c5` 草稿持久化、`cffbf5b` Function Tool Registry、`0e9a71c` 文档附件 builder、`1cc4cf0` 和 `17db161` 交接记录、`e6fbc70` staged document bridge。当前全套 JVM 114/114；远端 push 及 #35 的 iOS Native 编译在后续记录中核对。
- Actions #33 成功（旧提交 `0dd9e6e`，ARM64 `macos-26`）；#34 是对旧提交 `5a4e6db` 的取消 run（约 4 分钟）。它们都未验证当前 HEAD。
- 公开检查只处理已知阻塞：历史试用 key 无服务方撤销权限/确认，61 项图标及视觉资源的授权来源未核清；据此保持 private，不重复全面扫描或公开仓库。

## 当前开发检查点

- **绿色基线 [#32](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52047988953) 为 81fbfd1**。ARM64 模拟器 26/26、Framework、Xcode、未签名 IPA 通过。路径和校验见 BUILD_AND_RUNNERS.md 尾部。后续 e040bfa 节点校验仅 JVM 验证，全套 32/32。下轮先核对新 IPA 真机聊天及持久化，再继续原版夹具导入、BetterText 适配和原版页面拆分。
- 从 3af9426 继续。先看 `git status -sb`、最新 Actions 及 BUILD_AND_RUNNERS.md 尾部。ae02343 修复 URL 并增加原版分支与富文本辅助逻辑。3a3da42 修正混合 usage 事件。00af5e3 引入独立 JVM 测试和分段 CI。Windows JDK 21 已验证 26/26。
- 公开已授权但因内置试用密钥与资产授权问题保持 private，见 BLOCKERS.md。不得为节约额度直接公开。
- 任务按 TASKS.md 末尾认领，模块边界与迁移约束见 ARCHITECTURE.md。本轮 3 个 GPT-6 Luna 子会话并行，文件互斥，调度者负责接口、构建与集成。
- 真实 API、设备聊天未验收。#25 仅证明旧构建启动。以下历史段落中的“当前”和“最新”均指 3af9426。

仓库：[`yhx122/RikkaHub-Apple`](https://github.com/yhx122/RikkaHub-Apple)，private，branch `main`

## 1. 项目使命与边界（以下为 3af9426 历史交接）

- 产品唯一基线是 `D:\creat\rikkahub-3.4.1` 的 RikkaHub 3.4.1 Android 源码快照。完整移植目标有效，原版实际存在的普通用户/高级功能不因平台困难自动删除。
- 目标是完整、稳定、适合日常使用的 iOS/iPadOS 应用，以 iPad 为先并兼容 iPhone。内部阶段构建不是 Lite/MVP/正式交付。
- 采用 CMP-first 混合结构：CMP 承载可以保留的原版 Compose UI；KMP 承载可移植领域/Provider/聊天业务；SwiftUI/UIKit 处理 Apple 系统集成、沙盒文件、窗口和系统服务。
- `D:\creat\RikkaHub-iOS-Lite` 是聊天体验未达到可用要求的失败产品案例。不得继承其 UI、消息/API 架构；其独立基础代码只有另行核验后才可考虑。
- iOS 最低部署目标为 15.0。API/OAuth 密钥必须留在 Keychain；不得写入 Git、日志或 UserDefaults。TLS 校验不得关闭。工具执行要经过用户许可和平台沙盒，不给模型默认任意权限。
- GitHub Actions 只用现有免费额度，`$0 / Usage blocked` 保护不改；不启用付费 Runner，公开授权已更新，见 BLOCKERS.md。已有仓库级授权允许向当前 private remote 推送项目提交。

## 2. Git 与工作区

交接核查时，`main` 和 `origin/main` 均指向 `9e2bd6d928a562d7f21aca1303f95feb0a394b81`，`git status --short --branch` 为 `## main...origin/main`，没有未提交或未推送的源码改动。远程指向 `https://github.com/yhx122/RikkaHub-Apple.git`。交接文档的提交不包含产品源码。

近期源码提交：

| Commit | 内容 |
|---|---|
| `95e557b` | shared-core 起步：聊天领域模型、SSE 和 OpenAI Compatible transport、Ktor Android/Apple engine。 |
| `bc38cde` | 流式会话生命周期、Keychain 接口/Swift adapter、会话单测；修正之前 coroutine test 调用。 |
| `2191540` | CMP 聊天纵向切片、Provider profile/快照 store 与 Apple adapters。 |
| `d239a89` | Provider 配置切换保留消息树、答案分支选择和配置/快照错误保护。 |
| `9e2bd6d` | Run #28 发现的 selection import 路径和 Header 参数调用修复；尚未被成功编译验证。 |

更早的源码基线、许可证及 Runner 记录见 [`BASELINE.md`](BASELINE.md) 和 [`BUILD_AND_RUNNERS.md`](BUILD_AND_RUNNERS.md)。

## 3. 当前代码结构与接口

### 已存在模块

- `shared-core/`：KMP Android、iOS ARM64、iOS Simulator ARM64 targets。
- `shared-ui/`：CMP Android/iOS shared module；使用 Kotlin 2.5.0、AGP 9.4.1、Gradle 9.6.0、Compose Multiplatform 1.13.0。
- `iosApp/`：SwiftUI app target、UIKit/Compose bridge、Keychain 和文件快照适配；部署目标 15.0。`Info.plist` 有 `CADisableMinimumFrameDurationOnPhone`，此前启动闪退已在 Run #25 版本修复并由用户真机确认。
- `.github/workflows/apple-kmp-framework.yml`：手动触发、默认 ARM64 `macos-26`，可选 ARM64 `xcode-27`；跑 common Simulator test、Release ARM64 Framework、Xcode app、unsigned IPA 和 `lipo` 检查。Runner/JDK/Gradle/Xcode 日志会作为 artifact 留存。

### KMP 公共模型/边界（均是新写或适配，不是原版模型的原样复制）

- `ChatConversation`、`MessageNode`：序列化节点树和答案 alternatives/selected index；含 title、assistantId、时间、配置等基本字段。
- `ChatMessage` / sealed `ChatPart`：目前有 Text、Reasoning、Image、Document、Tool、Audio、Video；`ChatUsage`、`ToolApproval` 也已定义。
- `StreamingChatSession`：`StateFlow<ChatSessionSnapshot>`，实现 send、stop、regenerate、selected branch 与增量文本/推理/用量更新。
- `ChatStreamTransport.stream(conversation, messages): Flow<ChatStreamEvent>`：通用会话到 Provider 的边界；当前 events 有 TextDelta、ReasoningDelta、ToolCallDelta、Usage、Finished。
- `OpenAiCompatibleStreamingProvider`：Ktor SSE Chat Completions 请求/解码起步实现；平台 engine 用 OkHttp/Darwin。覆盖范围不足以声称 OpenAI、DeepSeek 或 Ollama 已通过实际服务验收。
- `ConversationSnapshotStore` / `ConversationRepository`：按 ID 读写/删除单份序列化 JSON；没有 Room schema 兼容、迁移或目录索引。
- `ProviderProfileStore` / `ProviderProfileRepository`：多个 profile 的非秘密 metadata；`CredentialVault`：密钥平台接口。
- Swift adapters：`AppleKeychainCredentialVault.swift` 用 generic password + `WhenUnlockedThisDeviceOnly`；`AppleProviderProfileStore.swift` 写 UserDefaults 非秘密 JSON；`AppleConversationSnapshotStore.swift` 在 app Application Support 原子写 JSON 并设文件保护。

**纵向切片边界：** `RikkaHubAppleRoot.kt` 目前把 provider 编辑、会话加载/保存、聊天显示和输入控件合在一个 CMP root。它仅是继续移植前的集成支架，不是最终产品架构。它固定使用 `primary` 单一会话，Provider profile 也不是原版 Provider 模型。不要为了扩展它而把这套临时 schema 当成最终公共架构。

## 4. 原版实现复用现状

- 直接迁入 shared common 的原版 Compose 组件：`app/src/main/java/me/rerere/rikkahub/ui/components/ui/CardGroup.kt`；只去掉 Android Studio Preview wrapper。Run #25 的旧版本在 iPad 真机显示了 Material 组件。
- 原版 `app/.../ui/theme/Color.kt` 迁到 shared UI；原版 `Theme.kt` 的配色/Expressive 主题实现按 CMP/iOS 边界适配为 `RikkaHubAppleTheme.kt`。Android system bars/dynamic color 仍留在 Android side。
- `RikkaHubAppleRoot.kt` 是新实现，暂时复用 CardGroup/theme，不是原版聊天页面的直接迁移。当前 UI 包含真实 HTTP 代码路径，但这条路径尚无真实 Provider API 测试。
- 原版 `Conversation.kt`、`UIMessagePart.kt`、`SseEvent.kt`、OpenAI decoder 是现有 KMP 类型的设计来源/适配参照，不代表原版数据或协议语义已兼容。
- BetterText 未迁移：目前 message content 用基础 Compose `Text`；Markdown/GFM、LaTeX、代码高亮、完整选择/长文能力均未实现。不能标成“已移植”。
- 应用图标资源经过转换；商标/品牌和第三方资源授权仍需要按 [`BASELINE.md`](BASELINE.md) 的清单审查。
- 逐文件来源和分类持续维护在 [`SOURCE_MAP.csv`](SOURCE_MAP.csv)。

## 5. 最新构建、测试、IPA 与真机事实

### Actions Run #28 与 #29

- [Run #28](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52041214861)，commit `2191540`，ARM64 `xcode-27`，总计约 5m03。Runner/JDK/Gradle 配置成功，随后 `:shared-ui:compileKotlinIosArm64` 失败。错误：`androidx.compose.foundation.SelectionContainer` unresolved；宽屏 `Header(...) { ... }` 被解析成缺少 `onToggle`，lambda 位置被认为应是 `Modifier`。已在 `9e2bd6d` 改成 `androidx.compose.foundation.text.selection.SelectionContainer` 和显式 `onToggle = ...`。
- [Run #29](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007)，commit `9e2bd6d`，ARM64 `macos-26`，job `160913414721`，全 run 2m16。Runner 与 JDK 21 通过，Gradle 1m10 后失败：`shared-core/.../ProviderProfileRepository.kt:59:46` 与 `:59:72`，Ktor `Url.host` 是 nullable `String?`，当前代码分别直接调用 `isNotBlank()` 与 `isEmpty()`。这是当前未修复代码阻塞；没有 Xcode App 或 IPA。日志 artifact [`17948584541`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007/artifacts/17948584541)，Runner details [`17949440086`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007/artifacts/17949440086)。
- #29 workflow 请求 `:shared-core:iosSimulatorArm64Test` 和 `:shared-ui:linkReleaseFrameworkIosArm64`，但在 compile task 失败。不要报告本轮测试通过，也不要报告 #28 修复已经验证。
- Run #29 之后未再运行 Actions；本轮交接未触发新构建。

### 功能验证层级

| 类别 | 当前事实 |
|---|---|
| 已写入源码 | SSE parser、OpenAI Compatible Ktor streaming transport、chat session、messages/alternatives、provider metadata repository、JSON snapshot repository、CMP chat 起步界面、Swift Keychain/metadata/file adapters；见上面的近期 commits。 |
| 已编译 | 旧提交的 `:shared-ui` Framework、Xcode App 和 ARM64 IPA 以前成功。**当前源码头 `9e2bd6d` 未编译成功。** |
| 自动测试 | common tests 已写；最近 test+framework job 在 shared-core 编译错误处终止；没有当前提交的 green suite 证据。 |
| 实际 Provider/API | 未完成；没有用户提供密钥，因此 DeepSeek、OpenAI Compatible、Anthropic、Gemini、Ollama/局域网服务均无本轮实测。 |
| 真机 | Run #25 的旧 IPA 真机启动和基础 Compose 画面已由用户确认；没有聊天、Keychain、数据恢复或当前提交真机验证。 |

最新可用构建产物仍是 [Run #25 IPA artifact `17918491479`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51963353123/artifacts/17918491479)，它来自 commit `7931501`，8.48 MB，SHA-256 `98423c428a873fd4f5fcdef1fa26b3ca4ea2dc674e3eb6f9052377a37112c138`。这是未签名 artifact，用户在设备端用 Sideloadly 签名安装。工作区没有本地 `.ipa`；签名后副本路径不在仓库记录中。该 IPA 不能作为当前聊天代码的安装包。

## 6. 功能进度 / 技术债务

目标范围保持完整，具体逐类状态见 [`FEATURES.md`](FEATURES.md)。目前只有基础构建和第一轮聊天纵向切片；没有任何正式产品功能组达到完整验收。

- 聊天：当前只有单会话文本起步；多会话列表、创建/删除/重命名、消息编辑、完整分支语义和全上下文规则未迁移。
- Provider：profile 可手动输入模型 ID，协议目前只有 OpenAI Compatible 起步实现。Provider-specific 参数、模型发现、Anthropic、Gemini、OAuth、实际 API 错误恢复未完成。
- Persistence：仅 JSON 单快照支架；原版 Room entities/DAO/schema/migrations、导入、备份恢复、多会话索引未移植。
- Rendering：BetterText 的流式 Markdown、GFM、LaTeX、代码高亮、选择与长文本尚未移植。
- Tool/function/Agent：provider wire layer 有 tool DTO/event 起点；完整 tool call/result 生命周期、审批和执行、Agent 循环、MCP、Skills 以及 Workspace/SSH/Terminal/Git 工具均未迁移。模型端 function call 不等于 agent 自主执行。
- Apple experience：已有 SwiftUI shell + CMP controller；尚无成熟多栏导航、Stage Manager/多窗口、file/photo picker、分享、VoiceOver、键盘/触控板等验收。
- Tests：现有测试用例不是运行通过证据。所有功能状态应分开记作源码/实现/编译/自动测试/API/真机。

## 7. 多 Agent 接手建议

### 需要总指挥统一并冻结的接口

1. 与原版 `Conversation` / `MessageNodeEntity` / AI `Message` / `UIMessagePart` 的语义映射和 migration version；先决定保留还是 adapter 转换，不要再扩散当前临时 `ChatConversation` 字段。
2. Provider capability/credential/account/model/catalog 和统一 request/stream/error interfaces；需覆盖多模态、tool call、reasoning、usage 和 OAuth，不可以 OpenAI Compatible 为所有 Provider 的最终模型。
3. Repository 接口：多会话 CRUD、观察/排序/分页、导入/导出、原版 DB migration、原子备份/恢复和冲突策略。
4. UI state/navigation boundary：会话选择、生成事件、平台权限请求；CMP UI 不直连 Apple storage implementation。
5. Tool approval/execution boundary：明确授权、沙盒路径、可审计记录和 Apple 限制，Function Calling 与 Agent 分开验收。
6. 依赖目录、Kotlin/CMP 版本、Xcode workflow 和 `RikkaHubAppleRoot.kt` 的集成所有权。

### 可并行的任务（各自在独立目录/文件组开工）

- BetterText 原版源码/依赖适配调查和 CMP shared renderer 改造；单独处理 markdown/math/highlight/select，不改 provider/model 文件。
- Anthropic 与 Gemini 等 Provider 协议的源码 mapping/transport adapter；先围绕总指挥批准的 transport interface 实现，不碰聊天 UI。
- Apple 文件/照片 picker、分享、剪贴板、语音等 Swift adapters；每种 adapter 以窄 protocol 暴露，不直接更改 shared UI root。
- 原版 Room schema、migration 和导入格式调查；产出字段/兼容性映射，等统一 repository interface 再落代码。
- 原版 Agent/MCP/Skills/Workspace/Terminal/Shell/Git/SSH 功能分组审计与 Apple sandbox 方案设计；工具执行器实现需等待统一 permission interface。

### 高冲突区与协作规则

- 高冲突：`RikkaHubAppleRoot.kt`、`ChatConversation.kt`、`StreamingChatSession.kt`、`OpenAiCompatibleStreamingProvider.kt`、Provider/shared model interfaces、`libs.versions.toml`、两套 shared Gradle 配置、Apple workflow、`FEATURES.md`/`TASKS.md`/`SOURCE_MAP.csv`。
- 一名 Agent/单 PR 拥有一个高冲突接口或文件组。并行工作先提交 mapping/接口 proposal；总指挥先定 contract 再允许多个 adapter 落实现。不要让 Agent 同时编辑 monolithic root、version catalog 或工作流。
- 每个 PR 记录对应的 Android 源路径和改动类别（upstream / kmp-change / ios-platform / new），附最小 compile/test 证据；失败 run 不能被后续 cherry-pick 的绿灯掩盖。

## 8. 下一阶段优先顺序

1. 修复 `ProviderProfileRepository.kt:59` 的可空 host 校验；先让 `:shared-core:iosSimulatorArm64Test` 和 `:shared-ui:linkReleaseFrameworkIosArm64` 通过，再走 Xcode/IPA。此项是当前明确的 CI blocker。
2. 让 `9e2bd6d` 中两个 shared UI 变更进入真实 iOS 编译，并验证当前 UI/Swift adapters 是否都兼容；不能以 #25 旧 IPA 代替。
3. 总指挥复核临时消息/Provider schema 与原版字段后冻结 model/repository contract；把 `RikkaHubAppleRoot` 拆成可维护的 screens/view models。
4. 并行推进 BetterText 和 Provider protocol adapters，另起完整会话库/import/migration 工作；不先做高级工具 UI 空壳。
5. 建设真实服务验证（等待用户提供可安全使用的测试凭据），再进行设备侧聊天/持久化/附件测试。任何密钥不要提交或输出到 logs。
6. 逐组将原版普通功能/高级功能纳入可追踪验收，随后做 iPad 窗口/输入/VoiceOver 完整验收。正式交付仍须包含测试、已知问题、安装指引和最新 ARM64 IPA。

## 9. 入口文档

- 完整范围：[`FEATURES.md`](FEATURES.md)
- 阶段与依赖：[`TASKS.md`](TASKS.md)
- 构建命令/Runner/CI：[`BUILD_AND_RUNNERS.md`](BUILD_AND_RUNNERS.md)
- 来源与许可：[`BASELINE.md`](BASELINE.md) / [`SOURCE_MAP.csv`](SOURCE_MAP.csv)
- 关键决策：[`DECISIONS.md`](DECISIONS.md)
- 逐次实施记录：[`IMPLEMENTATION_LOG.md`](IMPLEMENTATION_LOG.md)

## 2026-12-27 第二阶段更新

- 远端 `origin/main` 已确认可访问，推送前 HEAD 为 `978d9fe`；本地后续已有 picker、staged image、composer、renderer、Function Calling 和事务协调器提交/改动。下一步先集成并推送，自动触发免费 `macos-26` ARM64 workflow。
- JDK 21 / Gradle 9.6.0 离线 shared JVM suite：141/141 通过，包含 SHA-256 空串及 `abc` 标准向量、工具循环、HEIF/AVIF、Android URI round-trip、capsule 未知字段回环、图片消息事务回滚、composer MIME 分流、pin/unpin 和三 Provider 文本附件 wire encoding。不能替代 Native/UI/真机验证。
- #35 (`1cc4cf0`) 首个源码错误是 `AppleConversationCapsuleFileStore.ios.kt` 的 NSData API/opt-in 和 `Pkce.ios.kt` CommonCrypto binding。当前以 NSFileManager API 与 common SHA-256 修复；等待下一次 ARM64 编译验证。
- Android 本地编译被离线环境缺少 Gradle plugin `org.gradle.kotlin.kotlin-dsl:6.6.4` 阻断，尚未到 shared-ui Kotlin 编译阶段。
- Provider wire 层和 Compose root 已注入 image/text document resolver；Android/iOS 实际 reader 限定 app-private roots，image 使用共用格式嗅探/24 MiB cap，text 使用 bounded 1 MiB cap；仍待 Native 编译。
- 文档 common resolver 已将 UTF-8 文本附件以带文件名标记送到 OpenAI/Anthropic/Gemini，执行 MIME、严格 UTF-8 和大小校验。原版 PDF/DOCX/PPTX/EPUB parser 尚未移植。
- shared-ui 历史列表已接入会话弹窗，保留搜索、pin/unpin、rename/delete，并暴露 VoiceOver 选中/操作语义；Compose 目标编译待 CI。
- 仓库仍为 private：已知历史试用密钥没有服务方撤销/确认路径，61 项视觉资源许可与署名仍未核实。只记录这两个已知公开条件阻塞，没有重复做全仓审计；解除阻塞后按授权公开。

## 2026-12-27 — ARM64 集成验证与持续开发

- 已将 `c58a5f1` 推送到 `origin/main`；随后免费 `macos-26` ARM64 workflow #36（run `52083856742`，job `161046660537`）手动派发一次，当前已从 queued 转为 in progress。#36 的源码仍是 `c58a5f1`，不含本批后续提交。
- #36 前已提交：`7cfbbba` 修复 capsule 未知 conversation 字段导出污染；`7526090` 接通 Apple `rikkahub://oauth/callback` one-shot 交付；`688c994` 建立结构化文档的真实 parser adapter 边界；`07269db` 校验 Provider custom HTTP header；`6b76b1a` 增加 search/scrape shared protocol boundary。各提交 `git diff --check` 通过。
- 当前仅确实实现到：文档 parser 抽象和错误边界已实现，PDF/DOCX/PPTX/EPUB 的提取 parser 尚无已验证实现；search/scrape common protocol 已实现，Apple/跨平台真实 SearchService adapter 尚未实现；OAuth URL callback 到 one-shot pending session 已接线，完整 Provider 登录 UI/服务配置仍待接。
- 本轮 UI 新改动：iPad 宽屏加入常驻会话 rail，支持搜索、切换、置顶、新建，并复用会话库持久化提交。尚未纳入 #36，等待下个构建批次验证。
- Windows 当前可用 JDK 25（`D:\App\jdk-25.0.2`）；Gradle 9.6.0 在 JDK 25 下可启动，JDK 27 会因 Groovy 不支持 class major 71 失败。wrapper 已复制到仓库 `.gradle` 用户目录，Gradle 只读复用 `C:\Users\jy202\.gradle\caches` 依赖缓存。最近一次 common JVM 集成 run 已编译 commonMain，随后在新增 MCP test 的 `jsonObject` import 失败；该 import 已于 `32497e8` 修复，待整合重跑。141 tests 仍是旧源码结果。
- 仓库仍保持 private：已知历史试用 key 缺少撤销/服务方确认路径，61 项视觉资源许可/署名仍未核实；无需重复全面审计，解除这两个已知公开阻塞后按授权公开。
## #36 结果更正

- ARM64 `macos-26` run #36（`52083856742`）最终失败，总计 12m11s；失败步骤为 `Run shared core tests on iOS ARM64 Simulator`（57s）。shared UI tests、framework、IPA 步骤均未开始。
- Actions 页面提供的失败 annotation 仅为 Gradle stack trace 尾部和 exit code 1；该 run 的 3.84 KB log artifact 在当前网络/本机下载环境下不可读，尚未取得根异常。不能将本机 JDK 27/Gradle major 71 错误当作 #36 根因。修复与下一次 dispatch 需等首个真实错误证据。
- `e9143e4` 之后本地已叠加 `7cfbbba`、`7526090`、`688c994`、`07269db`、`6b76b1a`、`cf5846e`、`77c6d95`、`8ea80d2`；由于当前终端 DNS 无法解析 `github.com`，这些提交尚未推送。恢复解析后将统一推送，不重新派发无关重复 run。
## 当前集成队列补充

- #36 之后又提交：`e9143e4` iPad 常驻会话 sidebar；`77c6d95` 记录 LaTeX renderer 兼容边界；`8ea80d2` 接入 MCP 工具 function registry；`f10a48d` 为 Provider Gemini 路由前内联 MCP 本地 `$ref`/`$defs` schema。共享 schema 只处理 document-local JSON Pointer，不调用远端工具权限旁路。
- 上述 Android-only search/MCP/Skills/parser adapters 与 sidebar 代码仍需针对性 common tests/Native UI CI；原始 Android room migration、完整 MCP session/OAuth UI 和 LaTeX renderer 未完成。
- 默认 sandbox shell DNS 仍报 `Could not resolve host: github.com`；根据用户此前授权执行的一次网络升级 `git push origin main` 已成功，`origin/main` 现为 `1fef398`。#36 仍是旧 `c58a5f1` 失败结果；待当前 Function Calling/导入批次完成后再 dispatch 一次 free ARM64 run。
## 最新 JVM 集成结果

- JDK 25 / Gradle 9.6.0 / 仓库 wrapper + 只读依赖 cache：shared JVM suite **167/167 tests passed**, 0 failures、0 errors、0 skipped，BUILD SUCCESSFUL；验证范围含 `f2fa051` 多会话导入 rollback assertion。共享 UI Compose、Kotlin/Native、Xcode、平台 file picker 与真机不在该 suite 中。
- `1fef398` 已推送，167-test run 验证至 `f2fa051` common sources；`1fef398` 新增 UI picker 后续待 Native/Compose CI。下一次 native run 等当前稳定批次完成后 dispatch 一次。
## #37 运行状态

- 2026-12-27 17:28 GMT+8 已对推送后 `origin/main=1fef398` 派发 #37（run `52088133222`），workflow input 为免费 `macos-26` ARM64；GitHub 页面确认 request accepted，当前 queued。此次 run 与前一次 #36 使用不同源码批次。运行期间继续做 Function Calling/Android capsule store 工作，不派发重复 job。

## 2026-12-27 第二阶段持续开发批次

- 最新本地提交已推进到 `7d588a7`；本批新增代码包括 Android capsule ZIP reader、OAuth 配置/PKCE/vault UI、Function Calling approval lifecycle、Anthropic/Gemini tool-result turn parity、Gemini missing call ID/model discovery parity、GFM 横向表格和会话历史 Markdown preview。当前尚未推送；远端上次确认为 `1fef398`。
- JDK 25 / Gradle 9.6.0 standalone shared JVM suite **187/187 tests passed**，0 failure/error/skip，覆盖 ZIP/DEFLATE 解析、安全边界、multi-session import transaction、OAuth、Function Calling、Provider discovery/transport、MCP、Skills、markdown helper 和表格布局。执行命令见 BUILD_AND_RUNNERS.md。该结果不包含 shared-ui Native 编译、Xcode、Android host tests、picker 或真机验证。
- #37 (`52088133222`) 只包含 `1fef398`，不是当前本地批次；因 ARM64 hosted runner 容量限制，15 分钟后未获取 runner 而失败，未开始任何 build step。推送本批后派发一次新的免费 ARM64 workflow，避免并行消耗额外 runner。
- P8 现在有 ZIP reader、bounded extraction tests 和 Android app-private file store；跨平台 picker/manifest review/ConversationLibrary import UI、Room adapter 及 Native 验证仍待做。P9 OAuth/Function Calling common 层有 JVM 验证，iOS Swift bridge 与 UI 尚未 Native build。P6 长表格、链接安全、历史预览已加；LaTeX 因 Orcex 精确 compiler/CMP compatibility metadata 不可证和缺本地 renderer bundle，仍未实现。
- Public 条件仍有已知阻塞：历史试用 key 无供应方撤销/失效确认路径；61 项 provider/logo 资源的来源/许可尚未核实。没有重复全仓审计；未满足条件前仓库保持 private，其他开发继续。
- 下一项由 active agent 推进 capsule file picker/批量导入 UI；Provider 继续 model discovery parity；rich text agent继续检查可验证 LaTeX renderer 路线。完成后更新交接、跑针对性测试，集成提交并推送。

## 2026-12-27 后续集成批次

- 代码已推进至 `029bd0d`，远端同步待完成；先前 #37 因 macOS ARM64 runner 容量未启动构建。稳定集成推送后派发一次免费 ARM64 workflow，并并行继续开发。
- 新能力：Orcex GFM LaTeX 公式已接入消息 Markdown，并把 Android SharedPreferences/iOS UserDefaults 持久化开关接入 Root；Android full-backup ZIP bounded reader 与 settings JSON 保真 decoder 完成；Provider 原生 Anthropic/Gemini built-in search request、assistant→conversation default mapper，以及 system prompt/temperature/topP/maxTokens 的请求映射完成；助手 profile repository/typed editor 已有；capsule 导入 UI 已接 Root。全量备份数据库/WAL 仍是 opaque bytes，SQLite/Room restore 未实现。
- 共享 JVM 集成 suite **231/231 passed**（JDK 25、Gradle 9.6；构建成功）。Math、full-backup reader 定向用例也通过。suite 不编译 CMP/Native UI、Swift/Kotlin bridge、系统文件 picker、真实 OAuth/Provider 或 iPad 真机。
- 最新提交包含 provider model discovery 和消息分支 VoiceOver 控件和真实 Provider 模型发现的 Root 接线；模型列表虚拟化以约束大响应的 UI 开销。Conversation history search 现匹配所有消息分支，模型发现选择会回填并通过现有保存操作写入 provider profile；会话历史的 Compose-free 分组/搜索 helpers 及 Function Tool 结果状态也进入 JVM suite。
- 下一步：推送本批集成并派发一次免费 macOS ARM64 build；Native 编译通过后继续附件类型与聊天操作集成。保留 full backup SQLite ingest、真实 OAuth、voice/TTS、MCP/Agent/Skills/Workspace/Terminal/SSH/Git 等后续任务。

- ARM64 #39 ran on macos-26 and failed before tests/framework due to the unresolved androidHostTest type-safe accessor. Replaced it with getByName("androidHostTest"); root Gradle now configures shared-core and shared-ui, then stops at the local machine missing Android SDK. Native verification remains pending a hosted run.

- Follow-up escaped-pipe Markdown table test was added after the 231/231 suite; the current Windows harness attempt is blocked before build startup by Gradle native-platform.dll initialization. Treat that test as awaiting CI verification. #40 was requested cancelled as it uses pre-fix source.

## 2026-12-27 continued sprint

- Added iOS multi-document selection with per-file staging, pure tests for OAuth redirect URI constraints, escaped table-pipe parsing, oversized Markdown link preview cleanup, and long unbroken table-cell width handling. Each agent change has a focused `git diff --check`; the new common tests have not run because local Gradle cannot initialize `native-platform.dll`.
- Core now supports editing the last plain-text user prompt into a new user alternative and streaming a new assistant alternative while preserving prior branches. Tests cover context, branch preservation, and rejection cases, but are awaiting a working JVM/ARM64 test lane.
- Root exposes edit-and-regenerate on eligible final user messages, prevents editing when a tool result breaks the final user→assistant pair, and lets users remove staged attachments before sending. OAuth setup shows redirect validation, requires the saved callback URI before opening authorization, and reports explicit cancellation both from its cancel button and when the app returns from the external browser without a callback.
- `#41` (`52105356856`) ran on free `macos-26` for `62650ac` and failed at `:shared-core:compileKotlinIosSimulatorArm64`. First errors were unresolved `NSData.dataWithBytes` imports and PKCE Kotlin/Native interop opt-in/length conversion. It produced no UI test, framework, or IPA result. Current source fixes are in progress; #40 (`52103613442`) was cancelled as stale.
- iOS interop fixes pushed as `cef2f05`; free ARM64 run #42 (`52107572979`) was accepted and queued on `main`, but it snapshots only `cef2f05`. Later integrated commits through `a0eb3e7`, plus `52bdefe`, `5b53e69`, and `6a24172`, are outside #42. #42 is not validated beyond queue acceptance. Provider discovery targeted JVM tests passed 6/6; full shared-ui compile stopped without output and establishes no broader result. Push latest source and dispatch one current-source ARM64 build. OAuth Bearer authentication works for OpenAI-compatible/Anthropic chat and discovery; automatic token refresh and Gemini OAuth remain absent. Speech currently has only common draft state, without platform recording or UI.

## 2026-12-27 latest sprint checkpoint

- Current HEAD `dbe0191` is local; `origin/main` was `b9948d5` at last push. This batch adds read-only GFM task checkboxes, stricter OAuth redirect authority validation, Android/iOS native speech input wired to the CMP composer, and Exa `search_web`/`scrape_web` registry tools.
- Shared JVM harness passed **272/272** after the latest Exa metadata mapping. This does not establish Native/Xcode or device validation.
- ARM64 workflow #43 (`52109895073`) failed during iOS Simulator UI tests; framework link and IPA packaging did not start. Its source was `27634c3`, before this batch. Dispatch one build for the pushed coherent batch.
- Speech partial/final updates replace the same draft suffix, cancellation leaves the draft unchanged, errors are recoverable, and generation disables the action. Apple/Android target compilation and device behavior remain unverified.

## 2026-12-27 integration checkpoint — ARM64 #45

- `origin/main` is now `782bb64`. After #44 surfaced `shared-ui:compileKotlinIosSimulatorArm64` diagnostics, committed targeted fixes for Markdown renderer API use (`b2b4ba3`), iOS Foundation/Speech interop (`bc4d120`, `a139dcf`), shared UI imports/scopes (`6486a39`), and image/color parsing (`3e5dd8b`). Native interop still needs CI verification, especially remaining Speech enum and document popover bindings.
- User-visible chat/UI updates: one-tap message copy (`fa282f1`) and hiding branch controls unless there are multiple alternatives (`782bb64`). Provider model discovery now filters by ID/name and sorts case-insensitively (`0af646a`, `2f56f2e`).
- Shared JVM harness: **294/294 passed** at `782bb64` (JDK 25, Gradle 9.6.0). This does not compile iOS Native/CMP or verify devices.
- Free ARM64 run #45 (`52114825389`, `macos-26`) was accepted and queued for SHA `fa282f1`; it predates the branch-control and model sorting commits. Do not start another run until #45 finishes or capacity is clear. #44 (`52111759692`, SHA `cfc44db`) failed in shared UI simulator tests before framework/IPA.
- Current high-priority follow-up: validate the newest iOS UI/interop batch in a single ARM64 run; preserve non-text message parts during edit-and-regenerate; continue Provider, attachment import, and rich-message parity. LaTeX rendering, full document parsers, complete Provider CRUD/OAuth validation, MCP/Agent/Workspace/Terminal/SSH/Git, and device acceptance remain incomplete.

### Chat edit follow-up — `f113bc9`

- Android parity fix: edit-and-regenerate now retains image/document/audio/video parts and their order; attachment-only user messages are editable. Assistant, reasoning-only, and tool-result edits remain rejected.
- `EditableMessageTest`: **5/5 passed** with the repository Gradle 9.6.0 harness and JDK 25. No Native or device result is implied.

## 2026-12-27 sprint update — `f884f88`

- Latest pushed tip includes capsule-path policy parity, encoded Apple replacement URIs, import review summaries, pending attachment accessibility, OAuth saved-profile gating, Markdown image failure labels, and expanded code-block state announcements.
- Full shared JVM suite: **303/303 passed** (JDK 25, Gradle 9.6.0). A separate Android host rollback regression test was added for persistence failure/cancellation; `androidHostTest` did not produce output within 60 seconds and was stopped, so that test is still unverified.
- ARM64 #45 (`52114825389`) remains queued on `macos-26` for `fa282f1`, not current `f884f88`. Keep developing while queued; use one latest-tip ARM64 run only after #45 completes or capacity is available.
- Current source preserves image/document/audio/video parts when editing a user message. Provider OAuth does not have Android provider token-auth-method metadata; Android’s `tokenEndpointAuthMethod` applies to dynamic client registration, which this app does not implement.

## Current sprint checkpoint — 2026-12-27

- Local `main` is at `84e9afd` (with `a7c662e`, `cddcd22`, `da2356c`, `a1f04d5`, `9e52df0`, and earlier commits beneath it); the observed `origin/main` is still `739c32e`. `git fetch` currently fails because this terminal cannot resolve `github.com`; retry push once DNS/network recovers.
- Shared JVM suite passed **306/306**, 0 failures/errors at `a7c662e`. This includes assistant reminder/workspace fields, attachment ZIP picker/error policy and earlier chat/Markdown/import coverage. It does not compile Compose Native or validate iOS UI/device behavior. The later `84e9afd` export error-message mapping has not yet been included in that suite run.
- Assistant editor now exposes time reminder enable/interval and workspace ID. Capsule import picker restricts to ZIP archives and gives actionable bounded-size/empty-file messages; export maps expected missing/oversized attachment errors to recoverable Chinese feedback.
- GitHub UI confirms #45 (`52114825389`) failed without acquiring the hosted ARM64 runner due to capacity; #33 (`52052610253`) completed successfully on an older revision. After push, dispatch one `macos-26` workflow for the exact latest SHA. Do not attribute #33/#45 results to this source.
- Remaining verification: Kotlin/Native shared-core/shared-ui simulator tests, framework, Xcode app/IPA, native picker and device. Android host rollback tests remain unverified locally.

## Integration update — 2026-12-27

- Local tip is `b610334`; `5c8c9da` is pushed. Current attachments commits add sanitized document names/media-type counts to import review and rollback already staged attachments on a later archive-preview failure. `4f937aa` reverts the attempted local-date history grouping because the standalone harness lacks the required `kotlinx.datetime` API.
- Shared JVM suite at `b610334`: **307/307 passed**, 0 failures/errors. This does not verify Native compilation, iPad layout, Apple pickers or device behavior.
- ARM64 #46 (`52118799747`) was accepted and queued for pushed SHA `5c8c9da` using free `macos-26`. It predates local attachments updates; do not attribute its result to `b610334`. Avoid dispatching another runner while #46 remains queued/running.
- Next: commit/push the current verified attachments batch, check #46 when useful, and run the next free ARM64 build once on the pushed current tip. Android host rollback coverage still needs Android host test execution.

## Latest integration — 2026-12-27

- Local tip `12e6d16` adds direct confirmed regenerate for an unchanged user message, preserving existing attachments/branch semantics and disabling the action while generation runs. `f9b13bf` now honors the assistant web-search setting by withholding only `search_web`/`scrape_web` definitions when disabled.
- Capsule review now maps validation failures to safe Chinese feedback and guarantees staged-file rollback through cancellation using `NonCancellable` cleanup. New review previews show filtered document names and media counts.
- Shared JVM suite is **309/309 passed**, 0 failures/errors at this source state. The suite does not compile Compose Native root/message UI or Kotlin/Native picker/rollback interop.
- These commits are local ahead of `origin/main`; #46 remains queued at `5c8c9da`. Push this batch and wait for #46 capacity to clear before another ARM64 dispatch.

## Integration checkpoint — 2026-12-27

- Local tip `a30b13f` is a cohesive verified batch: assistant answer regen is confirmed at the final message, reasoning defaults collapsed, OAuth pending state is global across profile switches, and rejected access tokens force a single refresh/retry. Attachment picker failures report partial copies and remove failed temporary output; Android MIME fallback, capsule import/export byte budgets, review errors and cancellation rollback are aligned.
- Shared JVM suite passed **312/312**, 0 failures/errors at `a30b13f`. This covers common protocol/policy code and does not validate Compose Native, Swift interop, Xcode app/IPA, system pickers or iPad device behavior.
- ARM64 #47 (`52119616595`) is queued for SHA `9279d38`; changes after that SHA are not included. Wait for capacity/build outcome before dispatching one run for the current pushed tip.
- Android host rollback tests and real API/device acceptance remain unverified.

## Latest progress — 2026-12-27

- Current shared JVM batch is at `d6533b7`: **317/317 passed**, 0 failures/errors. The harness now resolves `kotlinx-datetime:0.8.0`; common history groups use device-local dates and Today/Yesterday/year labels with timezone-crossing tests.
- Function policy now blocks both advertisement and execution of `search_web`/`scrape_web` when the conversation disables web search. If no tool registry exists, calls receive correlated denial results and the model can continue. Document open failures have platform-specific recovery text; failed image previews can retry.
- #47 (`52119616595`) is building at `9279d38`; `d6533b7` is newer. Its Native result does not cover the current history/provider/attachment batch.
- After #47 releases the ARM64 runner, push this batch and run one current-tip `macos-26` workflow. Native / Xcode / IPA and Android host rollback validation remain open.

## Current handoff — 2027-01-01

- Last pushed `main` / local HEAD at start of this batch: `878057893b2fc27bb628bb2781884e4288ae15d0`. This working tree has a newer uncommitted batch; do not treat it as pushed or Apple-verified.
- Shared JVM: **514/514 passed**. `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL** with Kotlin incremental compilation disabled after the incremental snapshot path failed.
- Apple #60 had no runner. #61 on `xcode-27` acquired ARM64, passed shared-core Simulator tests, and exposed a shared-ui compile error in the iOS memory store. The local atomic file-write fix and iOS SQLite/WAL decoder need a new macOS ARM64 run.
- Current batch includes memory consolidation, EPUB extraction, MCP envelope validation, chat keyboard shortcuts, Android backup row mapping, and iOS speech-capture disposal cleanup. Backup SQLite/WAL decoder and its UI integration are still being developed. No IPA has been generated.
- Next: finish scoped integration, rerun shared JVM after any common changes, commit/push one stable batch, verify `origin/main` SHA, then dispatch one `xcode-27` run. Check queue only through the API; stop actively waiting at 120 seconds and continue coding.

## Follow-up handoff — 2027-01-01

- #62 on `xcode-27` acquired ARM64 at SHA `e59a9924150da69f94c498509baccd55cdf45179`; shared-core Simulator passed; shared-ui failed on unresolved `kotlinx.cinterop.getPointer` in iOS memory persistence. The local `.cstr.ptr` fix is not yet Apple-verified.
- New uncommitted batch adds iOS + Android SQLite/WAL reading for Android full backup, per-conversation import review with attachment staging, LaTeX streaming-source alignment, and `cancel-in-progress: false` workflow protection. Settings restore is not implemented; current Android backup UI previews settings only.
- Shared JVM is **514/514** and Android shared UI compile passed at current local source. Native C interop, iOS Simulator, Framework, and Xcode checks need the next stable SHA.
- Keep #62 terminal and unmodified. After this batch is stable, commit and push normally; verify remote main. Dispatch one `xcode-27` validation for that new SHA, and stop active queue waiting at 120 seconds.

## Current Native fix handoff — 2027-01-01

- #63 on SHA `2fbed0864a9da948756e2f3630eeec2bc1cd531e` got a real `xcode-27` ARM64 runner and failed compiling shared-core iOS code before simulator tests. First error: SQLite opaque forward declarations used the generated C package instead of `cnames.structs.*`. Follow-on errors: unsupported `ByteArray.isNullOrEmpty()` and missing `addressOf`. Fixes are in the current local batch, not Apple-verified.
- Current uncommitted settings-import work now presents a second confirmation, imports supported assistant/provider data, routes API keys and custom headers through CredentialVault, and reports unsupported Android account token mappings. Preference whitelist is preview-only; V1-V5 Android settings migration is outstanding.
- Targeted settings tests **3/3** and Android shared UI compile passed. Keep the next Apple workflow to one run after normal commit/push and SHA verification.

## 2027-01-01 stable batch — Android settings migration and MCP credentials

- Ported Android SettingsJsonMigrator V1–V5 for full settings snapshots and applied it before Apple backup import planning; preserves unknown fields and routes migrated quick messages through the safe preference whitelist.
- MCP request-header removal now restores the original vault secret if profile persistence fails, and reports rollback failure separately.
- Shared JVM suite: **526/526 passed**. `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL**. MCP commonTest was not runnable on Windows because shared-ui has no JVM test target; Apple simulator validation is pending.
- Apple workflow #64 runs `5ad5be9` on `xcode-27` and is in progress. It predates this batch; do not cancel it. No IPA is being generated.

- #64 (`53099778123`, `5ad5be9`, `xcode-27`) acquired ARM64 and passed runner/JDK validation, then failed in `:shared-core:compileKotlinIosSimulatorArm64` at `AndroidFullBackupSqliteDecoder.ios.kt:164`: the `readRows` block returned `Unit` instead of `List<SqlRow>`. Fixed by ending the loop on `SQLITE_DONE` and returning the collected rows after the loop. #65 was still queued on the pre-fix SHA; it will be replaced once the fix is pushed.

## Runner queue policy and import/security follow-up — 2027-01-01

- #64's SQLite row-loop return error is fixed in `2cebec0`. One run (#66) was dispatched for that corrected SHA on the toolchain-compatible `xcode-27` runner. Leave it queued in the background after 120 seconds; do not cancel after allocation. `gh` is unavailable in this Windows shell and direct GitHub API DNS resolution failed, so no fresher status was obtainable here.
- Android settings import rejects stale review plans before writes, compares IDs case-insensitively, and skips duplicate profile IDs together with credentials. Adapter tests: **5/5 passed**.
- MCP header-secret save checks rollback results when profile persistence fails; four common tests cover save, cleanup, restore, and rollback failure. `git diff --check` passes; the current Windows Gradle invocation produced no output and was stopped, so these MCP tests remain unverified locally.
- No newer Apple compile, Framework/Xcode result, or IPA is available for the latest source.

## Latest integration — 2027-01-01

- Restored GitHub DNS/HTTPS, fast-forward pushed `13621255b9eb73c770618d7d19c391891bb570d4`, and verified remote `main` equals local HEAD.
- MCP header save/retry state and chat draft-race work are integrated locally. Full shared harness: **533/533 passed** after filtering out nested Kotlin helper classes that JUnit had incorrectly discovered as separate tests. The MCP state suite is **11/11 passed** (including four header transaction cases); `:shared-ui:compileAndroidMain` succeeded.
- #66 ran on `xcode-27` ARM64. Shared-core iOS Simulator tests passed; shared UI then failed first at `DocumentAttachmentAction.ios.kt:77` (`Unable to call non-designated initializer as super constructor`). The code now calls the inherited designated `QLPreviewController(nibName = null, bundle = null)` initializer. This fix and current uncommitted batch await a fresh SHA validation; do not re-run #66.
- No IPA generated. The full-suite run before the harness filter found 37 JUnit initialization errors from nested fixture classes; after adding explicit top-level test-class includes, all 533 real tests passed.
- Provider model discovery now canonicalizes OpenAI/Anthropic/Gemini list URLs when a configured base already contains `/chat/completions`, `/v1/models`, or `/v1beta/models`; targeted discovery tests **13/13**, full shared harness **534/534** passed. #67 for SHA `3a7f513` remains in progress; no second run has been dispatched.

### Current sprint continuation — 2027-01-01

- Stable pushed SHA is `0772076e7d14820526212bdee37ffc1cfa9fec04`. It adds transactional Provider deletion with CredentialVault cleanup, query-preserving model discovery, chat draft merge and duplicate message-ID validation, MCP browser retries, and the missing shared UI coroutine-test dependency.
- Run #67 (`53103871203`, SHA `3a7f513`) acquired `xcode-27` ARM64, passed shared-core Simulator tests, then failed compiling shared UI tests because `kotlinx.coroutines.test` was missing. The dependency fix is in `0772076`; one run #68 (`53106026895`) is active on that SHA.
- The next local feature batch adds safe legacy-primary recovery from an unreadable conversation library, OAuth reserved-parameter/state protections, and validation before inserting MCP prompt text. Shared JVM suite: **546/546 passed**; `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL**.
- A follow-up stable SHA `70878a50c855c04cd0efa346e96cc2638792ac9d` is pushed and has one ARM64 run #69 (`53106831796`) pending; #68 remains active on `0772076`. No run is duplicated for either SHA.
- The current local batch protects the outgoing conversation snapshot during chat switches/imports, preserves assistant defaults when changing Provider, ignores stale MCP Prompt preview results, and deletes MCP servers with transactional header-secret cleanup. Full shared JVM suite: **554/554 passed**; `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL**. These newer changes await normal push and a separate, single Apple validation once runner scheduling permits. No IPA is generated.
