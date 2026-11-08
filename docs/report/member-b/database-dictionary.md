# 当前数据库字段与约束表

对应代码基线 `b195ab5` 的 `sql/init.sql`，与 A 的文档提交 `0ce5434` 对齐。共十二张业务表、59 个字段、六个显式索引，不计 sqlite_sequence 和自动索引。

PK 后的数字表示复合主键顺序。NOT NULL 列仅记录 SQL 是否显式声明；INTEGER PRIMARY KEY 的行号语义、TEXT 主键上的 CHECK 和 Java 模型校验另行说明，不能把“未显式声明”直接等同于业务允许空值。时间戳按应用传入的 Unix 毫秒保存。

## user  用户账号

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| id | INTEGER | 1 | 未显式声明 | — | — |
| username | TEXT | — | 是 | — | — |
| password_hash | TEXT | — | 是 | — | — |
| password_salt | TEXT | — | 是 | — | — |
| nickname | TEXT | — | 是 | — | — |
| created_at | INTEGER | — | 是 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：(username)。

建表约束原文：

```sql
CREATE TABLE user (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    password_salt TEXT NOT NULL,
    nickname TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    CHECK (length(trim(username)) > 0),
    CHECK (length(trim(password_hash)) > 0),
    CHECK (length(trim(password_salt)) > 0),
    CHECK (length(trim(nickname)) > 0)
);
```

## chat_group  群组

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| id | INTEGER | 1 | 未显式声明 | — | — |
| name | TEXT | — | 是 | — | — |
| owner_username | TEXT | — | 是 | — | user.username |
| created_at | INTEGER | — | 是 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：无额外唯一索引。
外键 (owner_username) → user(username)；ON UPDATE CASCADE；ON DELETE RESTRICT。

建表约束原文：

```sql
CREATE TABLE chat_group (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    owner_username TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    FOREIGN KEY (owner_username) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CHECK (length(trim(name)) > 0)
);
```

## group_member  群成员

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| group_id | INTEGER | 1 | 是 | — | chat_group.id |
| username | TEXT | 2 | 是 | — | user.username |
| role | TEXT | — | 是 | — | — |
| joined_at | INTEGER | — | 是 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：(group_id, username)。
外键 (username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (group_id) → chat_group(id)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE group_member (
    group_id INTEGER NOT NULL,
    username TEXT NOT NULL,
    role TEXT NOT NULL,
    joined_at INTEGER NOT NULL,
    PRIMARY KEY (group_id, username),
    FOREIGN KEY (group_id) REFERENCES chat_group(id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    FOREIGN KEY (username) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER'))
);
```

## message  会话消息

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| message_id | TEXT | 1 | 未显式声明 | — | — |
| sender | TEXT | — | 是 | — | user.username |
| receiver | TEXT | — | 未显式声明 | — | user.username |
| group_id | INTEGER | — | 未显式声明 | — | chat_group.id |
| type | TEXT | — | 是 | — | — |
| content | TEXT | — | 是 | — | — |
| sent_at | INTEGER | — | 是 | — | — |
| delivered | INTEGER | — | 是 | 0 | — |

主键以字段表为准；PRAGMA 所列唯一索引：(message_id)。
外键 (group_id) → chat_group(id)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (receiver) → user(username)；ON UPDATE CASCADE；ON DELETE RESTRICT。
外键 (sender) → user(username)；ON UPDATE CASCADE；ON DELETE RESTRICT。

建表约束原文：

```sql
CREATE TABLE message (
    message_id TEXT PRIMARY KEY,
    sender TEXT NOT NULL,
    receiver TEXT,
    group_id INTEGER,
    type TEXT NOT NULL,
    content TEXT NOT NULL,
    sent_at INTEGER NOT NULL,
    delivered INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY (sender) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    FOREIGN KEY (receiver) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    FOREIGN KEY (group_id) REFERENCES chat_group(id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK ((receiver IS NOT NULL AND group_id IS NULL)
        OR (receiver IS NULL AND group_id IS NOT NULL)),
    CHECK (length(trim(message_id)) > 0),
    CHECK (length(trim(type)) > 0),
    CHECK (delivered IN (0, 1))
);
```

## file_record  原实时文件传输记录

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| transfer_id | TEXT | 1 | 未显式声明 | — | — |
| message_id | TEXT | — | 是 | — | message.message_id |
| file_name | TEXT | — | 是 | — | — |
| file_size | INTEGER | — | 是 | — | — |
| file_hash | TEXT | — | 是 | — | — |
| storage_path | TEXT | — | 是 | — | — |
| status | TEXT | — | 是 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：(message_id)；(transfer_id)。
外键 (message_id) → message(message_id)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE file_record (
    transfer_id TEXT PRIMARY KEY,
    message_id TEXT NOT NULL UNIQUE,
    file_name TEXT NOT NULL,
    file_size INTEGER NOT NULL,
    file_hash TEXT NOT NULL,
    storage_path TEXT NOT NULL,
    status TEXT NOT NULL,
    FOREIGN KEY (message_id) REFERENCES message(message_id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK (length(trim(transfer_id)) > 0),
    CHECK (length(trim(file_name)) > 0),
    CHECK (file_size >= 0),
    CHECK (length(file_hash) = 64),
    CHECK (file_hash = lower(file_hash)),
    CHECK (file_hash NOT GLOB '*[^0-9a-f]*'),
    CHECK (length(trim(storage_path)) > 0),
    CHECK (length(trim(status)) > 0)
);
```

## message_delivery  逐人接收确认

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| sequence | INTEGER | 1 | 未显式声明 | — | — |
| message_id | TEXT | — | 是 | — | message.message_id |
| recipient_username | TEXT | — | 是 | — | user.username |
| state | TEXT | — | 是 | 'PENDING' | — |
| acknowledged_at | INTEGER | — | 未显式声明 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：(message_id, recipient_username)。
外键 (recipient_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (message_id) → message(message_id)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE message_delivery (
    sequence INTEGER PRIMARY KEY AUTOINCREMENT CHECK (sequence > 0),
    message_id TEXT NOT NULL,
    recipient_username TEXT NOT NULL,
    state TEXT NOT NULL DEFAULT 'PENDING',
    acknowledged_at INTEGER,
    UNIQUE (message_id, recipient_username),
    FOREIGN KEY (message_id) REFERENCES message(message_id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    FOREIGN KEY (recipient_username) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK (state IN ('PENDING', 'ACKNOWLEDGED')),
    CHECK ((state = 'PENDING' AND acknowledged_at IS NULL)
        OR (state = 'ACKNOWLEDGED' AND acknowledged_at IS NOT NULL AND acknowledged_at >= 0))
);
```

## private_contact  私聊联系人与阅读位置

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| owner_username | TEXT | 1 | 是 | — | user.username |
| peer_username | TEXT | 2 | 是 | — | user.username |
| read_sequence | INTEGER | — | 是 | 0 | — |

主键以字段表为准；PRAGMA 所列唯一索引：(owner_username, peer_username)。
外键 (peer_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (owner_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE private_contact (
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    peer_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    read_sequence INTEGER NOT NULL DEFAULT 0 CHECK (read_sequence >= 0),
    PRIMARY KEY (owner_username, peer_username),
    CHECK (owner_username <> peer_username)
);
```

## contact_note  个人备注

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| owner_username | TEXT | 1 | 是 | — | user.username |
| peer_username | TEXT | 2 | 是 | — | user.username |
| remark | TEXT | — | 是 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：(owner_username, peer_username)。
外键 (peer_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (owner_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE contact_note (
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    peer_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    remark TEXT NOT NULL CHECK (length(trim(remark)) BETWEEN 1 AND 40),
    PRIMARY KEY (owner_username,peer_username),
    CHECK (owner_username<>peer_username)
);
```

## friendship  好友关系

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| owner_username | TEXT | 1 | 是 | — | user.username |
| peer_username | TEXT | 2 | 是 | — | user.username |

主键以字段表为准；PRAGMA 所列唯一索引：(owner_username, peer_username)。
外键 (peer_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (owner_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE friendship (
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    peer_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    PRIMARY KEY (owner_username,peer_username),
    CHECK (owner_username<>peer_username)
);
```

## friend_request  好友申请

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| request_id | TEXT | 1 | 未显式声明 | — | — |
| sender | TEXT | — | 是 | — | user.username |
| receiver | TEXT | — | 是 | — | user.username |
| state | TEXT | — | 是 | — | — |
| created_at | INTEGER | — | 是 | — | — |

主键以字段表为准；PRAGMA 所列唯一索引：(sender, receiver)；(request_id)。
外键 (receiver) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (sender) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE friend_request (
    request_id TEXT PRIMARY KEY,
    sender TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    receiver TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    state TEXT NOT NULL CHECK (state IN ('PENDING','ACCEPTED','REJECTED')),
    created_at INTEGER NOT NULL,
    UNIQUE (sender,receiver),
    CHECK (sender<>receiver)
);
```

## group_read_state  群阅读位置

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| group_id | INTEGER | 1 | 是 | — | group_member.group_id |
| username | TEXT | 2 | 是 | — | group_member.username |
| read_sequence | INTEGER | — | 是 | 0 | — |

主键以字段表为准；PRAGMA 所列唯一索引：(group_id, username)。
外键 (group_id, username) → group_member(group_id, username)；ON UPDATE CASCADE；ON DELETE CASCADE。

建表约束原文：

```sql
CREATE TABLE group_read_state (
    group_id INTEGER NOT NULL,
    username TEXT NOT NULL,
    read_sequence INTEGER NOT NULL DEFAULT 0 CHECK (read_sequence >= 0),
    PRIMARY KEY (group_id, username),
    FOREIGN KEY (group_id,username) REFERENCES group_member(group_id,username)
        ON UPDATE CASCADE ON DELETE CASCADE
);
```

## attachment  服务器附件元数据

| 字段 | 类型 | 主键顺序 | 显式 NOT NULL | 默认值 | 外键目标 |
| --- | --- | --- | --- | --- | --- |
| attachment_id | TEXT | 1 | 未显式声明 | — | — |
| owner_username | TEXT | — | 是 | — | user.username |
| peer_username | TEXT | — | 未显式声明 | — | user.username |
| group_id | INTEGER | — | 未显式声明 | — | chat_group.id |
| file_name | TEXT | — | 是 | — | — |
| file_size | INTEGER | — | 是 | — | — |
| file_hash | TEXT | — | 是 | — | — |
| state | TEXT | — | 是 | — | — |
| message_id | TEXT | — | 未显式声明 | — | message.message_id |

主键以字段表为准；PRAGMA 所列唯一索引：(message_id)；(attachment_id)。
外键 (message_id) → message(message_id)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (group_id) → chat_group(id)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (peer_username) → user(username)；ON UPDATE CASCADE；ON DELETE CASCADE。
外键 (owner_username) → user(username)；ON UPDATE CASCADE；ON DELETE RESTRICT。

建表约束原文：

```sql
CREATE TABLE attachment (
    attachment_id TEXT PRIMARY KEY,
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE RESTRICT,
    peer_username TEXT REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    group_id INTEGER REFERENCES chat_group(id) ON UPDATE CASCADE ON DELETE CASCADE,
    file_name TEXT NOT NULL,
    file_size INTEGER NOT NULL CHECK (file_size >= 0 AND file_size <= 10485760),
    file_hash TEXT NOT NULL CHECK (length(file_hash)=64),
    state TEXT NOT NULL CHECK (state IN ('STAGING','READY')),
    message_id TEXT UNIQUE REFERENCES message(message_id) ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK ((peer_username IS NOT NULL AND group_id IS NULL AND peer_username<>owner_username)
        OR (peer_username IS NULL AND group_id IS NOT NULL)),
    CHECK ((state='STAGING' AND message_id IS NULL) OR (state='READY' AND message_id IS NOT NULL))
);
```

## 显式索引

| 索引 | 建立语句 |
| --- | --- |
| idx_delivery_pending | `CREATE INDEX idx_delivery_pending ON message_delivery(recipient_username, state, sequence)` |
| idx_friend_request_receiver | `CREATE INDEX idx_friend_request_receiver ON friend_request(receiver,state)` |
| idx_group_member_username | `CREATE INDEX idx_group_member_username ON group_member(username, group_id)` |
| idx_message_group_history | `CREATE INDEX idx_message_group_history ON message(group_id, sent_at DESC)` |
| idx_message_private_history | `CREATE INDEX idx_message_private_history ON message(sender, receiver, sent_at DESC)` |
| idx_message_unread | `CREATE INDEX idx_message_unread ON message(receiver, delivered, sent_at) WHERE receiver IS NOT NULL AND delivered = 0` |
