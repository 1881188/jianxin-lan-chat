# 历史消息查询：三人接口草案

> 公共协议已落实，精确类型与方法以 [历史协议交付](history-protocol.md) 为准；以下保留范围和分工讨论。

状态：代码盘点后的实现建议，尚未新增公共协议或得到 B/C 接口确认。基线为 codex/group-chat-integration。群聊核心人工验证结果见 group-chat-integration.md。

## 现有代码

MessageRepository / JdbcMessageRepository 已有 findPrivateHistory(userA,userB,limit)、findGroupHistory(groupId,limit)：取最近 limit 条，再按 sent_at、message_id 升序返回。MemoryMessageRepository 有对应实现。当前无游标，不能加载任意更早一页；MessageService 尚无历史查询业务入口。MessageType 无历史请求/响应；客户端尚不从数据库加载历史。

## 第一轮范围

私聊和固定群都提供“查看历史”“加载更早消息”，重启后通过该入口读取数据库。建议 C 先用独立历史窗口，降低实时气泡、草稿和未读状态相互影响；历史窗口不把旧消息当作新消息提示。不在此轮增加离线自动投递、已读回执、群管理或文件传输。

## 建议网络契约（由 A 负责 common）

新增 HISTORY_REQUEST / HISTORY_RESULT，统一更新服务端和客户端的类型映射、反序列化白名单及测试。新功能要求双方使用同一整合版本；不宣称旧客户端能处理新类型，协议版本兼容策略在落地时一并明确。

请求：请求自身 messageId 作为关联 ID；会话类型 PRIVATE/GROUP；PRIVATE 仅填写 peerUsername，GROUP 仅填写正数 groupId；limit 默认 30，允许 1–100；可选 beforeTimestamp + beforeMessageId，必须同时存在或同时不存在。请求中的 sender 不用于授权。

响应：requestId、原会话目标、success、code、message、历史条目列表、hasMore、下一页游标。成功空页是正常结果；错误同样通过 HISTORY_RESULT 携带 requestId，避免并发查询或切换会话时串结果。查询未登录仍拒绝。历史条目使用专门 DTO（ID、类型、发送者、接收者/群号、正文、时间）；不直接序列化持久化实体，不伪装为新收到的 PRIVATE_CHAT/GROUP_CHAT。

本轮文本历史只返回 PRIVATE_CHAT / GROUP_CHAT 类型，避免今后文件记录混入正文。历史查询不修改 delivered、不触发消息发送或广播。

## B：建议提供的分页契约

保留原有查询方法供兼容调用，新增带游标的接口或重载。按 (sent_at,message_id) 严格小于游标查询，取 limit+1 判断是否还有更早记录；页面对外按相同复合键升序。下一页游标使用本页最早记录的键。由一层统一负责 limit+1 与 hasMore，避免仓储/业务重复截断；建议业务层完成。

私聊查询必须包含认证用户名和目标账号，匹配双向记录；群聊查询必须验证认证用户当前属于该群。不信任客户端指定“查询人”。同时间戳依靠 message_id 保证分页稳定。游标是排序位置，不是授权凭据。

提供 HistoryService 或等价业务入口：授权用户、目标、limit、游标 → 页面结果；错误统一为权限/参数/数据库异常。不存在群及非成员对外统一 GROUP_PERMISSION_DENIED。不存在私聊目标的处理建议为成功空页，避免额外暴露账号存在性。

固定群当前没有成员加入时间的历史可见性规则，本轮只支持既定成员；未来动态入群前需另行确定是否可查看入群前历史。

## A：服务端交付

实现请求/响应/历史条目 DTO、过滤器与路由，加入关联 ID 的错误响应；从会话取得查询人，调用 B 业务接口并限制单页大小；数据库错误脱敏。正式 ServerApplication 接线并测试越权私聊、非成员群查询、空页、同时间戳分页、数据库故障及重启后查询。不能因 GUI 隐藏入口而省略服务端权限。

## C：客户端交付

实现私聊/群聊历史入口、首屏与加载更早、空结果/失败/加载中提示；按 requestId 将结果交给对应会话，忽略过期请求，按 messageId 去重。接收线程不操作 Swing，沿用 EDT 回调。关闭历史窗口或退出后不保留悬挂请求。历史内容不增加实时未读数、不重发旧消息、不把旧记录显示成新送达。

## 协作步骤与验收

B/C 先核对本地是否已有实现并回复字段、方法签名差异。A 先落实公共协议，再由 B/C 并行接入；不要各自复制 DTO。验收包括服务器/客户端重启后查到原消息、超过一页且无重漏、相同时间戳、无记录、非成员与私聊越权拒绝、实时聊天与历史查询同时进行不串会话。单页上限和现有客户端 500 条缓存限制应分别处理，不能宣称可以无限加载。
