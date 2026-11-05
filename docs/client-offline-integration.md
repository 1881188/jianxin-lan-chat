# 离线投递：C 客户端审查与 A/C 协议整合

日期：2026-11-05。统一开发分支：`codex/extended-features`。

本页记录 888c595 的 C 整合阶段。后续 B 的 9c9beee 已收到并正式接线，当前状态见 [三端正式离线整合](offline-delivery-integration.md)；下文“B 未收到”仅为当时状态。

## 来源与当前边界

C 分支 `feat/client-offline-delivery` 的 `5830064` 直接基于 A `e22b6cf`，已快进整合到统一开发分支；C 原分支、main/develop 未修改。C 交接报告称完整回归 364 项通过，最后界面调整后 27 项定向通过；这些是 C 的报告，本轮 A 验证另记。

已审查 DeliveryRequests 的请求/账号/游标校验，DeliveryReceiver 的模型接纳、ACK 批次、等待本页确认后继续、固定水位、错误退避、溢出与关闭清理，DeliveryInbox 的会话身份去重及群窗口权限入口。新客户端未访问数据库或复制公共协议。

B 的实际 DeliveryStore / SQLite 迁移尚未收到。本轮不注册正式离线路由、不替换 ServerApplication 的旧发送处理器，也不修改用户实际 chat.db。新客户端连接目前正式入口时明确提示离线未接入，现有在线聊天仍使用原路径。

## A 修正的兼容问题

旧正式 PrivateMessageHandler 在 Socket 写出并保存标记后发原 `PrivateMessage/DELIVERED`，这不能证明接收应用已确认。C 新界面原先无条件将该值标为“接收端已确认”，在分阶段升级时会夸大状态。

A 新增 DeliveryReceiptState，仅在本次网关会话观察到 DELIVERY_PUSH、成功 DELIVERY_SYNC_RESULT 或成功 DELIVERY_ACK_RESULT 后启用新确认含义。未启用时沿用“服务端标记已送达 · 不代表已读”；得到新协议证据后才显示“接收端已确认 · 不代表已读”。PENDING 保持“请求已写出”与“服务器已保存”的区别，演示仍明确为演示。释放网关会话时重置该状态。

这项修复只发生在 A 的整合分支，C 无需为同一问题重新提交；后续正式三端接线后继续沿用新确认语义。它不是协议协商或旧版互通承诺，三人仍需统一使用同一正式整合版本。

## 增量验证

- A 定向运行 C 的接收协调、请求关联、真实 Socket、接纳模型、历史回调和新增状态兼容测试：21 项通过，0 失败/错误/跳过。
- 完整 JDK 17 / Maven verify：369 项通过，0 失败、0 错误、0 跳过，JAR 构建成功。比 C 分支 364 项增加 3 项状态兼容测试及下述 2 项 A/C 整合测试。
- PreparedDeliveryIntegrationTest 使用真实随机端口 Socket、A 的 QueuedChatHandler / DeliveryRequestHandler、C 的 ChatClient / DeliveryReceiver / DeliveryInbox，不打开 Swing 窗口。
- 70 条混合私聊/群聊经过三页补发，额外推送与分页重叠的同一条消息，模型只追加 70 次；所有项在模型接纳后才确认，固定水位游标按 0、30、60 推进。
- 实时私聊通过 A 准备的处理器后先向发送方回显 PENDING，接收模型接纳并确认后同 UUID 更新为 DELIVERED；再次推送同一接收行不追加气泡，重复确认仍更新同一身份。

上述整合测试的存储、登录和群列表为测试夹具；测试证明 A/C 协议与模型配合，不证明 B 的真实 SQLite 事务、重启保留或多机界面已经验收。完整构建结果见 [开发记录](extended-features-status.md)。

## 下一步

B 继续按 [阶段二精确契约](offline-delivery-contract.md) 交付 JDBC 四方法、增量建表和退群/解散清理；无需因本次 C 整合重定义接口。A 收到 B 分支后审查事务并替换正式入口，再安排私聊/群聊离线补收、分页与重启保留的最短增量验收。C 保持可配合修复界面；本轮不要求用户重复文件或动态群管理全套测试。
