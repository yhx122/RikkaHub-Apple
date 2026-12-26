# 构建工具链与 Runner 决策

## 工具链与兼容性

| 工具 | 使用版本 | 状态 |
|---|---:|---|
| Kotlin / Kotlin Gradle Plugin | 2.5.0 | 保持原版 |
| Android Gradle Plugin | 9.4.1 | 保持原版 |
| Gradle Wrapper | 9.6.0 | 保持原版 |
| Compose Multiplatform | 1.13.0 | 新增；共享 Material 3 使用 CMP KMP artifact（基于 Jetpack Material 3 1.5.0） |
| Xcode | 27.0 | 官方矩阵兼容；实际 Native link 尚待 CI |

Kotlin 官方矩阵列出 Kotlin 2.5.0 与 Gradle 8.14–9.8.1、AGP 8.8.2–9.4.1、Xcode 27.0 的兼容范围；当前 Gradle 与 AGP 均在范围内。[KMP compatibility guide](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html)

Compose Multiplatform 1.13.0 支持 iOS，要求 Kotlin 2.4.0 或更高用于 Kotlin/Native，并将 Material 3 1.5.0 作为对应实现版本，契合原版依赖。[Compose compatibility](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html), [CMP 1.13 release](https://github.com/JetBrains/compose-multiplatform/releases)

AGP 9+ 的 KMP shared library 使用 `com.android.kotlin.multiplatform.library`，Android app entry module 留在独立的 `:app`。`:shared-ui` 已按此边界配置。[AGP 9 KMP migration](https://kotlinlang.org/docs/multiplatform/multiplatform-project-agp-9-migration.html)

## Runner 选择与架构约束

- `.github/workflows/apple-kmp-framework.yml` 的手动 Runner 矩阵包括 `xcode-27`, `macos-26-intel`, `macos-15-intel`, `macos-26`, `macos-15`。每次只触发一个标签；保存实际 CPU 架构、核心数、内存、macOS、Xcode、SDK 和 JDK 信息，再运行 `:shared-ui:linkDebugFrameworkIosArm64`。该阶段只验证 KMP/CMP framework，不会产生 IPA。
- Xcode 27 runner image 为 ARM64，标准 runner 规格为 M1、3 vCPU、7 GB RAM。[Xcode 27 image](https://blog.github.com/changelog/2026-10-15-xcode-27-runner-image-generally-available/), [runner specs](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
- GitHub 的标准 Intel runner 有 4 vCPU、14 GB RAM，但本项目的真实日志显示 Kotlin/Native 2.5.0 不支持 `macos-x86_64`：它会禁用 `iosArm64` 与 `iosSimulatorArm64` targets。更多内存和核心数无法绕过这个 host 限制。Intel 标签只适合不要求 Kotlin/Native 的任务。
- K/N target / framework 的构建机 host 架构和生成的 iOS app 架构是两件事：成功链路必须运行在支持的 macOS ARM64 host 上，最终真机 framework/app/IPA 仍需验证包含 iOS ARM64。
- 等 Xcode app shell 接入后，真机 IPA 使用 iOS `iosArm64` target；签名信息不得进入仓库。runner 的架构和 app target 的架构分别记录。

## GitHub Actions 费用与触发约束

- Apple framework 和 Intel 检查 workflow 都只允许 `workflow_dispatch` 手动触发，带并发取消、超时、Gradle/Kotlin Native 缓存及日志 artifact；导入的 Android daily/release workflows 已禁用。
- CI 不接收 Apple ID 密码、签名私钥、Provisioning Profile 或 Provider key。
- 个人 GitHub Free 页面显示每月 `$12` included compute。本月 Actions 显示 18 分钟 macOS usage、毛 `$1.12`、included `$1.12`、实付 `$0`。当前可见余额约 `$10.88`，按标准 `$0.062/min` 粗估约 175 分钟；共享额度会变化。[GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions)
- Actions budget 为 `$0.00` 且状态显示 `Usage blocked`。未修改预算。首次手动构建只使用当前 included compute；如额度或策略阻止 runner 启动，则停止报告，不启用额外付费。
- 只读核验时预算仍为 `$0.00` 且 `Usage blocked`，本月额度明细为 macOS 19 分钟、毛额 `$1.18`、计费 `$0.00`；Actions storage 约 `0.02 GB-hours`，计费 `$0.00`。该页面是账户共享用量，不能把全部变化归因于单次工作流。未调整预算，未启用付费。
- 已创建 private remote [`yhx122/RikkaHub-Apple`](https://github.com/yhx122/RikkaHub-Apple)，未创建公开 remote、协作者、仓库 secrets 或上传签名材料。导入的 Android schedule/release workflows 已禁用。
- 首次手动云端验证记录：run [`51938225962`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51938225962) 在排队约 4 分 50 秒后、尚未分配 runner 时取消；run [`51938866582`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51938866582) 实际运行于 `xcode-27`，ARM64 host、Xcode 27/iOS SDK 检查和 JDK 21 setup 通过，随后因仓库中 `gradlew` 无 executable bit 而在 Gradle 启动前失败；日志 artifact 已保存。修复 executable bit 并推送 `c1b81ca` 后，run [`51939582958`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51939582958) 排队约 5 分 44 秒且没有 runner/checkout/build step，随后取消以免继续等待。没有一次完成 Gradle 配置或 Kotlin/Native link；不得据此宣称 KMP framework 或 IPA 构建成功。
- 2026-12-26 又基于最新 `97849ad` 手动触发唯一一次重试：run [`51941574838`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51941574838) 被 GitHub 接受，但排队 7 分 11 秒仍没有 runner 分配或任何 job step，随后取消。GitHub Status 页面当时显示 Actions Operational；这不代表该账户的 `xcode-27` runner 队列可即时分配。运行详情没有提供 host 日志；usage 页面把取消作业列为 Linux 与 7m08s，但账户毛用量未变化，因此该值仅记为 GitHub UI 的 run-time 展示，不能当作已分配主机或已执行构建的证据。
- 基于可选 Runner 矩阵，2026-12-26 手动触发 [`51943808966`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51943808966)，标签 `macos-26-intel`。Runner 约 3 秒分配；实际为 `x86_64`、4 CPU、15,032,385,536 bytes RAM（14 GiB）、macOS 26.7.3、Xcode 26.6、iOS/iOS Simulator SDK 26.5；Temurin JDK 21.0.13.1 setup 和检查成功。Gradle 9.6.0 完整配置 `:shared-ui`、`:app`、`:material3` 并打印 `BUILD SUCCESSFUL`，但 Kotlin/Native 明确报告当前 host `macos-x86_64` 不受支持，并禁用 `iosArm64` 和 `iosSimulatorArm64`。因此目标任务被跳过，framework 不存在，后续 `test -f` 验证使 workflow 以 exit code 1 结束。此为**真实主机兼容性失败**，不是排队失败，也不是 Gradle 配置错误。全 job 3m51s，其中 Gradle 3m21s；Gradle 与 runner-details artifacts 均已保存。runner 诊断原先用 `xcodebuild -version | head -n 1`，触发了一段 Broken pipe 噪声但没有中止 host 检查；已改为先捕获完整版本文本再取首行。
- ARM64 标准标签 `macos-26` 的 run [`51944788787`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51944788787) 在 2026-12-26 立即获得 Runner。实测为 `arm64`、3 CPU、7,516,192,768 bytes RAM（7 GiB）、macOS 26.7.3、Xcode 26.6、iOS/iOS Simulator SDK 26.5、Temurin JDK 21.0.13.1。Gradle 9.6.0 和 `:shared-ui` 配置成功；Kotlin/Native 2.5.0 下载 ARM64 LLVM/libffi native dependencies，并真正执行到 `:shared-ui:compileKotlinIosArm64`。编译失败是源码/API 兼容问题：复制的 `CardGroup.kt` 在 CMP Material3 中访问不可见的 `LargeFlexibleTopAppBar`、`MaterialTheme.motionScheme` / `MotionScheme` 和 `Typography.titleSmallEmphasized`；`Color.kt` 引用的 `FloatingToolbarColors` / `FloatingToolbarDefaults` 未解析。Gradle 将 `:shared-ui:compileKotlinIosArm64` 标为失败，所以没有到 Framework link，也没有 Xcode App/IPA。全 job 3m31s，Gradle 3m10s；完整 Gradle log 与 Runner 规格 artifacts 已保存。此为**ARM64 host 可运行、共享 UI 编译失败**，不是 Runner 架构问题。
- 2026-12-26 的 `xcode-27` run [`51945607486`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51945607486) 已实际获得 ARM64 runner，但 13 秒内在 `Record and validate macOS host` 退出；Xcode/JDK/Gradle 均未开始。日志截图显示 `xcodebuild -version | grep -q '^Xcode 27\.'` 触发 `xcodebuild` 的 uncaught `NSException` / abort trap 6（consumer 结束导致的输出管道问题），属于本仓库 host 检查脚本错误，不能算 Runner 或 Kotlin/Native 兼容性结论。runner-details artifact 已上传。已改为将 `xcodebuild -version` 和 `-showsdks` 输出捕获到变量后做字符串匹配，避免命令输出管道；JDK 版本校验也改为检查已捕获的 `java -version` 文本。
- 这些 run 与最新账单页面核验期间未产生已计费金额；Actions 的 `$0` budget 阻止设置保持有效。Runner 可用性存在排队波动；下一次重试前应先确认当前账户额度和排队情况，避免无意义重复消耗 included minutes。
- `xcode-27` run [`51948480589`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51948480589) 基于 `3889b4f`，约 45 秒内获得 ARM64 runner。实测 `arm64`、3 CPU、7,516,192,768 bytes RAM（7 GiB）、macOS 27.0.1、Xcode 27.1、iOS/iOS Simulator SDK 27.1、JDK 21。Gradle 9.6.0 与 `:shared-ui` 配置通过。构建失败根因不是配置缓存：`androidx.compose.material3:material3:1.5.0` 没有匹配 `ios_arm64` 的 KMP variant，只有 Android variants；Gradle 的配置缓存序列化提示是同一失败中的附带诊断。没有生成 Kotlin/Native framework，也没有 Xcode App/IPA。此次证据证明 Xcode 27.1 ARM64 Runner 可分配并启动真实 Gradle/Kotlin/Native 构建。下一提交改用 CMP 1.13.0 对应的 `org.jetbrains.compose.material3:material3:1.13.0` KMP artifact，不改原版 Material3 Android 依赖、Kotlin、AGP 或 Gradle 版本。

### 实测 Runner 矩阵

| Runner 标签 | 实际 host / toolchain | 结果 | 分类 |
|---|---|---|---|
| `xcode-27` (#1, #3, #4) | 曾排队 4m50s / 5m44s / 7m11s；没有 Runner step | 取消，没有编译 | 分配排队 |
| `xcode-27` (#2) | ARM64、Xcode 27 和 iOS SDK 检查、JDK setup 通过 | `gradlew` executable bit 当时缺失，Gradle 未启动；已在 `c1b81ca` 修复 | 工程权限问题，非工具链结论 |
| `macos-26-intel` (#5) | x86_64、4 CPU、14 GiB、macOS 26.7.3、Xcode 26.6、iOS SDK 26.5、JDK 21.0.13.1 | Kotlin/Native 禁用 iOS targets，未产生 framework | 主机架构不兼容 |
| `macos-26` (#6) | ARM64、3 CPU、7 GiB、macOS 26.7.3、Xcode 26.6、iOS SDK 26.5、JDK 21.0.13.1 | Kotlin/Native 运行并进入 iOS Kotlin 编译；Material3 API 编译错误阻断 link | Runner 可用，UI 依赖/API 需要修正 |
| `xcode-27` (#7) | ARM64 runner 被分配；runner-details artifact 已保存 | Host 校验在重复的 `xcodebuild -version | grep -q` 管道中崩溃；Gradle 未启动。已改为捕获输出后匹配 | Workflow host 检查脚本缺陷，待复跑 |
| `macos-15` (#9) | ARM64、3 CPU、7 GiB、macOS 15.8.3、Xcode 16.4、iOS SDK 18.5、JDK 21.0.13.1 | Gradle 配置及 K/N 运行成功；`compileKotlinIosArm64` 被 M3 Expressive API 访问问题阻断 | 兼容诊断主机；非正式版本基准 |
| `macos-15-intel` (#10) | x86_64、4 CPU、14 GiB、macOS 15.8.3、Xcode 16.4、iOS SDK 18.5、JDK 21.0.13.1 | K/N 2.5.0 禁用 iOS targets，不生成 framework | 主机架构不兼容 |
| `xcode-27` (#11) | ARM64、3 CPU、7 GiB、macOS 27.0.1、Xcode 27.1、iOS SDK 27.1、JDK 21 | 真实 K/N 编译到共享源码；失败于 Material3 API access | Runner/toolchain 可启动，UI compile blocked |
| `xcode-27` (#12) | 同 #11；本次 runner 约 45 秒分配 | Gradle 配置成功；错误的 AndroidX-only Material3 coordinate 无 iOS variant；无 Framework | 依赖坐标错误，修复待验证 |

## 尚待实际确认

- Xcode 27 ARM64 `xcode-27` 在改为无管道输出匹配后的真实 Gradle/Kotlin Native link 结果；按单次串行方式重试。
- `macos-15` ARM64 runner 的实际硬件、Xcode、SDK 及当前代码下的构建结果；下一轮逐个试跑，避免同时占队列。
- Gradle 9.6 / Kotlin 2.5 / AGP 9.4 在 `xcode-27` runner 上的真实 Native link 结果（此前获得 runner 的 run 在 Gradle 命令前失败；后续两次因队列未分配取消）。
- Kotlin/Native 在 ARM64 runner 上下载工具链并 link `iosArm64` framework 的完整耗时。
- Compose 1.13.0 iOS framework 与原版 Material 3 Expressive API 的编译兼容性。
- IPA 的 Xcode project/archive/export 和 Sideloadly 安装流程；当前没有 Xcode app target。
