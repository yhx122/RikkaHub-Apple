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
