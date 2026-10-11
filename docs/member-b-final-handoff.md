# B：新版界面、心跳与数据库收尾交接

日期：2026-10-11。B 分支：`feat/member-b-final-verification`。
基线：A 的 `codex/heartbeat-integration` / `265aba0`，其中已包含 C 的邮局界面 `36e3ac5`。

## 对齐结果

- A 已在 `ServerApplication` 接入 B 的 `FileTransferService`，初始化数据库后、开放连接前清理遗留传输；不再沿用早期文档的“等待 A 接线”状态。
- C 的七个新表情及旧企鹅兼容标记，作为普通 `message.content` 原文保存。B 不转换成图片路径、不修改标记；图片渲染和 classpath 资源由 C 管理。
- 心跳使用既有协议，不新增数据库表或 Repository 接口，不持久化心跳消息。
- 当前数据库、Service、Repository 无需因这轮 UI/心跳更改。没有扩展动态群管理、离线投递或自动重连。

## 本次 B 提供

1. `MemberBFinalPersistenceTest`：临时真实 SQLite 上验证全部当前表情、旧/未知标记及中文换行原样保存；重新建立 JDBC 对象并再次初始化后，私聊/群聊历史、群成员和投递标志不丢失。
2. 私聊和群聊 SQLite 分页回归：相同时间戳、复合游标，翻页期间插入较新消息，再重新打开数据库；旧记录无重复遗漏，新记录从新的首页查询取得。这不代表任意回填旧时间消息均有快照隔离。
3. 文件重启一致性：三种未完成状态转 FAILED；COMPLETED/REJECTED/FAILED 均保持，元数据不变，重复清理为 0；FILE_REQUEST 不混入普通文本历史。
4. [只读一致性检查 SQL](../sql/check-consistency.sql)：外键、文件请求与元数据对应、合法状态、大小/逻辑路径、消息类型/目标。正常库返回 0 行；测试也验证它能报告人工构造的异常而不修改数据。
5. [数据库 ER、字段约束与个人实现说明](database-design.md)：供课程报告和答辩使用。

新增测试只接触 JUnit 临时库，不访问实际 `data/chat.db`。2026-10-11 在 Windows、JDK 17、Maven 3.9.9 下执行 `verify`：242 项测试通过（新增 5 项），0 失败、0 错误、0 跳过，JAR 打包成功；另检查文档链接和 `git diff --check` 通过。本次未执行 `clean` 或删除文件。

## A、C 如何接续

- A：本次没有新的生产接口，无需补适配器。审阅 B 的测试、SQL 和说明后自行决定如何纳入统一联调版本；B 不合并到 A、C、develop 或 main。
- C：不用改客户端。继续保留全部图片资源和文本标记；数据库内容等于发送内容，不等于 UI 的摘要 `[表情] ...`。
- 三人继续用 A 的统一版本进行真实多机验收。本 B 分支只是基于该版本增加核对材料，不自行宣布新正式版本。

## B 在实际数据库上的核对步骤（仍需现场执行）

1. A 运行 `ServerMain`，提供日志中 `SQLite initialized:` 的完整路径；B 在 A 电脑上用 Navicat 17 打开**同一个文件**。B 自己电脑的 `data/chat.db` 不是 A 的实时数据库。
2. 客户端发一条普通私聊、一条 `[表情包·纸狐1·在呢]`、一条群表情。Navicat 刷新 `message`，核对 ID、账号、实际群 ID、type、content；退出重登后的 Socket 历史仍应相同。不要求群 ID 必然为 1。
3. 完成/拒绝/取消文件后，使用下面的只读查询核对双方账号、文件名、大小和终态；0 字节和 10 MiB 大小也核对。100% 进度和实际文件存在本身不能替代 COMPLETED 记录。
4. 执行 `sql/check-consistency.sql`，所有问题汇总为 0 行才表示这几项结构/业务一致性检查通过。活跃服务器有 REQUESTED/TRANSFERRING/VERIFYING 是正常的，不能手动改为终态。
5. 所有传输结束后，由 A 按团队安排停止并重启**唯一**服务端，再查消息和文件终态。不要为检查而同时启动第二个服务器；启动遗留清理会影响活动传输。
6. 留下脱敏验收记录：时间、版本、测试账号、messageId/transferId、观察到的内容/状态及结果。不要把真实数据库、密码摘要、私人文件或私人截图推到 GitHub。

```sql
-- 注册展示不暴露 password_hash / password_salt。
SELECT id, username, nickname, created_at FROM user ORDER BY id DESC LIMIT 20;
SELECT message_id, sender, receiver, group_id, type, content, sent_at, delivered
FROM message WHERE type IN ('PRIVATE_CHAT', 'GROUP_CHAT')
ORDER BY sent_at DESC, message_id DESC LIMIT 50;
SELECT f.transfer_id, m.sender, m.receiver, f.file_name, f.file_size,
       f.file_hash, f.status, f.storage_path
FROM file_record f JOIN message m ON m.message_id = f.message_id
ORDER BY m.sent_at DESC, m.message_id DESC LIMIT 20;
SELECT g.id, g.name, g.owner_username, gm.username, gm.role
FROM chat_group g JOIN group_member gm ON gm.group_id = g.id
ORDER BY g.id, gm.username;
```

`delivered=1` 表示私聊对方 Socket 写出成功，不表示已读；群消息没有逐成员投递字段。文件终态由 `file_record.status` 判断，不能用文件请求的 `message.delivered` 推断传输完成。Navicat 手动刷新即可，不是程序运行依赖。

本次自动化核对没有直接打开队友实际运行库，不能将 A/C 的多机界面反馈冒充 B 的 Navicat 验收。跨电脑连续历史分页、超限拒绝、传输中物理断网和边传边聊等尚未确认项目，仍按 `requirements-audit.md` 安排，不重复宣称通过。
