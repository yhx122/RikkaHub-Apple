# 构建工具链与 Runner 决策

## 当前 Apple 验证状态（2026-12-31）

- Run [#58](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52974213676)，SHA `686ec94c53a2a1e60a88340582213edbb61302bb`，实际取得 `macos-26` ARM64 Runner 并通过 shared-core Simulator tests；随后 UI Simulator Kotlin/Native 编译因 Media 附件插值和 AVSpeechBoundary enum 限定失败。Framework/Xcode 未运行；不是容量错误，也未生成 IPA。这两处已修复。
- Run [#59](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52978992072)，目标 SHA `9c0db4b1085217e6d54d5098c80a4ba0fdb53aa0`，最终失败原因为 hosted macOS ARM64 Runner 多次未能取得任务；annotation 明确提示容量限制，Runner ID 为 0、未执行任何 step。当前本地验证为 shared JVM **495/495** 与 `:shared-ui:compileAndroidMain` 通过。当前批推送后，对最新 SHA 启动一次免费 workflow；保留 Simulator/Framework/Xcode 检查，不生成 IPA。

## 工具链与兼容性

| 工具 | 使用版本 | 状态 |
|---|---:|---|
| Kotlin / Kotlin Gradle Plugin | 2.5.0 | 保持原版 |
| Android Gradle Plugin | 9.4.1 | 保持原版 |
| Gradle Wrapper | 9.6.0 | 保持原版 |
| Compose Multiplatform | 1.13.0 | 新增；共享 Material 3 使用 CMP KMP artifact（基于 Jetpack Material 3 1.5.0） |
| Xcode | `xcode-27` 为官方兼容优先项；当前成功路径实测 Xcode 26.6 | Kotlin 2.5.0 的 iOS ARM64 Release Framework、Xcode App 与未签名 IPA 已在 `macos-26` / Xcode 26.6 完整构建；xcode-27 的完整串行复验仍可作为后续兼容验证 |

Kotlin 官方矩阵列出 Kotlin 2.5.0 与 Gradle 8.14–9.8.1、AGP 8.8.2–9.4.1、Xcode 27.0 的兼容范围；当前 Gradle 与 AGP 均在范围内。[KMP compatibility guide](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html)

Compose Multiplatform 1.13.0 支持 iOS，要求 Kotlin 2.4.0 或更高用于 Kotlin/Native，并将 Material 3 1.5.0 作为对应实现版本，契合原版依赖。[Compose compatibility](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html), [CMP 1.13 release](https://github.com/JetBrains/compose-multiplatform/releases)

AGP 9+ 的 KMP shared library 使用 `com.android.kotlin.multiplatform.library`，Android app entry module 留在独立的 `:app`。`:shared-ui` 已按此边界配置。[AGP 9 KMP migration](https://kotlinlang.org/docs/multiplatform/multiplatform-project-agp-9-migration.html)

## Runner 选择与架构约束

- `.github/workflows/apple-kmp-framework.yml` 的手动 Runner 矩阵包括 `xcode-27`, `macos-26-intel`, `macos-15-intel`, `macos-26`, `macos-15`。默认项现在为已实测完整成功的 `macos-26`；每次只触发一个标签。工作流保存实际 CPU 架构、核心数、内存、macOS、Xcode、SDK 和 JDK 信息，再构建 Release `iosArm64` Framework、原生 iOS App，并检查 Framework、App 与 unsigned IPA 中的 arm64 可执行文件。
- Xcode 27 runner image 为 ARM64，标准 runner 规格为 M1、3 vCPU、7 GB RAM。[Xcode 27 image](https://blog.github.com/changelog/2026-10-15-xcode-27-runner-image-generally-available/), [runner specs](https://docs.github.com/en/actions/reference/runners/github-hosted-runners)
- GitHub 的标准 Intel runner 有 4 vCPU、14 GB RAM，但本项目的真实日志显示 Kotlin/Native 2.5.0 不支持 `macos-x86_64`：它会禁用 `iosArm64` 与 `iosSimulatorArm64` targets。更多内存和核心数无法绕过这个 host 限制。Intel 标签只适合不要求 Kotlin/Native 的任务。
- K/N target / framework 的构建机 host 架构和生成的 iOS app 架构是两件事：成功链路必须运行在支持的 macOS ARM64 host 上，最终真机 framework/app/IPA 仍需验证包含 iOS ARM64。
- 当前 Xcode app shell 为无签名的构建验证目标；真机 IPA 使用 iOS `iosArm64` target，签名信息不得进入仓库。runner 的架构和 app target 的架构分别记录。生成 unsigned IPA 不等于已签名、安装或真机运行验证。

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
- `xcode-27` run [`51949725681`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51949725681) 基于 `07cf0ab`，Runner 在约 25 秒内分配。实测 ARM64、3 CPU、7,516,192,768 bytes RAM（7 GiB）、macOS 27.0.1、Xcode 27.1、iOS/iOS Simulator SDK 27.1、Temurin JDK 21。`Gradle 9.6.0` 配置成功；`:shared-ui:compileKotlinIosArm64` 与 `:shared-ui:linkDebugFrameworkIosArm64` 均成功，整体 `BUILD SUCCESSFUL in 7m31s`。`lipo` 确认 `RikkaHubSharedUI` 是 arm64 Mach-O。Run 总耗时约 8 分钟。Gradle log artifact [`17913361318`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51949725681#artifacts) SHA-256 `5f199e1c1ba5bfede4f22155cb23aabc58904b2184ca7f98ef3689b9f219f5a8`；runner-details artifact SHA-256 `7f43fb7e4879304b1884d82b1983008f7316659a9ef910c58a23185c38207804`。这是首个真实 CMP iOS ARM64 Framework 成功构建；该 workflow 当时还没有 Xcode App/IPA 步骤。
- Framework 成功后新增 SwiftUI `UIViewControllerRepresentable` 容器，链接静态 `RikkaHubSharedUI.framework`，Compose 入口接入移植的原版 `CardGroup`，主题沿用 Material 3 Expressive、Sakura 默认配色和原版扩展色。workflow 改为串行完成 Release Framework → Xcode App → unsigned IPA，并使用 `lipo -archs` 输出后检查 Framework、App 和 IPA 内可执行文件是否含 `arm64`。该 host UI 仅验证原版组件的实际链接显示入口，不代表完整产品已实现。
- `xcode-27` run [`51951863640`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51951863640) 基于 `589f73b`，Runner 很快分配，实测环境同 #13。Release `:shared-ui:compileKotlinIosArm64` / `:shared-ui:linkReleaseFrameworkIosArm64` 成功，Gradle 报告 `BUILD SUCCESSFUL in 6m55s`，`lipo` 确认 Release Framework 是 arm64。Xcode App 步骤在 1 秒内退出 code 64：`xcodebuild: error: The flag -scheme, -testProductsPath, or -xctestrun is required when specifying -derivedDataPath.` 原因是 workflow 以 `-target` 配合 `-derivedDataPath` 调用 Xcode；这是命令行参数问题，不是 CMP 或 K/N 构建问题。没有生成 App 或 IPA。Run 总用时 8m25s；完整 Gradle log artifact ID `17914290263`，Xcode log artifact ID `17914026109`，runner-details artifact ID `17913607089`。接下来新增显式共享 scheme，切换 `xcodebuild -scheme RikkaHubApple` 并先执行 `xcodebuild -list`，再按串行方式复跑。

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
| `xcode-27` (#13) | ARM64、3 CPU、7 GiB、macOS 27.0.1、Xcode 27.1、iOS SDK 27.1、JDK 21；约 25 秒排队 | Gradle/Kotlin 编译成功，Release host 尚未跑；Debug `RikkaHubSharedUI.framework` 成功并经 `lipo` 验证 arm64 | 首个 KMP/CMP iOS ARM64 Framework 成功 |
| `xcode-27` (#14) | ARM64、3 CPU、7 GiB、macOS 27.0.1、Xcode 27.1、iOS SDK 27.1、JDK 21；快速分配 | Release Framework 成功，`lipo` arm64 通过；Xcode 在 1 秒内退出 code 64，因为 `-target` 与 `-derivedDataPath` 要求 scheme | Xcode CLI 参数失败；无 App/IPA |
| `xcode-27` (#15) | 已排队 3m03s，没有任何 Runner step；按排队退避取消 | 无主机、无编译；已改试另一个 ARM64 Runner | 分配排队，不是编译失败 |
| `macos-26` (#16) | ARM64、3 CPU、7 GiB、macOS 26.7.3、Xcode 26.6/iOS SDK 26.5、Temurin JDK 21.0.13.1；Runner 快速分配 | Gradle `BUILD SUCCESSFUL in 7m20s`，Release Framework link 成功；之后架构检查命令因 `lipo -verify_arch` 参数顺序错误退出，Xcode/IPA steps skipped。该脚本错误已由 #22 端到端验证修复 | Framework/Kotlin 主机路径通过；workflow 校验脚本错误，非 K/N 或 Runner 兼容性失败 |
| `macos-26` (#22) | ARM64、3 CPU、7 GiB、macOS 26.7.3、Xcode 26.6/iOS SDK 26.5、JDK 21；Runner 快速分配 | Release CMP Framework、Xcode Release App、未签名 ARM64 IPA 均成功；Framework、App 和 IPA 内可执行文件的 `lipo -archs` 检查均通过；全 job 7m39s、run 7m43s | 当前已确认的完整免费 hosted-runner 构建路径 |

`macos-26` run [`51953630429`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953630429) 的总 job 时长为 8m52s，其中 Gradle step 为 7m31s；缓存恢复 1m02s，命中并下载约 1.47 GiB 缓存。Gradle 明确报告 `BUILD SUCCESSFUL in 7m20s`，并完成 `:shared-ui:compileKotlinIosArm64` 与 `:shared-ui:linkReleaseFrameworkIosArm64`。随后执行 `lipo -verify_arch arm64 <framework-path>`，当前 Runner 的 lipo 将文件路径当作待解析的架构名并报 `unknown architecture specification flag`；因此该次不能将 Framework 记为已通过 workflow 的架构验收，也不能声称 Xcode/IPA 失败。Framework log artifact 为 [`17914112938`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953630429/artifacts/17914112938)，Runner details artifact 为 [`17914347376`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51953630429/artifacts/17914347376)。修正后的 workflow 将通过 `lipo -archs` 比对 `arm64`，再串行执行 Xcode App 与 IPA 打包。

## 当前验收状态与剩余验证

Run [`51958086082`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082) 是第一条完整成功的 KMP/CMP Apple 构建链路。它使用了上游 Kotlin 2.5.0、AGP 9.4.1、Gradle 9.6.0 和 CMP 1.13.0，未降级工具链、未删除共享 UI。实际运行命令与分段结果：

1. Runner / Xcode / iOS SDK 检查：通过；Runner 为 ARM64 macos-26。
2. JDK：Temurin JDK 21 setup 与版本断言通过。
3. Gradle / Kotlin Native / CMP：`./gradlew :shared-ui:linkReleaseFrameworkIosArm64 --no-daemon --stacktrace` 成功；`RikkaHubSharedUI.framework` 生成，`lipo -archs` 通过 arm64 检查。
4. Xcode：先用 `xcodebuild -list -project iosApp/RikkaHubApple.xcodeproj` 验证共享 scheme，再以 `RikkaHubApple` / Release / `generic/platform=iOS` / `iphoneos` 编译；code signing 明确关闭。App 编译成功，App 可执行文件 arm64 检查通过。
5. IPA：把 App 放入 `Payload` 并生成未签名 IPA；从 IPA 解出应用可执行文件，再次以 `lipo -archs` 确认 arm64。IPA 生成成功不代表签名、安装或真机运行成功。

实际 host：`architecture=arm64`、3 CPU、7,516,192,768 bytes RAM（7 GiB）、macOS 26.7.3、Xcode 26.6、iOS 和 iOS Simulator SDK 26.5。GitHub `macos-26` 的实测 Xcode 版本低于 Kotlin 2.5.0 官方兼容表列出的 Xcode 27.0；本次端到端成功是强实证，但不能替代上游官方支持声明。因此当前工作流默认选择该已验证且可快速分配的 runner，`xcode-27` 仍保留为正式兼容目标和后续完整链路复验选项。

run [`51958086082`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082) 总耗时 7m43s；iOS Framework Gradle step 5m27s，Xcode App + IPA step 30s，cache restore 42s。Artifacts 保留 7 天：IPA [`17915802702`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17915802702)（8.45 MB；GitHub artifact SHA-256 `e8bfabbf4e1a3bb12611879311d24e4059e0208bbf116130e2c1d90335884817`）、Gradle log [`17916385840`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17916385840)、runner details [`17916645016`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17916645016)、Xcode log [`17915074487`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082/artifacts/17915074487)。

后续仍需单独完成：`xcode-27` 上完整串行复验；真机签名/旁加载/启动；CMP 页面真实显示与交互验收；聊天、Provider、持久化等产品功能验收。以上不影响当前“Framework → Xcode App → ARM64 IPA”的云端构建链路已通过。

### 最近 Runner 队列试验（#17–#22）

| Run | 标签 | 分配/实际耗时 | 结果 |
|---|---|---|---|
| [#17 `51955348367`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51955348367) | `macos-26` | 约 3m26s 排队 | 无 Runner step；按退避取消，排队失败，不是编译失败 |
| [#18 `51955864960`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51955864960) | `xcode-27` | 约 3m29s 排队 | 无 Runner step；取消 |
| [#19 `51956298487`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51956298487) | `macos-15` | 约 4m10s 排队 | 无 Runner step；取消 |
| [#20 `51956876832`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51956876832) | `macos-26-intel` | 迅速分配；约 5m16s 后取消 | host 是 x86_64、4 CPU、约 14 GiB、macOS 26.7.3、Xcode 26.6/iOS SDK 26.5；JDK 21 与 Gradle 配置通过，但 Kotlin/Native 明确不支持 `macos-x86_64`，禁用 iOS targets。不是排队失败 |
| [#21 `51957509839`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51957509839) | `xcode-27` | 约 4m30s 排队 | 无 Runner step；取消 |
| [#22 `51958086082`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51958086082) | `macos-26` | 快速分配；7m43s 完成 | 完整 Release Framework、App、unsigned ARM64 IPA 成功 |

队列记录与真实编译失败分开统计。`xcode-27` 与 `macos-26` 都已证明可分配并运行 ARM64 K/N 任务；但本轮 `macos-26` 是首个完整 Framework→Xcode→IPA 成功配置。Intel 规格更高，但两种 Intel 标签都不适合此 iOS K/N Framework 目标，因为 Kotlin/Native macOS host 不支持 x86_64。

## 2026-12-27 — 当前提交的 CI 记录

本节更新前文对 Run #22 的“最新”措辞。#22 是首个端到端链路成功；随后 #25 是最新成功构建和用户真机启动验收。#26–#29 都失败在新聊天代码对应的 Gradle 编译/测试前置阶段，没有新的 App 或 IPA。

| Run | Commit / Runner | 结果与证据 |
|---|---|---|
| [#25 `51963353123`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51963353123) | `7931501`, `xcode-27` ARM64 | 完整 Framework→Xcode App→unsigned ARM64 IPA 成功。IPA artifact [`17918491479`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/51963353123/artifacts/17918491479)，8.48 MB，SHA-256 `98423c428a873fd4f5fcdef1fa26b3ca4ea2dc674e3eb6f9052377a37112c138`。用户用 Sideloadly 签名安装并确认在 iPad15,7 / iPadOS 27.2.1 启动，CMP/Sakura/Material/中文显示正常。此版本没有当前聊天实现。 |
| [#26 `52037237989`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52037237989) | `95e557b`, ARM64 `xcode-27` | shared-core test 源码编译失败：测试使用 `Flow.toList()` 的调用不在 coroutine context。不是产品 API 失败；后续在 `bc38cde` 把测试包入 `runTest`。未生成 App/IPA。 |
| [#27 `52038691996`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52038691996) | `bc38cde`, ARM64 `xcode-27` | K/N iOS compile 失败：commonMain 的 `HashMap.toSortedMap()` 不可用，其余诊断为连锁错误。改用 `toList().sortedBy`，后续 CI 到达更深的 shared-ui 编译。未生成 App/IPA。 |
| [#28 `52041214861`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52041214861) | `2191540`, ARM64 `xcode-27` | Runner、JDK 21、Gradle 项目配置完成；`shared-ui:compileKotlinIosArm64` 失败。初始 `SelectionContainer` import 包路径不对，`Header` trailing lambda 参数误按 `Modifier` 匹配。已在 `9e2bd6d` 修复；Run #29 在 shared-core 更早失败，因此这两处修复还未被编译验证。无 Xcode App/IPA。 |
| [#29 `52042235007`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007) | `9e2bd6d`, ARM64 `macos-26` | 手动 dispatch 后 Runner 约几十秒内启动；实测 ARM64、macOS 26、Xcode 26.6/iOS SDK 26.5、JDK 21 检查通过。`./gradlew :shared-core:iosSimulatorArm64Test :shared-ui:linkReleaseFrameworkIosArm64 --no-daemon --stacktrace` 在 `ProviderProfileRepository.kt:59:46` 和 `:59:72` 失败：`Url.host` 是 nullable `String?`，直接调用 `isNotBlank()` 与 `isEmpty()` 不安全。common tests 未得到通过证据；Framework、Xcode、IPA 未执行。Gradle log artifact [`17948584541`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007/artifacts/17948584541)，Runner details [`17949440086`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52042235007/artifacts/17949440086)。 |

当前唯一经用户真机验证的 IPA 仍是 Run #25 / commit `7931501` 的 artifact `17918491479`；没有本地 `.ipa` 文件，没有 Run #26–#29 生成的 IPA。用户签名后的设备副本位置不在仓库/工作区中。Run #29 之后没有触发新 workflow。本次交接未核查新账单；workflow 的 `$0` / `Usage blocked` 保护没有被改动。

## Windows 快速验证（独立 Gradle 工程）

临时设置 JAVA_HOME 指向 JDK 21，仓库根运行 `gradlew.bat -p tools/apple-shared-tests test --no-daemon`。使用同一版本目录与 common 源码，无需 Android SDK 或 Xcode。报告位于 tools/apple-shared-tests/build/reports/tests/test/index.html。范围为 shared-core（排除平台 HttpClient 工厂）和 richtext 纯函数。MockEngine 不访问真实服务。不能验证 Darwin、Compose、Swift、签名或设备行为。

首次 3a3da42 JVM 测试 26 项中 3 项失败。涉及 ChatConversationTest 的不可变选择断言、推理与正文交错，以及 StreamingChatSessionTest 的取消等待。

修正后 JDK 21 + Gradle 9.6.0 离线重跑 26/26 通过，含 3a3da42 的协议回归。分支测试分别检查原节点和返回副本。正文测试分别检查原片段顺序、无分隔符的流内容和 textContent 的换行投影。停止测试 join 生成任务，避免 backgroundScope 尚未完成取消清理。

[Run #30](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52045728383) ae02343 macos-26。核心、UI 的 compileKotlinIosArm64 已越过旧错误。核心模拟器 20 项中失败 4 项，包括 JVM 首轮的 3 项和 streamDecodesTextAndEmitsOnlyOneFinishEvent（IllegalStateException）。尚在并行链接时被 #31 替代取消，无 IPA。

[Run #31](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52047230134) 00af5e3 macos-26。核心模拟器 19/22 通过。三个 MockEngine 流式测试均抛 IllegalStateException，缺少详细堆栈。未运行 UI、Framework、Xcode 或 IPA。

## 绿色基线 #32（81fbfd1）

[Run #32](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52047988953) macos-26 ARM64 成功。核心 22 + UI 辅助逻辑 4 项模拟器测试全过，XML 9 个套件，失败、错误、跳过均为 0。Framework、Xcode Release、打包和内嵌 ARM64 检查成功。[测试报告](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52047988953/artifacts/17951468169)和[未签名 IPA](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52047988953/artifacts/17950974532)保留期 7 天。

## 2026-12-27 — 本机当前源码验证与远端限制

- 在 Windows/JDK 21 上使用仓库的 `tools/apple-shared-tests` 独立 Gradle 工程、Gradle 9.6.0、离线依赖缓存，对当前 shared-core 与 richtext common 源码运行 `test --no-daemon`：72 tests，0 failures/errors/skipped，BUILD SUCCESSFUL。覆盖多会话持久化、原版 Android capsule 导入/附件映射和事务回滚、OpenAI/Anthropic/Gemini transport 与 tool call、模型发现、纯文本复制和 Markdown 流围栏。Ktor `readUTF8Line` 有一条弃用警告。
- 该工程使用 JVM target，不验证 Kotlin/Native、Darwin HTTP、CMP iOS 编译、Xcode、IPA 或设备运行。
- GitHub Actions #33 已从现有登录浏览器核验：Run `52052610253` 成功，commit `0dd9e6ee387b46e97bf2542629982abfa086729e`，ARM64 `macos-26`。Run 总耗时 21m41s，job 16m36s；生成未签名 IPA artifact [`17954051358`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52052610253/artifacts/17954051358)（11.7 MB，SHA-256 `ef4cfa473c27e34a24082e904881e287f32f780a20108f4fae99c6c1e2605fd0`）、Simulator test report [`17953732739`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52052610253/artifacts/17953732739)、Gradle log [`17953559182`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52052610253/artifacts/17953559182)、Xcode log [`17953722693`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52052610253/artifacts/17953722693)、runner details [`17953877860`](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52052610253/artifacts/17953877860)。该 run 早于本地两个新提交。
- 2026-12-27 VPN 全局模式恢复后，`git ls-remote origin refs/heads/main` 成功，远端 main 核对时为 `0033448bf89a5c057b8c5a9b9c6836134433d84f`。当前之后已有本地提交 `71bcb5f`、`991fbde`、`31f8a6c`、`07ae686`；待本批集成提交后统一推送并触发一次 ARM64 macOS workflow，不启用付费服务。
- 新增 CI 观察：#34 对 `5a4e6db` 排队后启动，取消时累计约 4m，结果 cancelled；尚未编译到 `22994aa` 之后代码。当前独立 JVM suite 80/80 通过，ARM64 Native workflow 仍待本批提交推送后触发。
- 当前独立 JVM suite 85 tests，0 failures/errors/skipped，包含 assistant typed config patches、capsule exporter round-trip、iOS staging path policy、文档 UTF-8 importer、message copy sheet helper 和 Markdown fence/URI rules；仍不等于 Kotlin/Native/Xcode/真机验证。

本地副本 `D:\creat\RikkaHub-Apple-builds\52047988953\RikkaHub-Apple-unsigned.ipa`，11,433,317 字节，SHA-256 `273a886fe4a73d98664e4aa0db73f050d4d153b1b97506f5acb92c02848aa641` 与 CI 相同。已检查 ZIP CRC、Mach-O arm64、MinimumOSVersion 15.0、CADisableMinimumFrameDurationOnPhone=true。需自行签名。未做真实 API 或此版本 iPad 侧载验收。e040bfa 后加的只读校验器不在此 IPA 内，新增 6 项仅在 JVM 验证。

## 2026-12-27 — 第二阶段持续开发批次

- VPN 全局模式下 `git ls-remote` 已连接 GitHub；远端 `main` 当前为 `22994aae5f06418f4f4241215c993b5481b81fcc`。本地集成提交尚待推送，推送后只 dispatch 一次免费 ARM64 `macos-26` workflow。#33/#34 的结果都早于本批源码。
- Windows JDK 21、Gradle 9.6.0 离线独立 shared JVM suite：114 tests，0 failures、0 errors、0 skipped，BUILD SUCCESSFUL。新增覆盖 OAuth URL/token exchange/refresh/callback coordinator、Android backup 附件解析及 capsule round-trip、草稿持久化向后兼容、document attachment builder/staged-store bridge、FunctionToolRegistry 和消息角色/分支/用量标签。
- 该 suite 不验证 iOS Kotlin/Native、Apple Security/CommonCrypto/Foundation 实际签名、CMP iOS target、Xcode 或设备 UI。下一个 ARM64 run 应直接验证完整提交，并从首个真实错误开始修复。
- 无 paid runner/service；当前 workflow `workflow_dispatch` 输入 `runner=macos-26`，runner label 路由 ARM64。GitHub 队列如受 capacity 影响，构建期间继续本地开发，不重复排队。

## 2026-12-27 — 第二阶段当前批次

- `git fetch origin` 经 VPN 成功，推送前 `origin/main=978d9fe`。#33 成功/#34 取消均为旧源码；#35 (`52078056150`) 对 `1cc4cf0` 失败在 `compileKotlinIosSimulatorArm64`，首批真实错误为 Foundation NSData/store API 与 Kotlin/Native CommonCrypto binding。修复已提交或待集成；新 push 将由 workflow 自动触发免费 ARM64 macos-26 run。
- Windows/JDK 21/Gradle 9.6.0 离线 shared JVM suite：125 tests，0 failures、0 errors、0 skipped，BUILD SUCCESSFUL。包括 PKCE common SHA-256 空串和 `abc` 两条标准向量、function tool loop、staged image persistence/rollback、Android capsule round-trip。
- 本地 `:shared-ui:compileDebugKotlinAndroid` 在 Gradle 配置阶段失败，因为离线缓存没有 `org.gradle.kotlin.kotlin-dsl:6.6.4`；该结果不说明 Kotlin 源码编译失败。获取依赖网络恢复后再执行，或以公开仓库 CI 验证。
- 无 paid runner/service；未增加 workflow dispatch。推送触发后在 CI 运行期间继续开发，不重复排队。

### 最新共享测试结果

- 当前集成 common JVM suite：141 tests，0 failures、0 errors、0 skipped，BUILD SUCCESSFUL。新增 pin/unpin 状态不变式、Android URI decode 边界和 document local resolver 的 OpenAI/Anthropic/Gemini 请求序列化。
- 该结果运行时尚未包含之后的 Compose history VoiceOver layout、platform resolver/Root injection 和 iOS Native store/SHA 修复验证；下一次 ARM64 `macos-26` dispatch 应覆盖这些改动。

## 2026-12-27 — ARM64 集成 run #36

- `c58a5f1` 已推送到 `origin/main`；唯一一次新派发的 #36（`52083856742`）使用免费 `macos-26` ARM64 runner，检查时已从 queued 转为 in progress。源码固定在 `c58a5f1`；不会覆盖后续本地提交。
- 后续提交 `7cfbbba`, `7526090`, `688c994`, `07269db`, `6b76b1a` 与当前 iPad sidebar 改动尚未进入该 run。
- 本地 shared JVM suite 使用 JDK 25（`D:\App\jdk-25.0.2`）、Gradle 9.6.0、仓库 `.gradle` wrapper cache 和只读 dependency cache。commonMain 已编译；首个 test-source 编译错误为 MCP adapter test 缺少 `jsonObject` import，已在 `32497e8` 修复，等待一轮整合重跑。JDK 27 会以 `Unsupported class file major version 71` 在 build script 阶段失败。此前 141 tests 是旧源码结果。
- 无付费 Runner 或服务启用。等待 #36 完成后，从首个真实错误修复；本批后续 Native/Compose 改动在整合后再用一个 coherent free ARM64 run 验证。
### #36 结果更正

- `52083856742` 最终失败（12m11s）；首个失败步骤是 `Run shared core tests on iOS ARM64 Simulator`，运行 57 秒后 exit code 1。共享 UI tests / framework / IPA 没有开始。
- Actions job 页面可见的仅是 stack trace 尾部；3.84 KB `apple-kmp-framework-log` artifact 在当前终端/下载路径下未能读取。暂不记录源码根因，待拿到首个实际错误后修复。
- Windows JDK 27 的 Gradle major 71 错误是独立本地工具链限制，不能归因到 #36。
- `1fef398` 已通过一次授权网络升级推送至 `origin/main`。默认 shell DNS 仍无法解析 `github.com`；#36 只验证旧提交 `c58a5f1`，当前推送后的 Native/Compose 还未构建。
### Shared JVM 集成 suite

- **231/231 tests passed**，0 failures/errors/skipped，BUILD SUCCESSFUL；命令为 `gradlew.bat -p tools/apple-shared-tests test --offline --no-daemon --console=plain`，JDK `D:\App\jdk-25.0.2`，Gradle `9.6.0`，`GRADLE_RO_DEP_CACHE=C:\Users\jy202\.gradle\caches`。包含 capsule export size/name policy、assistant editor/profile state、Function Tool approval card state 和 full-backup settings/ZIP cases；Common test lane 不覆盖 CMP Native 与系统文件选择器。
- 新覆盖 Android full-backup ZIP/settings JSON 边界、capsule ZIP export bridge、助手仓库和 assistant→conversation 默认映射、Anthropic/Gemini built-in search wire tools、Orcex 数学布局、LaTeX preference state，并包含前述 Provider/OAuth、MCP、Skills、消息树及导入事务 tests。Kotlin 告警仍有 Ktor `readUTF8Line` 弃用和 coroutine test opt-in；测试构建不编译 Compose Native。
- 该 suite 不替代 Compose Native/UI/Xcode/真机验证；#36 已知在旧提交 `c58a5f1` 的 shared core tests 步骤失败，实际根异常尚未读取。
### ARM64 run #37

- #37 (`52088133222`) 基于 `1fef398`，最终因 macOS ARM64 hosted runner 未取得容量而失败（15m03s；Gradle/Xcode steps 均未开始）。这是容量失败，不是源码 build failure。后续源码提交后再派发一次免费 ARM64 构建；避免重复重试。

### ARM64 run #39 and fix

- #39 (52102388228) used the free macos-26 ARM64 runner and acquired capacity. It failed during :shared-core build-script configuration: androidHostTest had no type-safe accessor in this script. Replacing it with getByName("androidHostTest") allows root configuration to pass shared-core and shared-ui; local configuration then stops at the missing Android SDK while configuring :terminal. The latest fix is not included in #40; verify status before dispatching a run on the latest pushed SHA.


- #39 (52102388228) used the free macos-26 ARM64 runner and acquired capacity. It failed in :shared-core build-script configuration before running tests or building the framework: ndroidHostTest was unresolved because withHostTestBuilder {} had not been activated with .configure {}.
- Applied the documented Android Multiplatform Library DSL activation in shared-core/build.gradle.kts; a new run must verify configuration and continue into common tests, framework and IPA steps.

- Follow-up local harness attempt after adding escaped-pipe coverage could not start: Gradle 9.6.0 reported `Could not initialize native services` / failed to load `native-platform.dll`; the earlier 231/231 result predates this one new test. No current-session test success is claimed for the new scanner test. #40 was requested cancelled because it targets the old `fb50304` commit; dispatch one run after latest push.

### ARM64 run #41

- Run `52105356856` was accepted with runner label `macos-26` on `main` at `62650ac`. It failed after obtaining the hosted ARM64 runner: `:shared-core:compileKotlinIosSimulatorArm64` reported missing `NSData.dataWithBytes` import and Kotlin/Native opt-in/type errors in PKCE. No shared UI tests, framework, or IPA were produced. Fixes are being applied on current `main`; run one fresh ARM64 build after they are pushed.
- Run `52107572979` (#42) was requested once on `macos-26` after pushing interop fixes at `cef2f05`; GitHub confirmed it was queued. Verify simulator tests, framework, Xcode build, and IPA before claiming success.
- The integrated changes after #42 include `26ba723d`, `d88eb95`, `cd04c01`, `73fbe98`, `315ffda`, `38fe4f7`, `44772b3`, `6676c80`, `d6c563a`, and `c53ff5d` (Orcex math/citation/code accessibility, Android backup review/recovery, provider model/OAuth cleanup/disconnect). They need a latest-source JVM/ARM64 verification batch. The redirect-URI check compile issue `Parameters.isNotEmpty` was corrected to `!isEmpty`; no current-source test result has yet been recorded.
- Later commits include `7d022b1`, `a0eb3e7`, `52bdefe`, `5b53e69`, and `6a24172` (model discovery recovery, OAuth Bearer wiring, safe document open/share, speech draft state, inline color swatches). Provider discovery tests passed 6/6; the full shared-ui compile attempt did not return output. New source is not covered by #42.

## ARM64 run #43 and current test batch

- Run `52109895073` (#43) executed on free `macos-26` ARM64 at SHA `27634c3`. The shared core iOS Simulator step completed; the shared UI iOS Simulator test step failed. Framework and unsigned IPA steps did not start. This was before the current batch; do not treat it as verification of newer code.
- Current Windows JVM lane at local `dbe0191` passed 272/272 with JDK `D:\App\jdk-25.0.2`, Gradle 9.6.0, offline dependency cache. This verifies common/JVM code only.
- Current batch is ready for one ARM64 build after push. It includes native Speech/AVAudioEngine iOS code and therefore needs Kotlin/Native, simulator, framework, Xcode app, and IPA results before platform claims.

### ARM64 run #44 and current tip

- #44 (`52111759692`, `cfc44db`, `macos-26`) completed core simulator tests, then failed in `:shared-ui:compileKotlinIosSimulatorArm64`; it produced no shared UI test pass, framework, Xcode app, or IPA. First errors covered `ChatMarkdown.kt`, history/root/dialog scopes/imports, Foundation/Speech interop, and related CMP components.
- Targeted fixes are committed through `782bb64`. Full shared JVM suite passed **294/294**, but does not validate Kotlin/Native or Compose iOS compilation.
- #45 (`52114825389`) was manually requested on free `macos-26` and visibly accepted/queued for SHA `fa282f1`. It does not include `2f56f2e` or `782bb64`. Wait for this run to finish before using the next free runner; then dispatch one run for the current tip if needed.

- After #45 was queued on `fa282f1`, current source advanced to `f113bc9`; its new multimodal message editing tests passed locally 5/5. Do not attribute this code to #45.

- Latest pushed SHA is `f884f88`. Shared JVM suite passed **303/303**. The added `AndroidConversationCapsuleFileStoreTest` rollback cases did not run: `:shared-core:androidHostTest` showed no output for 60 seconds on Windows and was stopped.
- #45 remains queued at `fa282f1` on free `macos-26`; it predates interop fixes and current attachments/import/BetterText/assistant changes. Framework, Xcode app, IPA and current-source simulator status remain unverified.

### Current build checkpoint — 2026-12-27

- Local JDK 25 / Gradle 9.6.0 offline shared JVM run passed **306/306** tests at `a7c662e`; the attachment export feedback commit `84e9afd` came later and is not included.
- #45 (`52114825389`) ended due to hosted macOS ARM64 capacity and did not acquire a runner. #33 (`52052610253`) succeeded on an older source revision. Neither verifies the current source.
- Terminal `git fetch` reported DNS resolution failure for `github.com`. Retry network push; only then dispatch one manual `macos-26` build on the exact pushed tip. No IPA or Native pass is claimed.

### Integration update — 2026-12-27

- `b610334`: shared JVM suite **307/307 passed**, 0 failures/errors.
- #46 (`52118799747`) was accepted/queued on free `macos-26` for SHA `5c8c9da`. Current unpushed commits are not covered. Wait until this run releases capacity before dispatching the next current-tip build.

### Latest integration — 2026-12-27

- Shared JVM suite: **309/309 passed**, 0 failures/errors at current local batch.
- #46 remains queued at `5c8c9da`; current changes through `12e6d16` are not in that run. Push the batch, then dispatch a current-tip `macos-26` build after the queued runner finishes.

### Integration checkpoint — 2026-12-27

- JDK 25 / Gradle 9.6.0 shared JVM suite at `a30b13f`: **312/312 passed**, 0 failures/errors.
- #47 (`52119616595`) targets older pushed SHA `9279d38`; current batch requires a later free `macos-26` run. Do not treat the queued run as coverage for `a30b13f`.

### Latest progress — 2026-12-27

- JDK 25 / Gradle 9.6.0 suite at `d6533b7`: **317/317 passed**, 0 failures/errors.
- #47 (`52119616595`) is at `9279d38` and does not include the newer commits. Once it finishes/releases capacity, dispatch one free `macos-26` run for the latest pushed source.

### Current integration — 2026-12-29

- JDK 21 / Gradle 9.6.0 shared JVM suite at the current integrated source: **416/416 passed**, 0 failures/errors. `:shared-ui:compileAndroidMain` also passed using the installed Android SDK.
- Workflow checks the Xcode Release `.app` Bundle ID `me.rerere.rikkahub.apple`, version `3.4.1`, arm64 executable, app size, and executable SHA-256. IPA creation/upload is disabled in the current development phase.
- Latest macOS ARM64 run #52 (`52533539456`, SHA `d15694c`) failed before acquiring a hosted runner because of capacity constraints. It is not a source failure and does not validate current commits. After pushing this integration, dispatch one `macos-26` run and record its exact result/artifact separately.
- No current-source Kotlin/Native, iOS Simulator, Framework, Xcode Release, IPA or device verification exists yet. The IPA workflow is unsigned by explicit user choice; signing and installation are not claimed.

### ARM64 capacity result — 2026-12-29

- Run #53 (`52541093565`) targeted `ee35517` with `macos-26` and spent 15m03s without acquiring a hosted runner. GitHub reported hosted runner capacity constraints; no build step, Native compilation, IPA, or artifact ran. This does not represent a code failure.
- Current local batch is newer than #53 and includes cross-session favorites/undo, provider OAuth refresh tests, bounded MCP tools pagination, iOS Speech adapter and composer keyboard shortcuts. Run one current-tip free ARM64 workflow only after the batch is validated and pushed; do not cancel/retry the old run (already terminal).

### Latest shared and Compose validation — 2026-12-29

- Shared JVM suite: **435/435 passed**, 0 failures/errors, after integrating OAuth refresh, model discovery, MCP, favorite undo, Skills, and keyboard helper tests.
- `:shared-ui:compileAndroidMain`: **BUILD SUCCESSFUL** after adding missing Compose `KeyEvent.key` / `type` imports for Cmd/Ctrl shortcuts. This is Android shared Compose compilation only.
- No current-source iOS Simulator test, Kotlin/Native Framework, or Xcode Release validation has completed. Run #53 was a runner capacity failure on older SHA `ee35517`; one current-tip free ARM64 validation workflow remains necessary. Current workflow deliberately produces no IPA.

### Apple workflow #58 failure — 2026-12-31

- Run #58 ([Actions](https://github.com/yhx122/RikkaHub-Apple/actions/runs/52974213676)) used `macos-26` ARM64 on SHA `686ec94`. Shared-core iOS Simulator tests passed. `:shared-ui:compileKotlinIosSimulatorArm64` then failed before UI tests, Framework, and Xcode Release.
- First source errors: `MediaAttachmentAction.ios.kt` interpolated `$label附件` as an unresolved `label附件`; `AssistantMessageSpeechAction.ios.kt` used an unqualified AVSpeechBoundary value. Both fixes are in the current unpushed batch. This was a code failure, not runner capacity.
- Current local validation is shared JVM **471/471**, Android shared UI `:shared-ui:compileAndroidMain` **BUILD SUCCESSFUL**. It does not establish Apple Native or simulator success. Schedule one workflow for the latest pushed SHA after integration; no IPA is produced.

### Apple workflow #60/#61 and queue limit — 2027-01-01

- #60 (`52984329588`, SHA `878057893b2fc27bb628bb2781884e4288ae15d0`, `macos-26`) completed without a runner or build steps. One alternate attempt, #61 (`53094888815`, same SHA, `xcode-27`), acquired ARM64/Xcode 27 and passed shared-core iOS Simulator tests. Shared UI compilation then failed in `PlatformMemoryFileStore.ios.kt`; Framework and Xcode Release did not run.
- The UI call now uses `NSFileManager.createFileAtPath` followed by same-directory POSIX `rename`; this is not Apple-verified yet. #61 ended 4m15s after acquiring a runner, so this failure was code, not capacity.
- New policy: check GitHub REST once, stop actively waiting after 120 seconds, and resume feature work. Keep an unassigned run in the background. Do not cancel a runner that started real work. For each new stable SHA, use at most one compatible free ARM64 workflow attempt; no IPA in this phase.
- Windows verification at current local source: shared JVM **514/514** and `:shared-ui:compileAndroidMain` succeeded. Apple framework/Xcode checks still require a new pushed SHA and ARM64 workflow.

### Latest ARM64 result and workflow safety — 2027-01-01

- Run #62 (`53097048463`) ran on `xcode-27` ARM64 for SHA `e59a9924150da69f94c498509baccd55cdf45179`. Shared-core iOS Simulator tests passed; shared UI compile failed first on unresolved `kotlinx.cinterop.getPointer` in `PlatformMemoryFileStore.ios.kt`. Local source now uses `.cstr.ptr`. Framework and Xcode steps were skipped.
- The workflow has `cancel-in-progress: false` locally so a later same-ref dispatch cannot stop a build already using a runner. This workflow edit is not yet pushed at this note.
- Current working changes also include iOS SQLite/WAL cinterop and Android full-backup decode/import UI plus the LaTeX source alignment fix. Shared JVM 514/514 and Android shared Compose compilation passed, but these later Apple changes await a new runner.
- Do not re-run #62 or cancel anything. Commit/push the next stable source and make one compatible ARM64 attempt once the old run is terminal; leave queue work running in background after the 120-second active wait cap.

### Latest Apple native failure — 2027-01-01

- #63 (`53098058774`) used `xcode-27` for SHA `2fbed0864a9da948756e2f3630eeec2bc1cd531e`; runner allocation succeeded. `:shared-core:compileKotlinIosSimulatorArm64` failed before any simulator tests. First error was unresolved `sqlite3`/`sqlite3_stmt` imported from the wrong package. Later compile diagnostics also identified the unsupported `ByteArray.isNullOrEmpty()` call and missing `kotlinx.cinterop.addressOf` import.
- Local fixes switch opaque forward declarations to `cnames.structs.*`, use an explicit non-empty WAL check, and import `addressOf`/`value`. These are not yet Apple-verified. Framework and Xcode Release were skipped.
- The fixed workflow is now pushed with `cancel-in-progress: false`; #63 was terminal before any subsequent dispatch. One new stable SHA may receive one `xcode-27` attempt. Keep the 120-second active queue cap and do not generate IPA.

- Runner dispatch policy: actively wait at most 120 seconds. A same-SHA workflow uses one compatible alternate runner at most; leave a queued run in the background and continue feature development. Never cancel a run after a runner has been assigned. #64 on `xcode-27` is in progress for `5ad5be9`; it does not include the current settings/MCP batch.

- #64 confirmed the native SQLite error in `readRows`; fixed the loop result. The queued #65 targets the same known-bad SHA and should be replaced by one run for the corrected tip.
- Corrected SHA `2cebec0` has one `xcode-27` run (#66) queued. `xcode-27` remains the compatible ARM64 choice for Kotlin/Native 2.5.0; no alternate was dispatched. Active waiting is capped at 120 seconds, after which the queued run stays in the background. The local shell lacks `gh`, and direct API DNS lookup failed, so query status only when a working API/CLI path is available.
- #66 is now complete: core iOS Simulator tests passed, UI compilation failed at `DocumentAttachmentAction.ios.kt:77` because the QuickLook superclass call used a non-designated initializer. The source now uses `QLPreviewController(nibName = null, bundle = null)`. After normal push of one stable current SHA, dispatch one `xcode-27` ARM64 run; do not rerun #66. No IPA.
- #67 is running on `xcode-27` for SHA `3a7f513`; it has a real runner, so leave it intact. A Provider discovery endpoint fix is the next uncommitted common-code batch; wait for #67 to finish before dispatching another run to avoid building two SHA batches in parallel.
