# Apple 模块边界

原版语义以 app/data/model/Conversation.kt（完整路径见 SOURCE_MAP.csv）和 ai 的 UIMessage 为准。保留 CMP-first、iOS 15。设计决策沿用 DECISIONS.md。

| 层 | 当前接口与约束 | 下一步 |
|---|---|---|
| shared-core/chat | ChatConversation.nodes 对应 messageNodes，alternatives 对应 messages，selectedIndex 对应 selectIndex。按消息 ID 替换保留兄弟分支，新增选择新项，短输入保留尾部 | 先用原版数据夹具覆盖 UUID、时间精度、助手配置、空节点和未知消息部件，再决定持久化格式 |
| shared-core/provider | 会话消费流式事件，配置不含凭据。平台凭据库按 ID 读取 | 协议适配器独立解析 reasoning、usage、tool calls，不把 OpenAI 配置当通用 schema |
| shared-ui | 根组件协调临时单会话。预览和引用纯函数不执行链接或工具 | 拆分会话列表、详情、设置，接入原版 BetterText |
| Apple | Swift 持有 Keychain、文件和系统服务 | 迁移需版本、备份、校验、失败回滚。工具需显式授权和沙盒 |

单会话 JSON 仅用于纵向切片。禁止直接覆盖原版数据库或丢弃未知字段。公共数据契约由调度者统一合并。

## Conversation 导入契约（待实现）

- 原版 `Conversation.kt` 的 `Conversation.id`、`assistantId`、`folderId` 和注入绑定是 UUID；节点与消息也各有 UUID。Room 将 UUID 写成字符串。临时 `ChatConversation` / `MessageNode` / `ChatMessage` 只存字符串；导入必须保留原字符串，不生成替代 ID，并校验格式、重复 ID 和节点归属。
- Room `ConversationEntity` 保存会话元数据；`message_node` 以 `node_index` 排序，`messages` 是 `List<UIMessage>` JSON，`select_index` 是所选分支。Entity 的 `nodes` 列已不承载节点。按节点顺序导入，保留全部 `messages` 与选择索引；不得只导入当前分支。空节点、坏索引或损坏 JSON 要报告/隔离，不能静默重编号或丢弃。
- 时间不等价：Room 会话 `create_at` / `update_at` 是 epoch 毫秒；原版 `UIMessage.createdAt` / `finishedAt` 是 `LocalDateTime`（无时区）；临时模型统一用 epoch 毫秒。会话毫秒可原样映射；消息本地时间没有明确时区时不得擅自当 UTC 转换，需保留原值或由明确时区的导入步骤转换。
- 临时会话缺少 `chatSuggestions`、`isPinned` 以外的 `customSystemPrompt`、`modeInjectionIds`、`lorebookIds`、`workspaceCwd`、`folderId`；其 `ConversationConfig` 也只有 provider/model、reasoning 与 web search 简化字段，不能表达原版模型 UUID、reasoning level、MCP、workspace、skills 及 search 细节。`systemPrompt` 不自动等价于原版可空 `customSystemPrompt`。这些字段未映射前不得宣称无损迁移。
- 原版 `UIMessage` 还含 annotations、model snapshot、usage / lastUsage、generation time、step count、translation、checkpoint 与完成时间。`UIMessagePart` 包含 metadata 及 image/video/audio/document/reasoning/search、旧 tool_call/tool_result、新 Tool、server_tool 和 notice；临时 `ChatPart` 的简化 Tool/Reasoning/附件字段不能完整表达这些结构（包括拒绝原因/回答、工具元数据与 JSON、reasoning 类型和时戳）。未知或暂不支持的 part 必须原样保留，或让该条记录明确失败；禁止静默降级为文本。
- 安全导入先只读原 Room schema/version 和数据库，在独立目标存储写入临时副本；校验会话与助手/节点引用、节点顺序、UUID 唯一性、分支索引及 JSON，再原子提交并读回核对。原库保持不变；失败时保留可诊断记录，不发布半导入会话。
- 回归夹具至少覆盖：多节点及多答案非零选择、旧/新 Room 节点存储、空/损坏节点、UUID 字符串稳定往返、LocalDateTime 与 epoch 毫秒边界、完整会话配置/绑定字段、每类 UIMessage 字段、所有已知 part 子类型及未知 subtype、工具审批状态和附件 URI；导入后比较 ID、顺序、选择、字段与原始未知 JSON。
