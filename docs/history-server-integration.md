# 历史查询正式服务端接入

分支 codex/history-server-integration。合入 B 的 feat/history-service（39c582d），沿用 A 已发布的 HISTORY_REQUEST / HISTORY_RESULT 协议，无 DTO 字段变更。

## 正式入口

ServerApplication 注册 HISTORY_REQUEST → HistoryMessageHandler，注入 B 的 HistoryService、GroupService 及同一数据库的 JDBC 仓储。ServerMain 日志包含 HISTORY_REQUEST。正常启动不创建新账号、不修改现有消息或 delivered。

处理器从 ClientSession.username 获取查询者，忽略请求 sender 对权限的影响。调用 B 的 privateHistory/groupHistory，before==null 时向 B 传两个 null；否则传 before.timestamp()/messageId()。返回的 HistoryPage.messages 转成独立 HistoryEntry，私聊 groupId 从 null 转为 0。

HistoryPage.nextBeforeTimestamp/nextBeforeMessageId 只在 hasMore=true 时封装为 HistoryCursor，C 读取 getNextCursor()；网络端不新增两个平铺字段。成功空页返回 OK、空列表、hasMore=false、null 游标。群不存在与非成员统一映射 GROUP_PERMISSION_DENIED，数据库异常映射脱敏 DATABASE_ERROR；请求关联 ID 保持原请求 messageId。

## 本轮兼容修正

B 的原分页会混入同会话文件元数据。整合中为 JDBC 和内存仓储增加文本类型过滤：私聊只查询 PRIVATE_CHAT，群聊只查询 GROUP_CHAT，过滤发生在分页 LIMIT 前。原有查询方法仍存在且委托分页方法，返回文本历史；文件历史以后应另设明确接口，不通过本协议返回。

群成员授权沿用固定群方案。当前不提供动态加退群与查询的一致性事务快照，也不扩展历史可见时间政策。

## C 下一步

以本分支（已包含 history-protocol）为服务端整合基线；若已有未提交 UI 工作先保存，在自己的分支正常合并，勿覆盖。精确 DTO 构造及 getter 见 history-protocol.md。

C 仍需实现 Socket 请求、HISTORY_RESULT 分发、独立历史回调、请求 ID 匹配及历史窗口。当前客户端虽有反序列化白名单，但没有历史 UI/API，不能宣称端到端可用。不要直接访问 SQLite，也不要将历史条目当新聊天事件。

A 不需要再等待 B 定义接口；下一轮收到 C 的分支/PR 后整合，测试私聊/群聊首屏、加载更早、去重、重启查询、错误和实时聊天并行。

## 验证

ProductionHistoryTest 使用生产 ServerApplication、真实 Socket、客户端响应过滤器和临时 SQLite。覆盖同时间戳跨页无重漏、伪造请求 sender 不改变权限、群成员与不存在群、群历史重启后保留、未登录关联错误、数据库失败脱敏、文件记录在 LIMIT 前排除；内存仓储亦验证文本过滤。未使用正式 data/chat.db，未进行历史查询 Swing 人工验收。

本轮 JDK 17 / clean verify：133 项通过，0 失败、0 错误，包含新增 4 项正式历史查询测试。
