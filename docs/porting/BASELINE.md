# 源码基线与许可证记录

## 导入来源

- 来源工作目录：`D:\creat\rikkahub-3.4.1`
- 源码声明版本：`app/build.gradle.kts` 中 `versionName = "3.4.1"`、`versionCode = 203`
- 源码工作目录没有 `.git`，因此当前无法记录其 Git tag、commit 或完整上游历史。
- 旁边的归档 `D:\creat\rikkahub-3.4.1.zip` SHA-256：`D316C6B9969C75A35F864D93C84AEE55E18B601123043C12AF98A2256885A53A`。该值仅标识归档；归档与已导入工作目录是否逐文件一致尚未核对。
- 导入目标：`D:\creat\RikkaHub-Apple`
- 本地 Git 分支：`main`；author 已通过仓库级 `.git/config` 配置，全局 Git 配置未修改。私有 remote：[`yhx122/RikkaHub-Apple`](https://github.com/yhx122/RikkaHub-Apple)。基线与 KMP 起始变更提交为 `51c578d`，macOS wrapper 可执行位修复为 `c1b81ca`。

## 导入处理

导入了原版源码、构建文件、文档、资源和许可证。排除了 Gradle/IDE/Native 构建缓存、`build` 与 `node_modules` 目录，以及 `local.properties`、服务配置、签名文件、`.env` 和常见私钥容器文件名。没有读取任何凭据内容。

导入后共有 1,579 个文件、600 个目录。后续清理和改造均在本目录进行；原版工作目录与旧 Lite 不作为写入目标。

## 许可证维护

- 原版根目录 AGPL-3.0 `LICENSE` 随基线保留。
- 模块和第三方依赖可能带有独立许可证；必须逐项检查其源码、二进制、字体、图标和图片资源。
- `terminal/` 与 BetterText 等组件的上游声明须按实际随附文件和依赖版本记录，不从模块名称推断授权。
- 本记录不构成法律意见。个人使用、侧载、少量分发、公开发布和未来上游分支应分别完成义务核对。

## 文件级来源记录规则

`SOURCE_MAP.csv` 先记录原版模块到目标模块的映射。每次搬移或改写文件时，追加原版相对路径、目标相对路径、改动类别、原因、状态和许可证依据。类别使用 `upstream`、`kmp-change`、`ios-platform`、`new`。

## 字体随附声明

保留原始 TTF 中的版权信息。以下文本供源码分发核对，App 打包时还需携带适配版本的声明。

- google_sans_flex.ttf 内嵌 Copyright 2015 Google LLC. All Rights Reserved. 及 SIL OFL 1.1。[Google Fonts 来源](https://raw.githubusercontent.com/google/fonts/main/ofl/googlesansflex/OFL.txt) 的[许可文本](licenses/GoogleSansFlex-OFL.txt)署名为 The Google Sans Flex Authors，待比对该字体版本。
- jetbrains_mono.ttf 内嵌 Copyright 2020 The JetBrains Mono Project Authors 及 SIL OFL 1.1。[JetBrains 来源](https://raw.githubusercontent.com/JetBrains/JetBrainsMono/master/OFL.txt)及[许可文本](licenses/JetBrainsMono-OFL.txt)。
