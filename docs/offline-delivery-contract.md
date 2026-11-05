# 阶段二：离线投递精确契约与 B/C 开工交接

日期：2026-11-05。统一基线：`codex/extended-features`。动态群管理的多机界面增量验收已通过；本文件定义下一阶段，不表示离线投递已经接入正式服务器。

用户在重新核对课程必做项后，已明确选择继续增加此功能；离线投递属于团队本次约定扩展。A 本轮 JDK 17 / Maven 完整 verify 351 项通过（0 失败/错误/跳过），是协议与处理器准备及既有功能回归结果，不代表 B/C 离线实现或多机补发已经验收。

后续更新：C 的 5830064 已整合，A 补充旧服务器确认文案兼容修复及协议配合测试，完整构建 369 项通过，详见 [A/C 整合](client-offline-integration.md)。B 四方法和公共字段不变，B 可继续基于 e22b6cf 开发；真实 SQLite 离线接线仍待 B 提交后完成。

正式接线后续：B 的 9c9beee 已纳入，A 已在 ServerApplication 中注册这两个处理器，替换旧在线发送路径；C 接收确认也已整合。下文“未注册”的段落描述初始协议交付时状态，不表示当前入口仍未启用。当前装配与实际验证边界见 [正式接线记录](offline-delivery-integration.md)。本契约的字段、四方法、事务和客户端确认规则不变。

## 当前交付和阶段开关

A 已提供 common 中五种消息、`DeliveryItem`、`repository.DeliveryStore` / `DeliveryPage`、服务端 `DeliveryRequestHandler` / `QueuedChatHandler`、双端对象流校验和路由类型映射。两处理器只通过存储接口调用 B，没有 SQL 实现；`ServerApplication` 尚未注册它们，现有私聊/群聊处理器仍是上一阶段行为。认证后尝试新请求会收到关联的 `UNSUPPORTED_MESSAGE`；不会假装补发成功。

B 实现本文持久化契约，C 实现本文网关和接收流程，分别在自己的分支提交；A 审查后替换正式私聊/群聊发送路径并注册处理器，统一版本再验收。不要独立复制 common DTO，也不要各自修改队友分支。已有文件/历史/心跳功能及原固定测试群保留。

## 投递语义

- 范围只有私聊和群聊正文，包括原样保存的表情标记。文件请求、文件字节不离线排队，不做断点续传。
- 一条聊天消息仍使用原 UUID `messageId`。每个接收人另有一个数据库生成的、永久不复用的正整数 `sequence`。同一消息在不同接收人处有不同 sequence；实时推送和重发给同一人的 sequence、正文 UUID 均不变。
- 至少一次投递。Socket 写出只证明写出，不能确认接收应用接纳，更不能表示已读。客户端成功加入会话模型后 ACK；重复收到且模型已保留的消息也 ACK，但不再追加气泡。
- 群发送人不建自己的待投递行，提交后照常接收原 `GroupMessage` 回显。其他发送时群成员各建一行。私聊包括对自己发送的情况，仅为接收账号建一行。
- 新成员不补加入前消息。普通成员退群事务删除其该群全部投递行，重新加入不恢复旧待投递；群主解散通过消息级联删除相关投递行。不要只查询时隐藏、再加入时让旧消息复活。
- 群发送先提交则该次成员快照有效；退群/解散先提交则后续发送被拒。已经读出/写向 Socket 的数据无法撤回，沿用上一阶段在途边界；客户端已确认退群/解散的会话忽略迟到数据。
- 本轮只对接线启用后新发送的消息建立队列。旧历史保留，不根据旧 `message.delivered` 猜测谁没收到并大批补发；旧群消息没有可靠的发送时逐人成员快照。

## A 公共代码：唯一 wire 定义

协议版本仍为 1，但新增枚举意味着本轮服务器与客户端必须同时升级；不承诺新旧程序互通。

`DeliveryItem(long sequence, String recipient, ChatMessage message)` 是不可变序列化 record。message 只能是原 `PrivateMessage` 或 `GroupMessage`，保留 UUID、发送者、目标、时间戳、正文、协议版本。私聊 receiver 必须等于 recipient，嵌套 deliveryStatus 固定 `PENDING`（即便重建已确认行用于 ACK 结果）；群接收人不得是发送者。正文 1～4000 字符，协议版本 1。文件、系统消息、历史条目不能放入队列。

| 方向 / MessageType | DTO 构造参数 | 规则 |
| --- | --- | --- |
| 服务端 → C / DELIVERY_PUSH | `DeliveryPushMessage(DeliveryItem item)` | 实时投递，外层 sender=SERVER。序号是已提交接收行，不得临时生成。 |
| C → 服务端 / DELIVERY_SYNC_REQUEST | `DeliverySyncRequestMessage(String sender, int limit, long afterSequence, long throughSequence)` | limit 1～50，默认 30；首次 `(0,0)`，后续传本页结果游标/水位。sender 不具有身份权限。 |
| 服务端 → C / DELIVERY_SYNC_RESULT | `DeliverySyncResultMessage(String requestId, ErrorCode code, String message, long afterSequence, long throughSequence, long nextAfterSequence, List<DeliveryItem> items, boolean hasMore)` | requestId 回显请求 UUID，after 回显；首次返回有限 through 水位，后续保持不变。行按 sequence 严格递增，只属于当前账号。next 是最后一行序号，空页等于 after。 |
| C → 服务端 / DELIVERY_ACK | `DeliveryAckMessage(String sender, long[] sequences)` | 1～50 个互不重复的正序号；确认当前接收账号自己的行，不能据 sender 确认别人。 |
| 服务端 → C / DELIVERY_ACK_RESULT | `DeliveryAckResultMessage(String requestId, ErrorCode code, String message, long[] acknowledgedSequences)` | 仅返回本次请求中属于本人的实际行。不存在/他人的行静默忽略，不区分原因。重复确认本人仍存在的已确认行也返回成功序号。 |

失败响应 code!=OK：sync items 空、hasMore=false、next=after、through 回显请求 through；ACK 序号空。响应提示≤256字符，不返回 SQL 路径、异常原文或其他账号信息。`isSuccess()` 等价 code=OK。数组/列表均防御性复制。

### 有限扫描例子

1. C 登录成功、群列表/会话模型就绪后发送 `new DeliverySyncRequestMessage(username,30,0,0)`。
2. B 在一致性读事务内取得本账号最大行序号，例如 through=120，并读取未确认且当前有权限、`0 < sequence <= 120` 的前 31 行；只返回前 30 行，多一行用于 hasMore。确认/过滤掉的行允许出现序号间隙。
3. 假定本页最后一行为 83，则返回 after=0、through=120、next=83。C 成功接纳后 ACK 本页实际行。ACK_RESULT 成功后，如 hasMore 则下一页 `(83,120)`；不以时间戳、页码或 ACK 后剩余总数作游标。
4. 读到 hasMore=false，结束本次扫描。空页合法，next 仍等于 after；空页不得 hasMore=true。新的消息行序号>120，实时推送独立处理，下一次扫描从 `(0,0)` 捕获新水位。
5. 丢失 ACK 或其响应时，服务器不因写出就删队列。C 超时后可重试 ACK / 重新扫描，按原 UUID 去重并再次确认。不能因响应丢失自动再发聊天正文。

## B：精确业务/持久化接口

实现 `com.team.chat.repository.DeliveryStore`，建议生产类 `repository.jdbc.JdbcDeliveryStore(DatabaseManager)`；业务层可封装 `OfflineDeliveryService`，但 A 最终持有上述接口，不依赖 server 包。Memory 测试实现如需要，遵守相同语义；不得让正式入口临时使用内存替代 JDBC。

```java
DeliveryItem savePrivate(PrivateMessage authenticated) throws DatabaseOperationException;
List<DeliveryItem> saveGroup(GroupMessage authenticated)
    throws DatabaseOperationException, GroupPermissionException;
DeliveryPage pending(String username, int limit, long afterSequence, long throughSequence)
    throws DatabaseOperationException;
List<DeliveryItem> acknowledge(String username, long[] sequences)
    throws DatabaseOperationException;
// record DeliveryPage(long throughSequence, List<DeliveryItem> items, boolean hasMore)
```

`authenticated` 的发送者由 A 从当前连接替换，username 也是 A 的真实会话账号；B 不接受前端提交的用户作为权限依据。

### 存储与迁移约束

新增表建议 `message_delivery`：`sequence INTEGER PRIMARY KEY AUTOINCREMENT`、`message_id`、`recipient_username`、`state`（PENDING/ACKNOWLEDGED）、`acknowledged_at`。唯一 `(message_id,recipient_username)`；引用 message 的外键 DELETE CASCADE，接收人引用 user(username)。ACKNOWLEDGED 必须有确认时间、PENDING 不应有确认时间；提供 `(recipient_username,state,sequence)` 索引。若选择其他表/字段名，在 B 交接中明确映射；Java 接口不变。

只做增量建表/索引，重复初始化幂等；不能重建清空原有 chat.db。历史 message/file_record 不改含义。`sequence` 不用客户端时间、不用可复用 ROWID、不在重启时清零。不要将所有已确认行立即物理删除，否则 ACK 重试无法按本契约返回其序号；随消息删除级联清理即可，压缩策略另议。

### 四方法事务要求

1. **savePrivate**：验证发送者/接收者存在、UUID、正文和字段；message 与唯一接收行同一写事务提交，在线/离线一视同仁。返回嵌套 PENDING 的接收行。不存在用户或非法参数用 IllegalArgumentException，由 A 映射 INVALID_REQUEST，不泄露账号库详情。重复消息 UUID 保持原有拒绝语义：DatabaseOperationException，整个事务回滚，不覆盖原文、不留下额外行，不自动重发。
2. **saveGroup**：替代正式入口原 JdbcGroupMessageStore 保存路径。必须在同一连接 `BEGIN IMMEDIATE` 中验证群和发送资格、取成员快照、插入 GROUP_CHAT message、为除发送者以外的全部快照成员插入接收行，然后 COMMIT。返回全部新行（按 sequence 升序），在线与否不参与数据库决策。只有群主一人时仍保存 message，返回空列表。群权限用 GroupPermissionException，事务失败回滚全部内容，不在 COMMIT 前做 Socket I/O。
3. **pending**：只读取该 username 的 PENDING 行；群行还需当前成员关系存在。through=0 时捕获有限最大 sequence（无行则 0），水位和本页查询在同一读事务快照；through>0 时原样保持。查询 `sequence>after AND sequence<=through ORDER BY sequence LIMIT limit+1`，权限过滤必须先于 LIMIT；返回至多 limit 条及 hasMore，不标为已确认、不修改 message.delivered。不会因另一连接确认/退群删除部分行就漏掉仍在范围内的行。
4. **acknowledge**：有界批量写事务；只更新 username 本人的、仍有当前权限的匹配行，重复已确认行幂等返回，外人/不存在/权限已撤销的行静默略过。返回匹配行的 DeliveryItem（包含已经 ACK 的项，嵌套私聊仍为 PENDING），供 A 校验并通知在线私聊发送者。私聊该接收行确认时同事务将该新消息的 message.delivered 置 1；群不能用单个 delivered 标记代表全员，不更新为全员已送达。模拟失败要整体回滚，不返回部分“成功”。

B 同时调整普通成员退出事务：删除本人该群 message_delivery 行后再 COMMIT，和 saveGroup 共用 SQLite 写锁提交顺序；解散外键级联须验证。需要保留旧 Repository/Service API 供旧测试/历史兼容，但正式接线后不能再调用旧 markDelivered 来表示应用确认。

B 重点测试：私聊离线保存、群全员快照和单人群、事务故障零部分写入、重复 UUID、同 timestamp 多消息分页、边翻页边确认、新消息超过水位、越权/重复 ACK、确认回滚、退群再加入不复活旧行、解散级联、多个仓储实例并发、重开数据库未确认行仍在、旧数据初始化不大批补发。提交分支和迁移说明，A 整合前请 B 复核事务边界。

## C：接收、确认与 UI 契约

在同一基线开自己的分支。可先用协议级服务器替身验证网关；正式 A/B 未接线返回 UNSUPPORTED_MESSAGE 时必须明确功能未接线，不能把演示消息当真实离线成果。客户端不打开 SQLite，不存密码。

1. 网关识别三种服务端新消息，交付 EDT 的默认兼容回调建议 `onDeliveryPush`、`onDeliverySyncResult`、`onDeliveryAckResult`；明确提供处理完成后的确认入口。不要在网络线程收到字节后立即 ACK，也不要只靠一个无返回值监听器调用就假设模型接纳成功。
2. 每次成功登录后读取群列表，再开始同步；同一账号连接只允许一个 sync 请求及一个 ACK 请求在途，登记请求 ID 后再写出，超时 15 秒。验证 requestId、当前连接代次/账号、after、through（水位在首次响应可变，后续不能变）、items≤请求 limit。所有 DeliveryItem.recipient 必须等于真实账号，ACK_RESULT 序号必须是本请求子集；错误/迟到/重复响应不得推进游标。
3. 实时 PUSH 和分页项交给同一个接收入口，按会话及原 messageId 去重；已接纳重复消息仍可 ACK。历史窗口仍使用原消息 ID 去重，历史查询本身不触发 ACK。离线旧消息应放在正确会话并保留原时间，不能切换私人/群目标或误当发送回显；表情标记不改原文。
4. 成功加入会话模型后，把本次成功序号按≤50分批 ACK；若更新失败/模型拒绝/已退群，不确认。等待对应 ACK_RESULT 成功后推进本页后续查询；无权限等遗漏的 ACK 序号不得当作已确认。可重开一次扫描刷新权限；连续错误/超时按有界退避等待，禁止紧密无限循环。
5. 为实时 PUSH 的 ACK 合并提供有界队列，例如最多 200 项；超过容量应关闭异常连接并提示稍后重新登录，让服务端保留未确认行，不能静默丢数据或提前 ACK。实时和分页重复项可合并序号，同一原消息不能重复气泡。
6. 每次扫描固定 through，完成后最多每 15 秒开启下一轮 `(0,0)`，从而修复实时写出/登录切换竞态。每轮每次最多处理 4 页再让出调度/EDT，有更多页时保留水位/游标分段继续；不阻塞心跳、私聊输入或界面。只有一条连续扫描链，不能定时任务重叠创建无限 pending。
7. 主动退出/断线时取消 pending 和定时同步，所有回调检查连接代次，旧连接结果不得确认新账号的行。下一次人工登录重新 `(0,0)`；自动重连仍是下一阶段，不提前保存密码实现自动登录。当前账号会话内保留必要的去重状态；账号切换清理。不能声称客户端进程崩溃/重启后在没有持久客户端模型时也保证严格只显示一次。
8. A 正式接线后，私聊发送方 raw `PrivateMessage/PENDING` 回显表示“服务器已保存，等待接收端确认”；本地 onPrivateMessageSent 只表示请求已写出。接收方收到 DELIVERY_PUSH/分页并接纳后 ACK，A 提交确认后才向在线原发送方发同 messageId 的 raw `PrivateMessage/DELIVERED` 更新，UI 文案为“接收端已确认”，不是“已读”。发送方 ACK 通知可重复，更新同一条气泡状态，不追加消息。发送方离线时此状态通知不持久排队；不承诺重新登录恢复所有发送状态。
9. 群发送方只从提交后的原 GROUP_CHAT 回显确认“服务器已保存”；不标全员送达或全员已读。接收群行时如果群列表还未知，先刷新权限并在有界缓冲中等待，不凭硬编码群号建假会话。

C 测试覆盖并发实时/补发同项只显示一次且再 ACK、ACK 丢失重试、请求关联/账号/水位异常、>50条分页、旧账号回调、群退/解散迟到数据、表情原文、历史去重、同步不阻塞 EDT/心跳；修改发送状态提示。新增默认接口保留旧测试兼容。

## A 整合职责与最短后续验收

A 审查 B 的事务/迁移和 C 的 ACK 时机后，生产注册 DeliveryRequestHandler，并以 QueuedChatHandler 替换原私聊/群聊处理器。后者已经准备了身份替换、保存结果匹配检查、提交后实时推送和发送方回显；接口替身测试不代替 B 实际 SQLite 事务。COMMIT 后：在线接收方发送 DELIVERY_PUSH，离线接收行留存，再向发送方回显保存结果；实时写出失败关闭对应连接但不改为已确认。登录成功后由 C 主动有界扫描，避免在服务端登录处理器一次性灌出无限积压。

接线后跑受影响自动回归；现场只增加：接收人退出→发送私聊/群聊各一条→接收人登录收到且无重复；超过一页补发；未确认状态跨服务器重启；退群/解散后不能收到旧队列。已通过的文件、注册、普通历史与动态群按钮全套不重做。自动重连/恢复令牌另发精确契约，本轮不宣称完成。

## 可转发给 B、C 的开工摘要

统一从 codex/extended-features 本轮离线协议提交建立各自 feat 分支，不从旧群管理分支复制同名 DTO。

- **B：**实现 DeliveryStore 的四个方法与 JDBC 增量建表；message 和逐人接收行同事务提交，群发送快照与退群/解散保持同一写事务顺序；确认只限本人并幂等，重启后未确认行仍可补发。接口、异常及测试细则以上文为准。
- **C：**接入五种消息中的客户端请求/服务端响应；登录后有限分页同步，实时与补发共同去重；会话模型成功接纳后才 ACK；区分“服务器已保存”“接收端已确认”和已读；断线取消本轮任务。当前不保存密码，也不提前做自动重连。
- **A：**公共协议、服务端请求/发送处理器已准备；收到 B/C 分支后审查，接入真实 SQLite 并切换正式入口，统一版本再安排离线增量验收。

交付时请附分支、提交号、测试结果和未解决问题；不要仅凭协议替身或演示界面宣布三端闭环完成。
