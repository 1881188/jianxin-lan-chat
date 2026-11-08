# 数据库目录（成员 B）

`init.sql` 是 SQLite 数据库结构的初始化依据。当前十二表为 `user`、`chat_group`、
`group_member`、`message`、`file_record`、`message_delivery`、`private_contact`、
`contact_note`、`friendship`、`friend_request`、`group_read_state` 和 `attachment`，
含相应索引、外键与检查约束。当前 ER 与字段说明见 [数据库设计](../docs/database-design.md)。

服务端通过 `DatabaseManager` 打开项目相对路径 `data/chat.db`，每个 JDBC 连接都会启用
`foreign_keys`。`SchemaInitializer` 可以对空数据库执行 `init.sql`，也可以安全地重复执行。
运行数据库属于本地数据，不提交 Git；Navicat 17 仅用于打开同一个 `data/chat.db` 查看结果。

## 只读检查脚本

- `check-consistency.sql`：数据关系一致性检查。
- `check-attachments.sql`：服务器附件元数据核对，与旧实时文件记录分开。
- `check-recovery.sql`：按接收账号及唯一正文标记，核对逐人补收记录、ACK 与独立阅读位置。

恢复核对只修改脚本开头 VALUES 行的两个占位参数，下方保护条件保持原样；未填写参数时不返回结果。查询不会触发补收、更新确认或修复业务数据。ACK 表示客户端模型接纳，`is_read` 反映接收人上报的会话阅读位置，不是给发送者新增的已读回执；全局 sequence 差不是会话未读条数。

这些脚本是排查及报告素材，不要求为执行它们重新断网或清库。无记录应先检查账号、标记、数据库路径及当前群关系；数据库中只有一条记录不证明客户端只显示一次。详细步骤及证据边界见 [B 恢复持久化交接](../docs/member-b-recovery-20261108.md)。
