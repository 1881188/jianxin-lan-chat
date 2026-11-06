# 公共消息协议 v1

依据三人接口总表及成员 A/B/C 交接说明建立。所有模块引用 `com.team.chat.common`；禁止复制同名协议类。
本次是空仓库的初始契约草案，须在团队交接时确认后作为公共基线。

本页保留初始协议记录。2026-11-06 新增 CONTACT_REQUEST / CONTACT_RESULT 用于认证后的真实昵称与本人私聊恢复；随后增加联系人保留、分页及独立阅读位置，当前字段和身份约束见 [联系人和未读状态](contact-read-state.md)。沿用版本 1，服务器、客户端须同步更新；不代表新旧二进制可混用。

同日 GROUP_REQUEST 增加 MARK_READ、readThroughSequence；GroupSummary 增加本人群投递位置 latestSequence/readSequence，详见 [群未读](group-unread-and-file-layout.md)。这不是全群送达或发送方已读回执。

随后新增 ATTACHMENT_REQUEST/RESULT，支持服务器保存的私聊/群聊附件 BEGIN/WRITE/COMMIT/READ/CANCEL；普通会话消息仅保存经过服务器验证后发布的附件引用。字段、权限和事务见 [服务器附件](stored-attachments.md)，三端须同步更新。

## 已按交接材料实现

- `ChatMessage` 实现 `Serializable`；基类和消息子类显式声明 `serialVersionUID = 1L`。
- 只读字段：`messageId`、`type`、`sender`、`timestamp`、`protocolVersion`，使用 `getXxx()` 访问。
- 普通构造器生成 UUID 和当前毫秒时间，协议版本为 1。对象流传输保持原始 ID 和时间。
- `UserSummary` 是 Serializable record，提供 record 访问器和 `getXxx()`，字段为 username、nickname、status。
- `SystemMessage` 仅承载 HEARTBEAT / LOGOUT。ERROR 与注册、登录结果使用 `ResultMessage`。
- 消息对象只负责数据格式，不执行数据库、网络收发或 UI 操作。

| 消息类 | 额外字段与类型 |
| --- | --- |
| RegisterMessage | String username, password, nickname |
| LoginMessage | String username, password |
| ResultMessage | boolean success, ErrorCode code, String message |
| OnlineUsersMessage | List&lt;UserSummary&gt; users |
| PrivateMessage | String receiver, content, deliveryStatus |
| GroupMessage | long groupId, String content |
| FileMessage | String receiver, transferId, fileName, fileHash; long fileSize; int chunkIndex; byte[] data |

## 本次明确的初始设计选择

交接材料未给出全部构造器和枚举值，以下内容为本次草案选择，交接时请 B/C 一并审查：

- 结果码：OK、INVALID_REQUEST、PROTOCOL_VERSION_MISMATCH、UNSUPPORTED_MESSAGE、AUTHENTICATION_FAILED、DUPLICATE_USERNAME、DUPLICATE_LOGIN、NOT_AUTHENTICATED、USER_OFFLINE、GROUP_PERMISSION_DENIED、FILE_TRANSFER_FAILED、DATABASE_ERROR、INTERNAL_ERROR。
- `success=true` 对应 OK，失败对应非 OK；ERROR 不得成功。服务端控制消息 sender 使用 `SERVER`。该标记不能用于用户身份或权限判定。
- 私聊状态使用字符串 PENDING / DELIVERED / FAILED，构造时默认 PENDING；不表示已经实现回执或离线投递。
- UserSummary.status 使用 String，建议 ONLINE / BUSY / OFFLINE；状态切换逻辑后续实现。
- FileMessage 对所有文件状态采用统一构造器，非数据包使用空 byte 数组；允许空文件摘要作为尚未提供的占位，正式文件请求必须在阶段 4 校验为小写 SHA-256。
- FileMessage 的 chunkIndex 从 0 开始；所有分片最多 32768 字节，输入输出数组均防御性复制。
- 在线列表复制输入并返回不可修改视图。

## 构造与读取

```java
var register = new RegisterMessage("alice_test", "temporary-test-password", "Alice");
var login = new LoginMessage("alice_test", "temporary-test-password");
var privateMessage = new PrivateMessage("alice_test", "bob_test", "M1 hello from alice");
var result = new ResultMessage(MessageType.LOGIN_RESULT, true, ErrorCode.OK, "登录成功");
var online = new OnlineUsersMessage(List.of(new UserSummary("alice_test", "Alice", "ONLINE")));
var heartbeat = new SystemMessage(MessageType.HEARTBEAT, "alice_test");
```

上述类导入自 common.model / common.protocol，List 来自 java.util。密码只存在注册/登录请求中，禁止记录日志或把整个请求打印出来。

PrivateMessage 提供保留原始 ID 和时间的完整构造器，便于 B 从存储重建消息；`withSender(authenticatedUsername)` 返回副本并保留消息 ID、时间和内容。后续 A 的处理器必须从已认证 ClientSession 获取用户名再校验或覆盖 sender。

## 后续网络实现必须遵守

1. TCP 两端先创建 ObjectOutputStream 并 flush，再创建 ObjectInputStream，防止双方等待流头。
2. ClientSession 负责发送锁、flush 和对象流 reset；读取时设置反序列化过滤器、大小限制并重新校验字段。普通 Serializable 对象反序列化不会执行构造器，不能仅依赖本阶段 DTO 构造校验。
3. 版本不匹配返回 ERROR 并断开；未登录请求与消息类/type 不匹配由路由层拒绝。
4. 不信任客户端 sender；以会话身份为准。客户端不得访问 JDBC。
5. UDP 请求为 UTF-8 `CHAT_DISCOVER_V1`；TCP/UDP 阶段新增响应 `CHAT_SERVER_V1|服务器IP|TCP端口`，对应常量 DISCOVERY_RESPONSE_PREFIX。字段以 `|` 分隔、无换行；由接收方解析并校验端口。见 server-network.md，需 C 对接审查。
6. 群组管理协议阶段 3 再增加；文件状态机阶段 4 完善；心跳超时规则阶段 5 完善。

## 验证边界

测试覆盖全部 15 种消息类型的 Java 序列化往返、中文内容、DTO 列表、文件字节、消息 ID 保留与非法类型构造。
这些是内存协议测试，不是多客户端联调、网络反序列化安全测试或 SQLite 持久化测试。

## 2026-10-10 心跳规则补充

阶段 5 超时规则已接入 codex/heartbeat-integration：真实客户端连接后每 15 秒发送原 HEARTBEAT/SystemMessage，服务器每 5 秒检查并关闭 60 秒无有效请求的连接；客户端 60 秒无有效响应时在下一次心跳检查中关闭连接。收到普通有效消息也刷新活动时间，计时使用单调时钟。没有新增 DTO 字段或修改序列化版本。恢复网络仍需手动连接/登录，不能称为自动重连。完整规则及兼容边界见 [心跳整合说明](heartbeat-integration.md)。

## 2026-11-06 好友与历史筛选扩展

新增 FRIEND_REQUEST/FRIEND_RESULT、CONTACT_REQUEST 操作字段、个性化 UserSummary、群最近消息摘要及 HistoryFilter/anchorMessageId。当前字段与权限见 [好友和历史入口整合](friends-and-conversation-navigation.md)。本文件前面的 15 类消息是初始阶段记录；本轮 DTO 需所有端统一更新和重启，不与旧输出混用。

## 2026-11-06 历史日期统计

新增 HISTORY_DAYS_REQUEST/HISTORY_DAYS_RESULT，按会话、月份、客户端时区和当前类型/关键词返回逐日条数；错误不带统计数据，群权限与查询共用读事务。字段、界面、在途请求/取消与版本统一要求见 [历史日历说明](history-calendar-and-buttons.md)。

## 2026-11-06 恢复认证

新增 SESSION_TOKEN、RESUME_REQUEST、RESUME_RESULT，服务端签发短期随机令牌，内存摘要校验/撤销，并限制为其旧会话接管。客户端不保留密码，恢复结果按 ID/账号关联；主动退出、失效与服务端生命周期边界见 [自动重连契约](automatic-reconnect.md)。需所有端统一更新，原登录/消息 DTO 不复制定义。
