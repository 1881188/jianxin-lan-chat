# 成员 B：阶段一业务与持久化约定

本约定用于成员 A 将 `UserService`、`MessageService` 接入正式服务端，并回答 PR #6
中需要成员 B 确认的业务错误、数据库初始化和私聊保存时机。客户端仍不得访问 JDBC。

## 服务端启动时初始化

在 `ChatServer.start()` 之前执行一次：

```java
var database = new DatabaseManager();
new SchemaInitializer(database).initialize();
var userService = new UserService(new JdbcUserRepository(database), new PasswordHasher());
var messageService = new MessageService(new JdbcMessageRepository(database));
```

默认数据库为项目相对路径 `data/chat.db`，结构来自 `sql/init.sql`。初始化可重复执行；
数据库文件不提交 Git，Navicat 只用于查看同一个文件。

## 阶段一错误码

| 场景 | 响应类型 | 错误码 |
| --- | --- | --- |
| 注册成功 | `REGISTER_RESULT` | `OK` |
| 用户名已存在 | `REGISTER_RESULT` | `DUPLICATE_USERNAME` |
| 登录成功 | `LOGIN_RESULT` | `OK` |
| 用户名或密码错误 | `LOGIN_RESULT` | `AUTHENTICATION_FAILED` |
| 同一用户已在线 | `LOGIN_RESULT` | `DUPLICATE_LOGIN` |
| 字段为空、消息为空或超过协议限制 | `ERROR` | `INVALID_REQUEST` |
| 未登录发送私聊 | `ERROR` | `NOT_AUTHENTICATED` |
| 收件人不在线 | `ERROR` | `USER_OFFLINE` |
| SQLite/JDBC 操作失败 | `ERROR` | `DATABASE_ERROR` |
| 未分类的服务端异常 | `ERROR` | `INTERNAL_ERROR` |

客户端提示不得包含 SQL、密码、哈希、盐或底层异常文本。`AuthenticationException`、
`DuplicateUsernameException` 和 `DatabaseOperationException` 应由 A 的处理器按上表转换，
不能落入 `ChatServer` 的通用 `INTERNAL_ERROR` 分支。

## 私聊保存与送达顺序

1. 从 `ClientSession.username()` 取得已认证身份，用 `incoming.withSender(username)` 覆盖客户端 sender。
2. 先通过 `SessionManager.find(receiver)` 检查收件人在线；不在线则返回 `USER_OFFLINE`，不写数据库。
3. 调用 `messageService.savePrivate(message)` 首次入库。业务层始终保存为 `delivered = 0`，不信任客户端提交的状态。
4. 向收件人的 `ClientSession` 写出消息。
5. 写出成功后调用 `messageService.markDelivered(List.of(message.getMessageId()))`，更新为 `delivered = 1`。
6. 写出失败时保持 `delivered = 0` 并按离线/网络失败处理。本阶段不承诺离线自动投递或已读回执。

这里的“送达”仅表示服务端成功写入收件人连接，不表示对方已经阅读。发送方客户端的
`onPrivateMessageSent` 仍只表示本地 Socket 写出完成。
