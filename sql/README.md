# 数据库目录（成员 B）

`init.sql` 是 SQLite 数据库结构的唯一初始化依据，包含 `user`、`chat_group`、
`group_member`、`message` 和 `file_record` 五张表及其索引、外键和检查约束。

服务端通过 `DatabaseManager` 打开项目相对路径 `data/chat.db`，每个 JDBC 连接都会启用
`foreign_keys`。`SchemaInitializer` 可以对空数据库执行 `init.sql`，也可以安全地重复执行。
运行数据库属于本地数据，不提交 Git；Navicat 17 仅用于打开同一个 `data/chat.db` 查看结果。
