# 实施日志

## 2026-12-26 — 工程导入与启动记录

- 已创建 `D:\creat\RikkaHub-Apple`，导入 3.4.1 源码基线；统计 1,579 文件、600 目录。
- 已保留根许可证、原版资源和现有模块结构；添加 `PORTING.md` 及 `docs/porting/` 迁移记录。
- 已新增跨平台工程忽略规则，覆盖 Apple/Gradle 构建产物、服务配置和签名材料；原版规则保留。
- 已建立 `TASKS.md` 任务依赖表；目前 P1（Runner/Xcode/Kotlin 工具链决策）阻塞 P2/P3 的真实工程配置。
- 已初始化本地 Git `main`；当时尚未配置 remote 或触发 GitHub Actions。仓库级 Git author 已配置，全局配置未修改。
- 未修改原版源码目录或旧 Lite；未安装本机依赖。

## 2026-12-26 — 方案 A 与额度核验

- 用户选择保留 Kotlin 2.5.0 / AGP 9.4.1 / Gradle 9.6.0，iOS 使用 ARM64 `xcode-27` Runner。
- GitHub 账户页面只读显示 Free included compute `$12`/月；初次核验本月 Actions 18 分钟、毛 `$1.12`、实付 `$0`。Actions `$0` budget 显示 `Usage blocked`，没有调整。
- 可见 included compute 余量估算 `$10.88`；共享额度会随其他使用变化。之后的实际 run 与最新核验见下方记录。
- 账户 GitHub noreply 身份已写入本地 `.git/config`，全局 Git 配置未修改。

## 2026-12-26 — KMP/CMP 首轮集成

- 新增 `:shared-ui` KMP/CMP 模块，保留 Kotlin 2.5.0、AGP 9.4.1、Gradle 9.6.0；配置 Android、`iosArm64` 和 `iosSimulatorArm64` targets，框架名 `RikkaHubSharedUI`。
- 按 AGP 9 要求使用 Android-KMP library plugin；Compose Multiplatform 1.13.0 / Material 3 1.5.0。
- 将原版 `CardGroup.kt` 和 `Color.kt` 移到 `shared-ui/src/commonMain`，保留包名及组件实现；仅移除 Android Studio Preview wrapper。Android app 增加 `:shared-ui` 依赖；主题系统栏/动态取色仍留在 Android 层，共享 `LocalDarkMode` 状态放到 commonMain。
- 禁用导入的 daily/release Actions workflows，避免误跑 schedule、Android 发布流程和 secret 写入脚本。新增手动触发的 ARM64 `xcode-27` framework workflow 与 Intel `macos-15-intel` check workflow。
- Gradle 配置与 Native link 尚未编译；首轮 cloud run 验证了 runner 环境，但在 Gradle 启动前失败，因此没有 framework 或 IPA。工作流只在私有仓库手动运行，Actions budget 保护保持不变。

## 2026-12-26 — 私有 remote 与首轮云端验证

- 建立并验证 private remote [`yhx122/RikkaHub-Apple`](https://github.com/yhx122/RikkaHub-Apple)，无协作者、仓库 secrets 或签名材料；推送 `51c578d`、`c1b81ca`。未创建公开 remote。
- run [`51938225962`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51938225962) 排队约 4 分 50 秒、无 runner step 后取消。run [`51938866582`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51938866582) 验证了 ARM64 `xcode-27`、Xcode 27/iOS SDK 和 JDK 21；因 `gradlew` executable bit 缺失而未启动 Gradle。日志 artifact 已上传。提交 `c1b81ca` 修复 executable bit。run [`51939582958`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51939582958) 在排队约 5 分 44 秒且未启动任何 runner step 后取消。
- 最新账户账单只读核验：macOS 19 分钟、毛额 `$1.18`、计费 `$0.00`；Actions storage 约 `0.02 GB-hours`、计费 `$0.00`。预算 `$0` / `Usage blocked` 保持未改。该用量是共享账户的汇总快照。
- 结果：暂无 Gradle 配置成功证据、Kotlin/Native framework、Xcode app 或 IPA。下一次构建需等 runner 可用后再手动执行；不通过降低原版 Kotlin/AGP/Gradle 版本规避问题。

## 2026-12-26 — 最新提交核对与 ARM64 队列重试

- 远端 `main` 最新提交经 GitHub Commits 页面核对为 `97849ad`，与本地 `main` 一致；本地工作区干净。`git ls-tree HEAD gradlew` 显示 mode `100755`，可执行权限已保留。
- GitHub Actions 状态页当时显示 All Systems Operational。账单页显示本月 gross `$1.18`、included usage 抵扣 `$1.18`、应付 `$0`；按仓库分组 `RikkaHub-Apple` gross `$0.06`。Actions budget 仍为 `$0.00` / `Usage blocked`。触发前后账单概览未变化。
- 最新唯一一次手动重试 [`51941574838`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51941574838)，基于 `97849ad`，GitHub 收到 dispatch 后持续排队 7 分 11 秒；没有 Runner step 或 Gradle 日志，随后取消。Actions 整体 Operational 与该账号的特定 Runner 可用性不是同一保证。
- 本机 Gradle/JDK 检查没有可用结果：PowerShell `java -version` 进程在本机环境中无响应后已中止；未安装或改动 JDK。此前确认本机仅有 Java 8 shim，缺少所需 JDK 21。
- 阶段结论：Runner 分配未通过；Gradle、Kotlin/Native、CMP、Framework、Xcode App、IPA 均未通过构建验收。保留 Kotlin 2.5.0 / AGP 9.4.1 / Gradle 9.6.0 / Xcode 27，不降级；等待合理时机后再尝试一次。

## 2026-12-26 — Compose Multiplatform ARM64 Framework 成功

- 重新检查当前远端 `main` 与 GitHub Actions 后，确认 `07cf0ab` 是远端最新提交；此后本地进行原生 app host 和 unsigned IPA 的正式构建集成。
- `xcode-27` run [`51949725681`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51949725681) 在约 25 秒排队后启动。Host 为 ARM64、3 CPU、7 GiB RAM、macOS 27.0.1、Xcode 27.1/iOS SDK 27.1、Temurin JDK 21。
- 真实执行 `:shared-ui:compileKotlinIosArm64` 和 `:shared-ui:linkDebugFrameworkIosArm64` 均成功；总构建耗时 7m31s，`lipo` 验证 Framework 包含 arm64。Kotlin 2.5.0、AGP 9.4.1、Gradle 9.6.0 与 CMP 1.13.0 均保持。
- 修正 CMP Material 3 依赖坐标为 KMP 发布物后，无需删除 CardGroup 或简化其 API 即通过 iOS Kotlin 编译。此次证明的是 framework 编译链路，尚未证明 Xcode App、IPA、签名、安装或真机运行。
- 新增 SwiftUI/UIKit 容器并将原版 CardGroup、Material 3 Expressive 主题及 Sakura 色彩接入 shared UI；workflow 增加 Release framework、Xcode App、unsigned IPA 与 arm64 校验步骤。等待下一次唯一串行 CI 运行验证。

## 2026-12-26 — Release Framework 成功，Xcode Scheme 修正

- Run [`51951863640`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51951863640) 基于提交 `589f73b`，`xcode-27` ARM64 runner 快速分配；Xcode 27.1、iOS SDK 27.1、JDK 21 检查通过。
- `:shared-ui:compileKotlinIosArm64`、`:shared-ui:linkReleaseFrameworkIosArm64` 均成功；Gradle 报告 `BUILD SUCCESSFUL in 6m55s`，`lipo` 确认 release framework 为 arm64。
- Xcode App 命令使用 `-target` 和 `-derivedDataPath`，Xcode 要求指定 scheme，故 App 步骤快速以 exit 64 退出；没有 App 或 IPA。保留 runner、Gradle、Xcode logs，具体错误已归档到构建记录。
- 已添加显式共享 Xcode scheme，workflow 将使用 `xcodebuild -list` 核验 scheme，再通过 `-scheme RikkaHubApple` 编译。下一次单独手动触发用于验证 Xcode App 和 IPA。
- 修复提交 `b69583b` 已推送。`xcode-27` run [`51953140635`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953140635) 等待 Runner 3m03s、没有任何执行 step 后取消；这是排队中止，不计为 Xcode 编译失败。下一次只触发一个 `macos-26` ARM64 job，复用同一代码修复验证另一套 GitHub 主机配置。

## 2026-12-26 — macOS 26 Release Framework 链接成功，架构检查脚本修正

- Run [`51953630429`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953630429) 基于 `e670616`，ARM64 `macos-26` runner 快速分配。实测 ARM64、3 CPU、7 GiB RAM、macOS 26.7.3、Xcode 26.6/iOS SDK 26.5、Temurin JDK 21（环境检查通过）。
- Gradle 配置成功；`:shared-ui:compileKotlinIosArm64` 和 `:shared-ui:linkReleaseFrameworkIosArm64` 完成，Gradle 输出 `BUILD SUCCESSFUL in 7m20s`。该步骤共 7m31s，run job 共 8m52s；Gradle/Kotlin cache 命中并恢复约 1.47 GiB，耗时 1m02s。
- Job 随后在 `lipo -verify_arch arm64 "$framework"` 处退出：Xcode 26.6 的 lipo 将 Framework 路径识别为架构规格并报告 `unknown architecture specification flag`。因此这不是 Kotlin/Native 或 CMP 编译失败；由于步骤顺序，Xcode App 和 IPA 尚未执行。Framework log artifact [`17914112938`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953630429/artifacts/17914112938)，runner-details artifact [`17914347376`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953630429/artifacts/17914347376)。
- 将 Framework、App 和打包后 IPA 中可执行文件的架构核验改为 `lipo -archs` 输出并显式检查 `arm64`，避免可变参数 `-verify_arch` 把文件路径解释为架构名。下一次只重跑一个 `macos-26` 构建，验证脚本修复后继续经过 Xcode 和 IPA 阶段。

## 2026-12-26 — 首次完整 KMP/CMP iOS ARM64 IPA 构建成功

- 远端 `main` 当时最新提交 `4a53220`。先后按单配置、退避方式尝试 `macos-26`、`xcode-27`、`macos-15`；排队无 Runner step 的 #17、#18、#19 和 #21 均记录为队列问题并取消，没有误报为编译失败。
- `macos-26-intel` run [`51956876832`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51956876832) 快速分配，host 实为 x86_64/4 CPU/约 14 GiB/macOS 26.7.3/Xcode 26.6/iOS SDK 26.5，JDK 21 和 Gradle 配置通过。Kotlin/Native 明确不支持 `macos-x86_64` 并禁用 `iosArm64` 与 `iosSimulatorArm64`；记录为 host 架构阻塞，之后转回 ARM64 runner。
- `macos-26` run [`51958086082`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082) 在快速分配后 7m43s 完成。Host 为 ARM64、3 CPU、7 GiB、macOS 26.7.3、Xcode 26.6、iOS SDK 26.5、JDK 21。Gradle Release `iosArm64` CMP Framework link 成功，`RikkaHubSharedUI.framework` arm64 检查通过；Xcode Release app build 成功；签名关闭状态下打包 IPA，并从 IPA 解出的 app executable 再次通过 arm64 检查。
- IPA artifact [`17915802702`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17915802702) 大小 8.45 MB，GitHub artifact SHA-256 `e8bfabbf4e1a3bb12611879311d24e4059e0208bbf116130e2c1d90335884817`。Gradle log [`17916385840`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17916385840)、runner details [`17916645016`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17916645016)、Xcode log [`17915074487`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17915074487) 已留存。
- 本次运行期间未改账户预算或启用付费 runner。该 macos-26/Xcode 26.6 端到端成功，但低于 Kotlin 2.5.0 官方列出的 Xcode 27.0 兼容版本；因此记为实测可用配置，不把它标成官方支持矩阵认证。Xcode 27 runner 仍保留用于后续完整链路复验。
- 将手动 workflow 默认 runner 从 `xcode-27` 改为已证明 Framework→App→IPA 完整成功的 `macos-26`；`xcode-27`、Intel、macos-15 等选项仍保留供单次诊断。没有降级 Kotlin/AGP/Gradle、没有改 Android 原版源码或移除原版 UI 模块。
- 这一成功只验收构建链路。IPA 是未签名包，尚未验证设备安装、启动、真实聊天功能或完整产品体验。

## 2026-12-26 — iPad 启动崩溃定位与 plist 修复

- 用户提供的 iPadOS 27.2.1 crash report 为启动后约 0.1 秒发生的 `EXC_CRASH / SIGABRT`。`lastExceptionBacktrace` 指向 Compose `androidx.compose.ui.uikit.PlistSanityCheck`，随后栈进入 `ComposeContainer.initializeComposeScene`、`CMPViewController` 和 SwiftUI 的 hosting view；这是 CMP 场景初始化阶段抛出 Kotlin 异常后 abort，不是 arm64 或签名加载失败。
- 检查 `iosApp/Info.plist` 发现缺少 Compose Multiplatform 要求的 `CADisableMinimumFrameDurationOnPhone`。[JetBrains UIKit integration docs](https://kotlinlang.org/docs/multiplatform/compose-uikit-integration.html) 说明该属性应加入 Info.plist，缺失时 app 会在运行时崩溃。已添加 `<key>CADisableMinimumFrameDurationOnPhone</key><true/>`，并验证 plist XML 和布尔值。
- 修复提交 `a51bdcf` 已推送到现有 private remote。手动构建 run [`51961253854`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51961253854) 使用 `macos-26`，排队 4m22s 后在没有 Runner step 的情况下取消；这不是构建失败，也没有新 IPA artifact。待 Runner 可分配后再手动重试，届时仍需在 iPad 上安装新 IPA 验证启动。

## 2026-12-26 — Run #25 真机验收与完整产品开发启动

- GitHub Actions [Run #25](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51963353123) 基于 `7931501`，`xcode-27` ARM64 job 成功（8m57s；run 总耗时 9m03s），生成 8.48 MB 未签名 ARM64 IPA artifact [`17918491479`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51963353123/artifacts/17918491479)，SHA-256 `98423c428a873fd4f5fcdef1fa26b3ca4ea2dc674e3eb6f9052377a37112c138`。用户确认该 IPA 经 Sideloadly 签名安装后，在 iPad15,7 / iPadOS 27.2.1 正常启动；CMP、Sakura 配色、Material 组件和中文渲染正常，之前的启动崩溃不再出现。此验收证明基础安装和启动链路，不证明聊天/API等产品功能完成。
- 新增 `:shared-core`，按原版 `Conversation`、`UIMessage`、`UIMessagePart` 和 OpenAI Chat Completions/SSE 实现做 KMP 适配：可序列化消息树与分支、流式文本/推理更新、SSE parser、OpenAI Compatible 请求和流事件；加入 OkHttp/Darwin 平台 HTTP client adapter，保持 TLS 默认校验。
- 当前 Provider 适配只覆盖通用 Chat Completions 起步面；图片仅接受已物化的 HTTP(S)/data URL，文档/音频/视频需要后续平台 adapter，未连接 UI、Keychain、会话数据库或真实 API，也没有宣称 DeepSeek/Ollama 等通过验收。
- 增加分支、JSON round-trip、SSE、请求编码和 MockEngine 流式测试；Apple 手动 workflow 将先运行 `:shared-core:iosSimulatorArm64Test`，再链接 Release ARM64 Framework 并构建 App/IPA。该新链路尚待 CI 验证。

## 2026-12-27 — 持久化聊天界面接入与 Run #27 修复

- 基于 `bc38cde` 手动运行的 GitHub Actions [Run #27](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52038691996) 成功分配 ARM64 `xcode-27` Runner，主机/JDK 步骤通过；Gradle 在 `:shared-core:compileKotlinIosSimulatorArm64` 和 `:shared-core:compileKotlinIosArm64` 失败，Xcode/IPA 步骤未执行。首个错误是 Kotlin/Native commonMain 上 `HashMap.toSortedMap()` 不可用，其余为连锁推断错误；已替换为 `toList().sortedBy`。
- 新聊天 CMP 入口接入 Provider profile 编辑、多 profile 选择、Keychain 凭据、真实 OpenAI Compatible SSE 发送/停止/重新生成，以及 app-private 会话 JSON 快照。Profile 元数据进 UserDefaults，密钥单独走 Keychain；会话快照读取失败时禁止发送，避免覆盖损坏文件。新增 repository round-trip 测试。
- 以上新界面和 Swift adapters 尚未通过云端编译；没有真实 API 密钥，真实服务请求/流式行为和 iPad 交互仍未验收。当前仅实现 OpenAI Compatible wire format，原版 Provider 协议、BetterText、完整会话列表/数据库与 CRUD 仍待迁移；该切片不代表完整聊天产品完成。

## 2026-12-27 — 会话状态保护与消息分支交互

- 继续完善 CMP 聊天界面：Provider profile 切换更新会话配置而不重建/丢弃消息树；生成期间禁止切换，消息节点的多个答案可切换分支。为会话配置和分支选择新增 common tests，尚未运行 CI。
- 加入会话保存失败状态；如果已有快照无法解码，持久化 collector 不写入新空会话，保护原文件。Apple app-support 快照写入后设置 `completeUntilFirstUserAuthentication` 文件保护。
- Profile metadata 校验非空唯一 ID、HTTP(S) host 和 active profile；拒绝 URL userinfo/query/fragment，避免把凭据放进 UserDefaults。自定义 header 只持久化名称，值从 CredentialVault/Keychain 读取。此实现和 Swift 文件属性均待 CI 编译验证。

## 2026-12-27 — Run #28/#29 编译诊断与项目交接

- 只读核对远端 `main` 为 `9e2bd6d928a562d7f21aca1303f95feb0a394b81`；本地 `main` / `origin/main` 一致，工作区在交接文档编辑前干净。最近提交：`bc38cde` 流会话/Keychain、`2191540` CMP 聊天纵向切片与快照 store、`d239a89` 会话状态保护和答案分支、`9e2bd6d` 修复两个 CMP 编译调用错误。
- Run #28（`52041214861`，基于 `2191540`，`xcode-27`）Runner/JDK 通过，Gradle 到 `:shared-ui:compileKotlinIosArm64` 失败：旧 `SelectionContainer` 导入无法解析，宽屏 `Header` 的 trailing lambda 被当成 `Modifier` 参数。两处已在 `9e2bd6d` 改为 Foundation text selection 包路径及命名 `onToggle` 参数；Run #29 未执行到 shared-ui 编译，因此这项修复仍未验证。
- Run #29（[`52042235007`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007)，基于 `9e2bd6d`，ARM64 `macos-26`，job `160913414721`）Runner/JDK 通过；Gradle 失败于 `:shared-core:compileKotlinIosArm64`。明确错误是 `ProviderProfileRepository.kt:59:46` 和 `:59:72` 对 nullable `Url.host` 调用 `isNotBlank()` / `isEmpty()`。Simulator tests 与 Release Framework 未获成功证据；Xcode 和 IPA 步骤均未执行。日志 artifact [`17948584541`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007/artifacts/17948584541)，runner details [`17949440086`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007/artifacts/17949440086)。
- 本交接回合只更新文档；没有改 Kotlin/Swift 源码、触发 workflow、等待 CI 或更改 Actions 预算。当前失败修复留给新总指挥与开发 Agent。

## ae02343 后续集成

- 三个 GPT-6 Luna 按文件组隔离，调度者独占构建及集成。修复 Ktor 可空 user/password 与空 authority，新增消息分支操作、Markdown 预览和引用判断，新增 shared-ui 模拟器测试任务。
- 本机通过 Gradle 9.5.1 分发包内 Kotlin 2.3.20 编译器与 JDK 27 直接运行 MessageNodeOperationsTest 四个方法，临时断言替身下 4/4 通过。未使用 Gradle 9.6.0 wrapper，不能据此确认 Native 或序列化兼容性。
- 在 3af9426 历史上进行公开前初筛。未公开，未调用内置服务。处置事项见 BLOCKERS.md。

## 00af5e3 之后

- 81fbfd1 将 Ktor 流事件改为 channelFlow + buffer(0)，保留逐条背压，增加 Native XML 留存和完整测试异常日志。不能仅从 #31 的 IllegalStateException 断言根因。
- OriginalMessageNodeJsonImporter 只检查传入的 Room 行、节点排序、UUID、角色、分支和 part 结构。未知 part 保留 JSON 树，不能保证原始字节布局。错误不回显原始 ID。未接触用户数据库。
- Windows 离线全套 JVM 32/32 通过（新增迁移 6 项），报告由 tools/apple-shared-tests 生成。#32 启动时不含新增迁移代码。

## 2026-12-27 — 持续开发接手

- 当前本地 HEAD / 缓存追踪引用：`0dd9e6e Add shared GFM chat Markdown renderer`。其前序提交已接入多会话库、按标题搜索/重命名/删除确认/会话草稿、OpenAI Compatible/Anthropic/Gemini transport、Provider 模型发现和原版 conversation JSON 只读校验。按现有实现更新 FEATURES.md，不重复开发已有纵向切片。
- CMP streaming Markdown 代码区域增加两项边界测试：围栏元数据与缩进结束符；四空格围栏样式正文和 CRLF 保留。
- Anthropic `message_start` 用量映射新增 `cache_creation_input_tokens` 与 `cache_read_input_tokens` 累计到 `cachedTokens`，MockEngine 回归值为 6。
- Windows/JDK 21 独立 JVM 工程对以上当前 shared-core/richtext 代码全量运行：58/58 通过（16 套件，0 失败/错误/跳过）。这是 JVM 证据，不是 Apple Native 构建或真实服务/真机证据。
- 原版导入器复核未发现可证实缺陷，因此无导入器源码变更；导入测试包含在上述全量 JVM 通过结果中。
- Gemini `parts[]` 中带 `thought: true` 的文本现在映射为 `ReasoningDelta`，普通片段仍映射为 `TextDelta`，保留事件顺序；新增 MockEngine 用例，全量 58/58 重跑通过。
- 复核原版 Android backup/export：聊天 Markdown/图片导出是有损的；Android app backup 是整库级。行级无损会话导入仍需所有 alternatives 引用的附件载荷与安全路径映射，方案见 `CONVERSATION_IMPORT_CONTRACT.md`。BetterText v0.1.6 依赖在本机 Gradle cache 无 artifact/variant metadata；未能验证 iOS 支持，不添加猜测依赖或公式占位。
- Actions #33 经登录浏览器确认为 `0dd9e6e` 上 macos-26 ARM64 成功；其后的本地提交未进入该 run。VPN 全局模式恢复后 `git ls-remote` 成功，Git push 通路已恢复。
- 当前增量：新增原版 conversation capsule 校验/附件映射/暂存提交协调器，Provider 原生 Anthropic/Gemini Function Calling 和消息复制入口；对本地完整 suite 72 项执行，72/72 通过。新 commits `71bcb5f`、`991fbde`、`31f8a6c`、`07ae686` 尚待统一推送和 #34 ARM64 CI。
- LaTeX renderer 依赖未添加：本地 Gradle 缓存没有可核验 artifact/module metadata，无法确认当前 Kotlin 2.5.0、Compose Multiplatform 1.13.0 的 iOS variants/API。OAuth PKCE 未实现：当前只有 JVM 专用 Bouncy Castle 依赖，未找到安全 commonMain crypto；不以普通随机数替代。
- 后续增量：iOS Application Support capsule attachment store（隔离 stage/提交/回滚，并提供安全 batch ID 的 abandoned-stage cleanup API）、Android capsule exporter/importer round-trip、assistant snapshot 类型化 patch 和 CommonMark fence/URI policy 覆盖；JVM 全套最终 80/80 通过。相关 commits `94caea9`, `9a23619`, `1f891ef`, `0b2dee3` 和当前变更待统一推送；#34 已取消，需新的 ARM64 run 验证 Foundation API。
- 再后续增量：纯文本/Markdown/JSON/XML/YAML importer（MIME allowlist、1 MiB 默认 cap、严格 UTF-8）、“选择并复制”消息 sheet 和更多 Markdown 边界测试；最终 JVM suite 85/85 通过。当前新 commits 至 `7e9583a` 与文档/导入校验改动待推送；#34 已取消，新 ARM64 run 尚未触发。
- GitHub 公开前置条件仍不满足：BLOCKERS.md 所列内置试用密钥历史、资源授权清单和账户设置复查均未解决；当前环境没有密钥服务方撤销接口。未公开、未改写历史、未触发 Actions。
