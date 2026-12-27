# 项目决策记录

| 项目 | 决定/状态 | 说明 |
|---|---|---|
| 项目范围 | 已批准：完整 RikkaHub Apple 移植 | 原版实际存在功能原则上全部保留；不做 Lite/MVP |
| 产品基线 | 已批准：RikkaHub 3.4.1 Android 源码 | `RikkaHub-iOS-Lite` 不是产品实现基线 |
| 架构 | 已批准：CMP-first 混合 | CMP UI、KMP 可移植业务、SwiftUI/UIKit 平台服务 |
| 主要设备 | 已批准：iPad 优先，兼容 iPhone | 双栏、多窗口和窗口变化纳入验收 |
| 源码目录 | 已批准：`D:\creat\RikkaHub-Apple` | 独立工程；不得改原版目录或旧 Lite |
| GitHub 上传 | 已批准用于私有 Actions 构建 | 不建公开 remote；不上传密钥；首次手动构建只用已有额度 |
| Runner 偏好 | 已批准：iOS 构建使用 ARM64 macOS Runner；`macos-26` 与 `xcode-27` 都有完整链路证据，workflow 当前默认 `macos-26`；Intel 仅跑适用检查 | 原版 Kotlin/AGP/Gradle 不降级；Kotlin/Native iOS targets 不在 Intel host 上构建 |
| iOS 最低版本 | 已批准并保留：iOS 15.0 | 当前 Xcode project target 为 15.0；若新依赖要求更高版本，先记录证据再征求用户决定 |
| 组件/品牌资源授权 | 待审计和必要时作者确认 | 不假定开源许可证覆盖商标或第三方资源 |

## 工具链检查结果

用户已选方案 A。官方矩阵确认 Kotlin 2.5.0 支持 Gradle 8.14–9.8.1、AGP 8.8.2–9.4.1、Xcode 27.0；当前 Gradle 9.6.0 与 AGP 9.4.1 均在范围内。ARM64 `macos-26` 已有 Framework→Xcode App→IPA 完整实测，`xcode-27` 也有完整构建及真机启动证据；最新提交仍需恢复绿灯构建。Intel Kotlin/Native iOS host 不兼容。账户预算设置和运行记录见 `BUILD_AND_RUNNERS.md`。

## 工作流与费用边界

- 首次云端构建只在私有仓库手动运行；不使用定时、push 或 release 触发。
- 工作流不含 Apple 登录、签名或 Provider 密钥；构建日志 artifact 保留 7 天。
- Actions budget 保持 `$0 / Usage blocked`。仅用当前 included compute；额度或账号策略阻止 runner 时停止，不调整预算、不转用付费服务。后续用户已授权通过 BLOCKERS.md 中所有公开检查后将原仓库改为公开。
- 工程已有原生 SwiftUI app target 作为 CMP 容器；正式工作流关闭 Apple 签名并生成 ARM64 unsigned IPA。用户侧载签名只在 Run #25 对应 IPA 上验收过启动，当前提交需另行构建和真机验收。
