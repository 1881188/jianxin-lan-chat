# SQLite 数据库设计与 B 个人实现说明

2026-11-06 文件交互更新：新增 attachment 表保存服务器附件 STAGING/READY 和会话消息关系；原 file_record 继续保存旧实时传输的状态，不将本地下载状态混写为全群下载状态。详情见 [服务器附件](stored-attachments.md)，只读核对见 [附件 SQL](../sql/check-attachments.sql)。

2026-11-06 增补：另新增 private_contact 和 group_read_state，分别保存私聊联系人/阅读位置和逐成员群阅读位置。它们与 message_delivery 的接收确认不同；群阅读位置复合外键指向 group_member，退群/解散级联清除。当前字段与行为见 [私聊联系人](contact-read-state.md) 及 [群未读](group-unread-and-file-layout.md)。下方原始 ER 图保留为阶段材料，最终报告须将这些增补表和关系一并整合。

阶段二更新（2026-11-05）：下面保留原五表设计依据；新增第六表 message_delivery、确认语义和增量迁移见 [B 离线持久化交接](member-b-offline-delivery.md)。不能再用旧私聊 Socket 写出语义描述新投递行的应用确认。

依据：`sql/init.sql`、当前 JDBC / Service 源码；版本基线 `265aba0`。
本说明不增加表或字段，可直接用于报告素材；实际课程报告仍须由三人整合并按教师格式完成。

## 架构与 ER

Swing → Socket → A 的身份/路由处理 → B 的 Service / Repository → SQLite JDBC。
只有服务端连接数据库；Navicat 17 是查看、查询和答辩工具，未安装也能运行系统。

```mermaid
erDiagram
    user ||--o{ chat_group : owns
    user ||--o{ group_member : joins
    chat_group ||--o{ group_member : includes
    user ||--o{ message : sends
    user o|--o{ message : receives_private_or_file
    chat_group o|--o{ message : receives_group
    message ||--o| file_record : has_file_metadata
    user {
        INTEGER id PK
        TEXT username UK
    }
    chat_group {
        INTEGER id PK
        TEXT owner_username FK
    }
    group_member {
        INTEGER group_id PK,FK
        TEXT username PK,FK
    }
    message {
        TEXT message_id PK
        TEXT sender FK
        TEXT receiver FK
        INTEGER group_id FK
    }
    file_record {
        TEXT transfer_id PK
        TEXT message_id FK,UK
    }
```

消息的 `receiver` 和 `group_id` 必须恰好一个非 NULL。普通消息没有文件记录；FILE_REQUEST 经服务层与文件记录一起原子创建。ER 中用户名关联实际引用 `user.username`，不是 `user.id`。

## 字段与数据库约束

时间字段均为 INTEGER，应用传入 Unix 毫秒；SQLite 的 INTEGER 不是 Java 32 位 int。
表中除 `message.receiver`、`message.group_id` 外的业务字段均在建表语句中声明 NOT NULL；三个 TEXT 主键仅声明 PRIMARY KEY，应用模型另外校验非空，不能声称 SQL 都显式写了 NOT NULL。

| 表 | 字段 | 约束与含义 |
| --- | --- | --- |
| user | id；username；password_hash；password_salt；nickname；created_at | id 为自增主键；username 唯一；账号、摘要、盐、昵称 trim 后非空；不存明文密码 |
| chat_group | id；name；owner_username；created_at | id 自增主键；name 非空；owner_username 外键引用用户名；群名本身不设唯一约束 |
| group_member | group_id；username；role；joined_at | (group_id, username) 联合主键，避免重复成员；两个外键；role 只允许 OWNER/ADMIN/MEMBER |
| message | message_id；sender；receiver；group_id；type；content；sent_at；delivered | message_id 主键且非空；sender/receiver/群外键；目标二选一；type 非空；delivered 为 0/1，默认 0；content NOT NULL |
| file_record | transfer_id；message_id；file_name；file_size；file_hash；storage_path；status | transfer_id 主键非空；message_id 唯一且外键；文件名/逻辑路径/状态非空；大小 ≥0；摘要为 64 位小写十六进制 SHA-256 |

所有外键 ON UPDATE CASCADE。删除规则：群主、消息发送/接收账号被引用时 RESTRICT；群删除级联群成员/群消息；用户删除级联其群成员；消息删除级联文件记录。这是数据库关系规则，不代表客户端实现了删群/删账号功能。

四个显式索引：`idx_group_member_username`、`idx_message_private_history`、`idx_message_group_history`、`idx_message_unread`。最后一个是接收者非空且 delivered=0 的部分索引，不表示离线自动补发功能已接通。

## Service 校验与 SQL 约束的区别

- 注册/登录：`UserService` 负责输入与账号业务校验；`PasswordHasher` 用标准库 PBKDF2WithHmacSHA256，16 字节随机盐、120000 次迭代、256 位摘要。摘要/盐用 Base64 保存；当前 Socket 未增加 TLS，不能宣传为端到端加密。
- 聊天：`MessageService` 拒绝空白内容，但不 trim/替换正文；表情标记、Unicode 和换行原样保存。A 在调用前把 sender 替换为已认证会话身份。
- 群组：`JdbcGroupRepository.save` 将建群和 OWNER 成员插入放在同一事务；`GroupService` 检查群及成员。固定群初始化可重复运行，但只对单服务实例约定幂等，未增加跨进程唯一群名规则。
- 历史：`HistoryService` 校验页面大小 1–100、复合游标及群成员；JDBC 按 `(sent_at, message_id)` 严格向前翻页，页内按旧到新返回；只查 PRIVATE_CHAT/GROUP_CHAT，不混入文件请求。实时显示、请求关联和去重由 C 负责。
- 文件：`FileTransferService.create` 校验协议策略后，在单事务内写 message 和 file_record，任一步失败回滚。上限 10 MiB、文件名/ID 校验与合法状态跳转在 Java 层，不是 SQL 全部强制。
- 状态：REQUESTED → TRANSFERRING → VERIFYING → COMPLETED；REQUESTED 可 REJECTED；任意非终态可 FAILED。CAS 使用 `WHERE transfer_id=? AND status=?`，并发冲突返回 false；旧的无条件更新 API 不用于正式协调器。
- 重启：A 开放连接前调用 B 的清理，只有三个未完成状态改为 FAILED。COMPLETED/REJECTED/FAILED 不变；不假装断点续传。

`file_record.status` 的 SQL CHECK 目前仅校验非空，合法枚举由服务层保障；`message.type` 同样不是 SQL 枚举约束。报告必须区分 SQL 约束、Java 校验和未接通的功能。

## 初始化、事务与资源释放

`DatabaseManager` 默认解析项目相对路径 `data/chat.db`，每个连接启用 foreign_keys=ON、busy_timeout=5000。`SchemaInitializer` 从 `sql/init.sql` 在事务中执行 CREATE IF NOT EXISTS；已有数据不会因正常再次初始化被删除。它不是旧表结构的自动迁移工具。

仓储使用 PreparedStatement 绑定参数、try-with-resources 关闭连接/语句/结果集；组合写入显式 commit / rollback，失败包装为 DatabaseOperationException 交给上层。SQLite 仍可能在超过等待时间后报告忙，不能声称无限并发写入。

`.gitignore` 已忽略 .db/.sqlite/.sqlite3 及伴随文件。只提交初始化 SQL、源码和测试，不提交某台电脑的运行数据。启动工作目录应为含 pom.xml 和 sql 的项目根目录；不要硬编码个人路径。一个数据库只供一个活动服务器，Navicat 不另启 Java 服务端。

文件字节及接收端 `.part` 由 C 管理，不写 SQLite。`storage_path=data/files/<transferId>/<fileName>` 是逻辑提示，不证明服务端实际保存文件，更不是接收者电脑绝对路径。COMPLETED 由 A 在接收方保存确认及数据库更新成功后发送；B 不凭进度条更新完成。

## B 已交付与证据边界

B 负责建表、JDBC/内存仓储、认证与消息/群组/历史/文件业务服务、事务/CAS/异常处理，以及数据库回归测试和展示 SQL。A 负责 Socket 与路由/协调器，C 负责 Swing、网络客户端、图片资源和磁盘文件。

现有测试涵盖唯一账号、目标/外键约束、消息/群组存储、权限、分页、文件原子回滚与竞争状态；本轮补全新版表情及重开库回归、全部文件终态保护和只读 SQL 检查。正式 Socket 文件/表情/心跳集成测试沿用 A/C 已有测试，不重写其功能。

自动测试使用临时库，不能证明队友生产库或多机网络已验收。实际 Navicat 展示与现场记录按 [B 收尾交接](member-b-final-handoff.md) 执行；最终截图、课程报告、PPT 与发布包仍由团队安排。

## 2026-11-06 增量关系与资料表

本轮 A 增加 friend_request、friendship、contact_note；同意申请与双向关系/联系人原子提交，旧联系人不自动转换为好友，备注只按 owner 查询。另有服务器附件 attachment（字节存储于服务器附件目录，SQLite 只保存元数据）及群阅读位置 group_read_state，不能与早期实时 file_record 设计混淆。字段、权限、迁移和 B/C 复核事项见 [好友与聊天记录入口整合](friends-and-conversation-navigation.md) 及 [服务器附件](stored-attachments.md)。本页此前的 B 个人分工仍是该阶段交付记录。
