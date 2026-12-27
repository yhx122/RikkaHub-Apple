# Apple 模块边界

原版语义以 app/data/model/Conversation.kt（完整路径见 SOURCE_MAP.csv）和 ai 的 UIMessage 为准。保留 CMP-first、iOS 15。设计决策沿用 DECISIONS.md。

| 层 | 当前接口与约束 | 下一步 |
|---|---|---|
| shared-core/chat | ChatConversation.nodes 对应 messageNodes，alternatives 对应 messages，selectedIndex 对应 selectIndex。按消息 ID 替换保留兄弟分支，新增选择新项，短输入保留尾部 | 先用原版数据夹具覆盖 UUID、时间精度、助手配置、空节点和未知消息部件，再决定持久化格式 |
| shared-core/provider | 会话消费流式事件，配置不含凭据。平台凭据库按 ID 读取 | 协议适配器独立解析 reasoning、usage、tool calls，不把 OpenAI 配置当通用 schema |
| shared-ui | 根组件协调临时单会话。预览和引用纯函数不执行链接或工具 | 拆分会话列表、详情、设置，接入原版 BetterText |
| Apple | Swift 持有 Keychain、文件和系统服务 | 迁移需版本、备份、校验、失败回滚。工具需显式授权和沙盒 |

单会话 JSON 仅用于纵向切片。禁止直接覆盖原版数据库或丢弃未知字段。公共数据契约由调度者统一合并。
