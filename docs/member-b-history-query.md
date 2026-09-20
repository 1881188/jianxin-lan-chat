# 成员 B：历史消息分页业务交接

> 后续状态：A/B 正式服务端已整合，见 [历史服务端接入](history-server-integration.md)。下文保留原交接时状态。

分支：`feat/history-service`

## 已完成

- 保留原有 `MessageRepository.findPrivateHistory(..., limit)` 与
  `findGroupHistory(..., limit)`，避免影响已有调用。
- 新增带 `beforeTimestamp + beforeMessageId` 复合游标的重载；查询条件严格为
  `(sent_at, message_id) < cursor`，同一毫秒内多条消息不会重复或遗漏。
- JDBC 与内存仓储均返回按 `sent_at, message_id` 从旧到新的结果。
- 新增 `HistoryService` 和 `HistoryPage`：页大小限制为 1～100，内部多取 1 条判断
  `hasMore`，下一页游标取当前页最早一条消息的位置。
- 私聊范围固定为“当前认证账号 + 对方账号”；对方不存在时返回空页。
- 群聊查询前通过 `GroupService` 验证当前成员资格；群不存在或非成员统一抛出
  `GroupPermissionException`，供服务端映射为 `GROUP_PERMISSION_DENIED`。

## A 对接方式

A 负责的 `HISTORY_REQUEST` 处理器不要直接执行 SQL。完成身份认证后调用：

```java
historyService.privateHistory(
        sessionUsername, peerUsername, limit, beforeTimestamp, beforeMessageId);

historyService.groupHistory(
        sessionUsername, groupId, limit, beforeTimestamp, beforeMessageId);
```

`HistoryPage.messages()` 已按显示顺序排列；只有 `hasMore == true` 时，两个
`nextBefore...` 字段才有值。游标只用于排序，不可替代会话身份或群成员权限校验。

## C 对接约定

C 后续通过 A 定义的 Socket DTO 请求历史消息，不直接访问 SQLite。首次请求不传游标；
继续加载更早消息时，原样回传上次响应里的两个 `nextBefore...` 字段。

## 暂未包含

- `HISTORY_REQUEST / HISTORY_RESULT` 协议类型、DTO、路由和 Socket 写回（A 负责）。
- 历史消息界面、滚动加载和客户端去重（C 负责）。
