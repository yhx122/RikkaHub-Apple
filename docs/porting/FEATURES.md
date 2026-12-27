# 功能范围与实施状态

**范围决定：原版实际存在的普通用户与高级功能均保留在目标中。** 移植阶段按依赖顺序推进；阶段里程碑不构成 Lite/MVP 交付。尚未从源码确认的用户清单项标为“待源码定位”，不会据此臆造原版实现。

| 功能组 | 范围 | 源码线索 | 当前移植状态 |
|---|---|---|---|
| 聊天、消息树、分支、重新生成、停止生成、流式处理 | 保留 | `app/`、`ai/`；`Conversation.kt`、`ConversationSession.kt`、`ChatService` | 部分实现：CMP 聊天纵向切片源码包含文本/推理 SSE、用量、停止、重新生成、答案分支选择和 Provider 切换时保留消息树；仅一个 `primary` 会话快照，尚无完整会话 CRUD/列表。Run #28 在 CMP 编译时失败；Run #29 在 shared-core 编译时失败，当前提交尚未完整编译。真实 API 和真机聊天未验收 |
| 多 Provider、多模型、认证与 OAuth | 保留 | `ai/`、`oauth/`、`app/` | 部分实现：多个 OpenAI Compatible profile、UserDefaults 非秘密配置和 Keychain 密钥适配有源码；Base URL 校验、手动模型 ID 和 Keychain 自定义 header 值读取有源码。Run #29 在 `ProviderProfileRepository.kt:59` 因 Ktor `Url.host` 可空而编译失败。Anthropic/Gemini 原生协议、Provider 发现、OAuth、真实服务和这些新改动的 Xcode 构建均未验证 |
| 多助手、提示词、记忆、注入和配置快照 | 保留 | `app/`；`Assistant.kt`、`ConversationConfig.kt` | 尚未移植 |
| Markdown、LaTeX、代码高亮、推理和选择能力 | 保留，BetterText 核心能力不可降级 | `app/`；BetterText Gradle catalog entries | ae02343 仅迁移预览与引用判断，未接入渲染器 |
| 图片、文档、OCR、附件和文件处理 | 保留 | `document/`、`app/`、`mediagen/` | 尚未移植 |
| 联网搜索、网页读取 | 保留 | `search/`、`web/` | 尚未移植 |
| 语音输入、TTS | 保留 | `speech/` | 尚未移植 |
| 图片/视频生成及其他媒体功能 | 保留 | `mediagen/`、`app/` | 尚未移植 |
| Function Calling | 保留 | `ai/`、`app/`；需按实际调用链逐项映射 | 尚未移植 |
| Agent 自主执行 | 保留；执行循环与权限/平台能力适配分层 | `app/`、`workspace/`、工具调用代码待定位 | 尚未移植；实际存在性和边界待源码定位 |
| MCP 客户端与服务器管理 | 保留 | `mcp` Gradle dependency、`app/` | 尚未移植 |
| Skills 技能系统 | 保留 | `app/` 配置和工具链待定位 | 尚未移植；源码位置待定位 |
| SSH、Terminal、Shell、Git、Workspace、文件编辑 | 保留 | `terminal/`、`workspace/`、`app/` | 尚未移植；需适配 iOS 沙盒和进程边界 |
| 备份、恢复、知识库和自动化任务 | 保留 | `app/`、`document/`、`workspace/`；待逐项定位 | 尚未移植；实际存在性待源码定位 |
| iPad 导航、多窗口、窗口尺寸及 Apple 系统交互 | 为 Apple 新增适配 | 新增 CMP/SwiftUI/UIKit 层 | 部分实现：Run #25 真机确认基础 CMP 窗口、Sakura/Material/中文显示；当前宽屏布局是单会话双列的起步实现，多会话导航、多窗口、Stage Manager、键盘/触控板和 VoiceOver 尚未实现/验收 |

## 功能状态定义

- **尚未实现**：没有可用的 iOS/CMP 实现。
- **部分实现**：仅有一部分用户场景可用，缺失项必须列明。
- **实现完成**：该功能的批准范围内场景具备真实实现。
- **编译验证通过**：指定版本和目标构建成功，附构建日志。
- **自动化测试通过**：相关协议、持久化、工具流程等测试通过。
- **真机验证通过**：指定 iPhone/iPad 真实设备和实际服务通过。

编译通过不自动推进任何功能状态。删除、降级或以模拟数据替代都必须先取得用户决定。

## Agent 与 Function Calling 边界

Function Calling 描述一次或多次模型工具请求、工具执行结果及回传。Agent 还需管理跨轮任务状态、执行步骤、失败恢复和权限策略。两者使用同一工具协议时仍须分别记录实现和验收；iOS 文件、网络、Shell 等能力由平台执行适配器约束，不能由模型响应直接绕过权限边界。
