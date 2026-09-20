# A 历史查询公共协议交付

> 后续状态：A/B 正式服务端已整合，见 [历史服务端接入](history-server-integration.md)。下文保留原交接时状态。

分支 codex/history-protocol，基于群聊整合版。新增 DTO、两端过滤校验、路由类型映射及服务端关联错误；尚未实现数据库历史处理器或客户端历史窗口。

## 精确调用形式

```java
// 第一页私聊：请求中的 sender 不是授权身份，服务端必须从会话取查询人。
var request = new HistoryRequestMessage("alice_test", MessageType.PRIVATE_CHAT,
        "bob_test", 0, 30, null);
// 第一页群聊：peerUsername 必须为 null。
var groupRequest = new HistoryRequestMessage("alice_test", MessageType.GROUP_CHAT,
        null, 1, 30, null);
// 下一页使用响应 getNextCursor()；仅 hasMore() 为 true 时继续。
var older = new HistoryRequestMessage("alice_test", MessageType.GROUP_CHAT,
        null, 1, 30, response.getNextCursor());
```

HistoryRequestMessage 的 getter：getConversationType/getPeerUsername/getGroupId/getLimit/getBefore。请求 ID 使用继承的 getMessageId()。DEFAULT_LIMIT=30，MAX_LIMIT=100；范围外构造失败，不自动截断。目标类型沿用 PRIVATE_CHAT/GROUP_CHAT 枚举，无新增字符串 PRIVATE/GROUP。

HistoryCursor 是可序列化 record：(long timestamp, String messageId)，字段通过 timestamp()/messageId() 读取。null 表示第一页；非 null 表示严格早于复合键 (sent_at,message_id)。时间戳相同按 messageId 字符串升序，数据库 UUID 文本必须沿用原值。游标只是排序位置，不能代替权限检查。

HistoryEntry 是独立可序列化 record：

```java
new HistoryEntry(messageId, type, sender, receiver, groupId, content, timestamp);
```

仅允许文本私聊/群聊。私聊 receiver 非空且 groupId=0；群聊 receiver=null 且 groupId>0。正文非空白、最多 4000 Java 字符。无 delivered 字段，不把历史记录当作实时投递回执。B 的持久化 MessageRecord.groupId 为 null 的私聊，在 A 转换时使用 0。

```java
new HistoryResultMessage(request.getMessageId(), request.getConversationType(),
        request.getPeerUsername(), request.getGroupId(), ErrorCode.OK, "ok",
        entries, hasMore, nextCursor);
```

响应 getter：getRequestId/getConversationType/getPeerUsername/getGroupId/isSuccess/getCode/getMessage/getEntries/hasMore/getNextCursor。entries 最多 100 条、按复合键严格升序、同页不得重复；hasMore=true 时 nextCursor 必须是本页第一条（最早记录）的 cursor()。末页 hasMore=false 且 nextCursor=null；成功空页允许。

失败仍用 HISTORY_RESULT，原请求 ID 与目标不变；code 非 OK，entries=List.of()，hasMore=false，nextCursor=null。列表有防御性复制及只读视图。构造校验也在反序列化后执行。

## B 的接入要求

保留原查询兼容接口，补齐带游标的分页查询及业务授权。查询人只由 A 的登录会话传入；私聊只读该用户与 peer 的双向文本消息；群聊先验证当前成员资格。limit+1 获取下一页标志只做一层，返回业务页结果，由 A 转 DTO。不能把全部数据库实体直接传给客户端。相同时间戳、空页、分页重漏、非成员以及越权必须有测试。

## C 的接入要求

ChatClient 的接收白名单和 IncomingMessages 已支持 HISTORY_RESULT，但尚未加收发 API、监听器回调或界面。C 实现这些时需要以 requestId 管理待处理请求；发送方法建议先创建请求并返回其 ID，防止回调先于调用方登记。所有事件沿用 EDT。不要将历史项投递到 onPrivateMessage/onGroupMessage；使用独立历史回调。取消窗口、退出、连接中断时清理待处理状态。

本次未修改 C 的公共 ChatGateway/ClientEventListener 方法签名，具体新增方法由 C 提交后共同核对，避免先占位导致实现不匹配。

## 服务端边界及兼容

HISTORY_REQUEST 要求登录；未登录返回关联的 NOT_AUTHENTICATED。业务处理器尚未注册时返回关联的 UNSUPPORTED_MESSAGE。路由/业务边界异常也转换为关联结果；畸形报文在传输校验阶段拒绝，未承诺畸形请求也能获得 requestId 回执。客户端伪造 HISTORY_RESULT 会被拒绝。

协议 envelope 仍为版本 1，以新增类型扩展；没有能力协商。旧版本不认识新枚举/类，不能向旧服务器发送历史请求。A/B/C 开发与验收必须使用本分支或包含该提交的整合版；保留旧版本字段与消息行为不代表新增类型向旧版本兼容。

下一步 A 等 B 分页业务接口接入 HistoryMessageHandler/ServerApplication；C 同步开发历史窗口。本交付不宣称界面已能查询历史。

## 验证结果

2026-09-20：JDK 17 / clean verify 共 124 项通过，0 失败、0 错误。新增 5 项历史协议测试及 2 个序列化样例，覆盖真实 Socket 请求、两端白名单、请求关联错误、响应方向限制、分页排序与非法字段。尚无历史业务或界面人工验收。
