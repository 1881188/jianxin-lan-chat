# B：离线投递持久化交接（阶段二）

日期：2026-11-05。分支：`feat/offline-delivery-persistence`。
基线：A 的 `codex/extended-features` / `e22b6cf`。
实现严格继承 [离线契约](offline-delivery-contract.md)，不修改公共 DTO、DeliveryStore / DeliveryPage 或 A/C 分支。

## 交付接口与接线

生产实现：`new JdbcDeliveryStore(databaseManager)`，直接实现 A 已定义的 `repository.DeliveryStore`，不依赖 server 包，不引入框架或新依赖。

| 接口 | 事务内完成 | 返回 |
| --- | --- | --- |
| savePrivate | 校验合法正文/账号；插入 message 和唯一接收行，delivered=0 | 保留原 UUID、内容、时间、PENDING 状态的 DeliveryItem |
| saveGroup | BEGIN IMMEDIATE；检查发送资格、读当前成员、存消息、为其他成员逐人建行 | sequence 升序、不可修改列表；只有群主时存消息但返回空列表 |
| pending | 同一只读事务先捕获本人最大 sequence 水位，再按授权过滤、排序和 limit+1 读取 | 固定 through 水位、最多 limit 行和 hasMore；不确认、不改 delivered |
| acknowledge | BEGIN IMMEDIATE；仅匹配本人有权限的行，幂等保存确认时间；私聊同事务 delivered=1 | 匹配项 sequence 升序；已确认行可重复返回，嵌套私聊仍为 PENDING |

所有写事务在返回之前提交；异常整体回滚，不做 Socket I/O。非法参数/私聊不存在账号抛 IllegalArgumentException，群权限抛 GroupPermissionException，SQL 故障抛 DatabaseOperationException；上层继续按 A 的脱敏错误映射处理。

A 整合时将这个实例传给现有 QueuedChatHandler 和 DeliveryRequestHandler；替换原私聊/群聊路由，而不是重复注册。该替换由 A 维护。本 B 分支未修改 ServerApplication，正式入口仍是上一阶段行为；不能只下载 B 分支就宣称正式离线补发已启用。

## 表结构及旧库初始化

`sql/init.sql` 在原五表及索引后**追加**以下结构，没有 DROP、重建旧表、清空或数据回填：

| message_delivery 字段 | 定义 |
| --- | --- |
| sequence | INTEGER PRIMARY KEY AUTOINCREMENT，正整数；已提交序号删除后不复用，跨进程重启保持 |
| message_id | NOT NULL，引用 message.message_id，随消息删除级联；与 recipient_username 联合唯一 |
| recipient_username | NOT NULL，引用 user.username，账号更新级联，删除级联 |
| state | PENDING / ACKNOWLEDGED，默认 PENDING |
| acknowledged_at | PENDING 必须 NULL；ACKNOWLEDGED 必须非 NULL 且 ≥0，Unix 毫秒 |

索引：`idx_delivery_pending(recipient_username,state,sequence)`。
关系：一条 message 有零到多条逐人记录；一条记录恰属一个已存在接收人。文件邀请不建行，群发送人不建自己的行，私聊发给自己建一行。

更新时保留原 `data/chat.db`，使用本轮完整源码和最新 init.sql，由既有 SchemaInitializer 重复初始化即可增量建表；旧消息、文件记录、用户、群和成员不变。初始化不根据旧 delivered 猜测补发，不给旧群消息制造不可靠的成员快照。

不要只复制 Java 类而漏掉 init.sql；新退出事务会访问新表。不要用删除数据库来“升级”，不要重置 sqlite_sequence，也不要把 chat.db 提交 Git。沿用项目相对路径；只允许一个活动正式服务端。

## 并发、分页和确认边界

- 写入、确认、退群/解散用同一 SQLite 数据库写锁排序，不使用某个 Service 上的同步块模拟跨连接事务。沿用 5 秒 busy timeout，超时仍可报数据库错误，不能无限等待或自动重发正文。
- 新群消息保存和所有接收行在同一个 BEGIN IMMEDIATE 内提交。没有在线名单参与建行，因此离线成员也有记录；加入前消息不会事后补建给新成员。
- `JdbcGroupRepository.leaveGroup` 在原事务中先删除该人的该群**全部**接收行（含已确认），再删除成员关系。任何一步失败两者都回滚。重新加入不恢复旧行。群主解散沿 message 外键删除投递行，不影响私聊。
- 首页 `(after,through)=(0,0)` 的 MAX 和查询共用读快照。后续保留 through，使用 sequence 而非客户端时间；ACK/退群产生空洞正常。权限过滤在 LIMIT 前；新消息大于该水位，下次从 `(0,0)` 扫描。
- ACK 最多 50 个不重复正序号，不要求输入排序。不存在/外人/已撤销权限的序号静默忽略；返回实际匹配项，重复确认不改原确认时间。已确认行保留供 ACK 重试，直到所属消息删除级联；没有擅自实现压缩/定时清空。
- 仅私聊接收行确认更新新消息 delivered；群 delivered 始终不表示全员确认，文件状态独立。原 MessageRepository.markDelivered 保留给旧路径/测试，正式启用离线后 A 不能再以 Socket 写出调用它确认新队列消息。
- 返回给同一人的实时/补发 sequence 和原消息 ID 不变；数据库重建 wire 私聊时固定 PENDING，供 A 正确生成确认结果，不能用嵌套 DELIVERED 冒充正文投递。
- 读出后发生退群或解散的在途数据无法撤回；C 按契约过滤已撤销会话。至少一次投递，不声称网络严格一次或进程重启后无持久客户端模型也永不重复。

## 验证与范围

新增三个测试类共 30 项：

- JdbcDeliveryStoreTest（21）：正文/表情原样、私聊自发、群快照/单人群、非法账号和字段、消息/逐人行回滚、重复 UUID、超过 50 行及同时间戳的固定水位分页、边 ACK 边翻页、新消息不混入旧页、越权/重复 ACK、ACK 与 delivered 联合回滚、退群再加入、解散、序号不复用、重开库、旧五表增量升级无补发、约束和只读检查 SQL。
- JdbcDeliveryConcurrencyTest（6）：多个仓储实例竞争同 UUID、重复 ACK、群发送与接收者退出/发送者退出/解散、ACK 与退出；各成员变化场景重复 10 轮，只允许合法事务顺序，无孤立消息/投递行或外键异常。
- JdbcDeliveryHandlersIntegrationTest（3）：测试专用真实 A 登录/发送/同步/ACK/群管理处理器 + B SQLite + Socket，验证离线私聊登录后补发、稳定 ID/序号与 ACK 后发送方状态，在线/离线群成员独立序号，伪造 sender 无法确认别人记录。**不是正式 ServerApplication 已接线，也不是 C 完整网关/界面验收。**

SchemaInitializerTest 同步核对六表；原业务/群管理测试继续保留。2026-11-05 在 Windows、JDK 17 / Maven 3.9.9 下执行最终 `verify`：381 项通过（351 项基线 + 30 项新增），0 失败、0 错误、0 跳过，JAR 构建成功。git diff --check 通过。不访问实际 chat.db、不启动实际 5050/5051、不执行 clean、不删除用户文件。

## Navicat 只读展示

先在 A 电脑确认 ServerMain 打印的实际路径，再打开同一个文件。以下查询仅在新 init.sql 已初始化后执行；只看新发送的测试消息，不把历史旧消息缺少队列当成错误。

```sql
SELECT d.sequence, d.message_id, m.sender, d.recipient_username,
       m.type, m.group_id, d.state, d.acknowledged_at, m.delivered
FROM message_delivery d JOIN message m ON m.message_id=d.message_id
ORDER BY d.sequence DESC LIMIT 50;
```

`sql/check-consistency.sql` 已追加投递目标、已撤销群权限残留行和确认/私聊标记一致性检查；正常库本脚本覆盖的检查应返回 0 行，不代表所有业务/界面验收都通过。不要用 UPDATE/DELETE 手动代替程序确认或退出清理。

## 给 A、C 的下一步

- A：审查本类、追加 SQL 与退群清理，同一数据库先初始化，接入两个已准备处理器；正式替换旧 live-only 路径。收到 C 分支后再统一整合，不把测试装配当正式入口。
- C：继续原契约，不需新 DTO 或直接读库；模型成功接纳后 ACK，实时与补发共用 UUID 去重，固定水位翻页并有界重扫，区分保存/接收确认/已读。
- 本轮没有 MemoryDeliveryStore 或额外 Service 包装，真实 SQLite 测试已覆盖接口；不提供正式内存替代。自动重连与恢复令牌仍待 A 后续精确契约。三端离线实机验收待 A/C 正式接线后执行，不重复原群按钮和文件全套手工测试。
