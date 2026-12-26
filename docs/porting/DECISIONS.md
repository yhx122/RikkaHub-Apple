# 项目决策记录

| 项目 | 决定/状态 | 说明 |
|---|---|---|
| 项目范围 | 已批准：完整 RikkaHub Apple 移植 | 原版实际存在功能原则上全部保留；不做 Lite/MVP |
| 产品基线 | 已批准：RikkaHub 3.4.1 Android 源码 | `RikkaHub-iOS-Lite` 不是产品实现基线 |
| 架构 | 已批准：CMP-first 混合 | CMP UI、KMP 可移植业务、SwiftUI/UIKit 平台服务 |
| 主要设备 | 已批准：iPad 优先，兼容 iPhone | 双栏、多窗口和窗口变化纳入验收 |
| 源码目录 | 已批准：`D:\creat\RikkaHub-Apple` | 独立工程；不得改原版目录或旧 Lite |
| GitHub 上传 | 已批准用于私有 Actions 构建 | 不建公开 remote；不上传密钥；首次手动构建只用已有额度 |
| Runner 偏好 | 已批准方案 A：iOS 用 ARM64 `xcode-27`，Intel 继续跑适用任务 | 原版 Kotlin/AGP/Gradle 不降级 |
| iOS 最低版本 | 待用户决定 | 不能从 Lite 继承 |
| 组件/品牌资源授权 | 待审计和必要时作者确认 | 不假定开源许可证覆盖商标或第三方资源 |

## 工具链检查结果

用户已选方案 A。官方矩阵确认 Kotlin 2.5.0 支持 Gradle 8.14–9.8.1、AGP 8.8.2–9.4.1、Xcode 27.0；当前 Gradle 9.6.0 与 AGP 9.4.1 均在范围内。`xcode-27` 是 ARM64 Runner，Intel `macos-15-intel` 用于兼容检查。KMP/CMP Gradle 配置和 Native link 仍待真实编译确认。账户额度和超额阻止状态见 `BUILD_AND_RUNNERS.md`。

## 工作流与费用边界

- 首次云端构建只在私有仓库手动运行；不使用定时、push 或 release 触发。
- 工作流不含 Apple 登录、签名或 Provider 密钥；构建日志 artifact 保留 7 天。
- Actions budget 保持 `$0 / Usage blocked`。仅用当前 included compute；额度或账号策略阻止 runner 时停止，不调整预算、不改为公开仓库、不转用付费服务。
- 工程目前尚无 iOS Xcode app target；首次云端构建验证 KMP/CMP `iosArm64` framework，不产生 IPA。IPA workflow 待 app shell 集成。
