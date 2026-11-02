# 动态群管理：A/B 正式服务端整合

日期：2026-11-02。统一开发分支 codex/extended-features。

## 整合来源和状态

- B：功能 ccd08e3，最新交接 45ecf5c，来源 feat/dynamic-group-service；在 A 的 b517f3c 后无冲突合入开发分支。
- A：ServiceGroupManagementOperations 委托 B 的六个真实 GroupService 方法；GroupManagementHandler 已注册到正式 ServerApplication。ServerMain 启动日志新增 GROUP_REQUEST。
- C：后续 8897df0 已在本开发分支整合，现有 ClientMain 提供群管理网关和界面，公共 GROUP_REQUEST/RESULT 字段未改变；最新验证及待验收流程见 [三端整合](client-group-integration.md)。

建群、列表、成员、按号加入、退出、群主解散已可通过正式服务器 Socket 调用；权限、限额和动态变更事务沿用 B 实现。未改 SQLite 表，不迁移运行库。main/develop、B/C 原分支未修改。本轮未启动实际 5050/5051 服务或操作用户 chat.db；服务端正式源码接线与随机端口自动集成测试已完成，用户本机仍需后续统一更新/重启后才运行新版。

## 补齐群发送与成员变更的并发边界（供 B 审阅）

原固定群处理是独立连接“查成员→存消息”，不能在动态退群/解散并发时提供一致性。A 新增 repository.GroupMessageStore.saveForMember(GroupMessage)，正式实现 JdbcGroupMessageStore：

1. 从会话覆盖 sender，校验内容后进入 SQLite BEGIN IMMEDIATE，与 B 六动作的写事务竞争同一数据库写锁。
2. 在同一连接和同一事务中验证群存在、发送者是成员，读取账号升序的成员快照，并插入 message；任何一步失败回滚。
3. 提交成功后才返回不可修改的成员快照。GroupMessageHandler 只向该次已提交快照的当前在线连接转发，Socket I/O 不占用数据库事务锁。

明确顺序：
- 发送先提交，随后成员退出：保存有效，接收快照含退出前成员。已经提交的消息可能在退群成功提示之后才从网络到达，不承诺撤回在途消息。
- 退出先提交：该账号随后发送失败，不能落库；群主后续发送快照不再含退出者。
- 发送先提交，随后解散：B 级联删除已存群历史；仍可能存在这次已提交消息的在途转发。历史删除不是网络消息撤回。
- 解散先提交：随后群发送被 GROUP_PERMISSION_DENIED 拒绝，不复活群、不插入悬空消息。
- 重复 messageId 插入失败时不广播第二次；数据库错误仍提示结果未确认，不让客户端自动重发正文。

这是 A 当前实现并测试的事务契约，不冒充 B 已审查通过。请 B 对新 GroupMessageStore/JdbcGroupMessageStore 及下面的并发测试进行复核；如希望业务入口归入 B Service，可以保持该原子语义后委托替换，不能退回多连接先查再存。SQL 位于 JDBC Repository，服务端 Handler 不含 SQL。

保留的 GroupMessageHandler 三参数旧构造器标记 Deprecated，仅兼容固定成员单元测试；正式 ServerApplication 只使用新的事务仓储构造器。不要将旧构造器用于动态生产服务。

阶段二逐人待投递记录尚未实现：后续必须在上面消息/成员快照的同一事务内创建，不可以提交后再单独补记录。当前仍只广播在线成员，不声称群离线补发已经完成。相同原则适用于退群/解散后待投递权限处理。

## 验证

本轮定向 47 项测试通过：B 的 23 项动态业务/事务、A 的 14 项处理器测试、既有正式群聊 3 项及新增 7 项接线/发送事务测试。包括：

- ProductionDynamicGroupTest：真实 ServerApplication、Socket 与临时 SQLite；匿名请求、伪造 sender、实际生成群号、成员查询、重复加入、真实群消息存储/转发、非群主不能解散、群主不能直接退出、退群后拒发/拒查历史、解散后历史删除/拒绝再加入。
- JdbcGroupMessageStoreTest：提交快照/退群顺序、解散删除、写入故障回滚和锁释放、重复消息不二次存储；独立 JDBC 仓储实例并发发送与退群、并发发送与解散各 10 次，结果只允许合法事务顺序，检查无外键异常。
- 原正式固定群聊天、B 限额与回滚测试均保留，不将内存测试替身当作正式 JDBC 验证。

JDK 17 / Maven 完整 verify：311 项测试通过，0 失败、0 错误、0 跳过，JAR 构建成功。自动测试不等于 C 界面或三人多机新增群管理验收。

## 给 C 的接续

基于本开发分支取得 A/B 整合后接既有 DTO：CREATE 成功的新群号在 groups[0]，其响应 groupId 仍为 0；成员/群列表刷新沿用原协议；退群/解散后关闭或禁用对应会话。解散确认明确删除群历史。未知群/非成员/非群主拒绝均按 GROUP_PERMISSION_DENIED 处理。

C 提交后，A 先审查并整合，再只做新群的“创建→加入→聊天→退出拒发→群主解散”一轮实际界面验收，不重复旧文件/表情的全部手工测试。用户当前不用手动改服务器参数或重复跑 FixedGroupSetupMain。

## B 复核与 C 整合的后续状态

用户转达 B 对 748c868 复核通过，无阻塞问题、无补改代码；意见仅覆盖本轮服务端并发整合。C 8897df0 后续已纳入本分支，下一步按三端整合文档做新增群管理 UI 验收。本页 311 项是 A/B 接线时的历史测试总数，最新总数以三端记录为准；不把 B 评审当成 UI 或多机已验收。
