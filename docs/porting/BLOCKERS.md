# 未解决问题

## 公开阻塞（保持 private）

- 远端仅 main。对 3af9426 及祖先 23 次提交共 1670 个不同 blob 做文件名、常见凭据模式和私钥标记筛查。原版 app/src/main/java/me/rerere/rikkahub/data/datastore/DefaultProviders.kt 第 30、359 行定义和引用 SEAN_AI_TRIAL_API_KEY，最早见 51c578d。未验证有效性。需服务方明确允许再分发或确认失效并协调替代。仅删除当前行不会消除历史。撤销、改写历史需单独授权。
- 根 AGPL-3.0、terminal 和 material-color-utilities 许可仍在。两个 TTF 内嵌 SIL OFL 1.1 声明，已补充许可文本，Google 字体署名差异见 BASELINE.md。assets/icons 下 61 项及其他视觉资源仍需来源与授权清单。测试 stream-traces 命中模式，需复核脱敏。扫描不能排除所有个人配置、日志或二进制内容。
- 两个启用的 workflow 均为手动触发、contents read，未引用 secrets。公开前复查仓库 Actions 设置、缓存、历史 artifacts、提交身份及新增提交。用户已授权全部通过后公开现有仓库，不另建 remote。

## 验收

- 真实 API 需要授权测试账号和设备端 Keychain。真机聊天、附件、持久化、分支恢复和 iPad 多窗口尚未验收。
