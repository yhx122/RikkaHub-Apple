# 构建工具链与 Runner 决策

## 工具链与兼容性

| 工具 | 使用版本 | 状态 |
|---|---:|---|
| Kotlin / Kotlin Gradle Plugin | 2.5.0 | 保持原版 |
| Android Gradle Plugin | 9.4.1 | 保持原版 |
| Gradle Wrapper | 9.6.0 | 保持原版 |
| Compose Multiplatform | 1.13.0 | 新增；Material 3 基于 1.5.0 |
| Xcode | 27.0 | 官方矩阵兼容；实际 Native link 尚待 CI |

Kotlin 官方矩阵列出 Kotlin 2.5.0 与 Gradle 8.14–9.8.1、AGP 8.8.2–9.4.1、Xcode 27.0 的兼容范围；当前 Gradle 与 AGP 均在范围内。[KMP compatibility guide](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html)

Compose Multiplatform 1.13.0 支持 iOS，要求 Kotlin 2.4.0 或更高用于 Kotlin/Native，并将 Material 3 1.5.0 作为对应实现版本，契合原版依赖。[Compose compatibility](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html), [CMP 1.13 release](https://github.com/JetBrains/compose-multiplatform/releases)

AGP 9+ 的 KMP shared library 使用 `com.android.kotlin.multiplatform.library`，Android app entry module 留在独立的 `:app`。`:shared-ui` 已按此边界配置。[AGP 9 KMP migration](https://kotlinlang.org/docs/multiplatform/multiplatform-project-agp-9-migration.html)

## Runner 选择与架构约束

- iOS Apple 构建使用 GitHub ARM64 `xcode-27` Runner。GitHub 说明该 image 仅在 ARM64 上运行；标准 runner 为 M1、3 vCPU、7 GB RAM。[Xcode 27 image](https://blog.github.com/changelog/2026-09-10-xcode-27-runner-image-now-runs-on-macos-27/), [runner specs](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax)
- Intel `macos-15-intel` / `macos-26-intel` 用于兼容的源码检查、Gradle 检查和处理工作。GitHub runner 表列出 Intel 标准规格 4 vCPU、14 GB RAM。[runner specs](https://docs.github.com/en/actions/reference/workflows-and-actions/workflow-syntax)
- `.github/workflows/apple-kmp-framework.yml` 明确调用 `:shared-ui:linkDebugFrameworkIosArm64` 并验证框架含 arm64。该阶段只验证 KMP/CMP framework，不会产生 IPA。
- 等 Xcode app shell 接入后，真机 IPA 使用 iOS `iosArm64` target；签名信息不得进入仓库。runner 的架构和 app target 的架构分别记录。

## GitHub Actions 费用与触发约束

- Apple framework 和 Intel 检查 workflow 都只允许 `workflow_dispatch` 手动触发，带并发取消、超时、Gradle/Kotlin Native 缓存及日志 artifact；导入的 Android daily/release workflows 已禁用。
- CI 不接收 Apple ID 密码、签名私钥、Provisioning Profile 或 Provider key。
- 个人 GitHub Free 页面显示每月 `$12` included compute。本月 Actions 显示 18 分钟 macOS usage、毛 `$1.12`、included `$1.12`、实付 `$0`。当前可见余额约 `$10.88`，按标准 `$0.062/min` 粗估约 175 分钟；共享额度会变化。[GitHub Actions billing](https://docs.github.com/en/billing/concepts/product-billing/github-actions)
- Actions budget 为 `$0.00` 且状态显示 `Usage blocked`。未修改预算。首次手动构建只使用当前 included compute；如额度或策略阻止 runner 启动，则停止报告，不启用额外付费。
- 此刻没有 remote、上传或云端 run。准备云构建时仅使用 private repository；不创建公开 remote。

## 尚待实际确认

- Gradle 9.6 / Kotlin 2.5 / AGP 9.4 对当前 Windows 和 `xcode-27` runner 的真实配置结果。
- Kotlin/Native 在 ARM64 runner 上下载工具链并 link `iosArm64` framework 的完整耗时。
- Compose 1.13.0 iOS framework 与原版 Material 3 Expressive API 的编译兼容性。
- IPA 的 Xcode project/archive/export 和 Sideloadly 安装流程；当前没有 Xcode app target。
