# 动态群管理、离线投递、自动重连：三人开发交接

日期：2026-11-02。用户已明确将这三项纳入交付范围；不再视作本项目可跳过的扩展。开发分支 codex/extended-features，基于已验收 codex/heartbeat-integration / 1a8e140。既有稳定分支、main/develop 和队友分支均保留。

截至 2026-11-06，动态群管理已完成三方正式整合与多机界面增量验收，离线投递已正式接线并通过用户本机双客户端私聊/群聊补收验收，见 [离线实测](offline-delivery-integration.md)。自动重连后续已正式接线，见 [重连与恢复认证](automatic-reconnect.md)，仍需一次实体断网增量验收；下文初始分工保留为阶段记录，不表示前两项仍待开发。用户希望精简重复测试：保留原验收结果，新功能只做有针对性的增量检查；代码整合时运行自动回归，交付包另做启动检查。

后续修复：按账号首次发起已由用户反馈可发送；最新统一版新增只读 CONTACT_REQUEST / CONTACT_RESULT，以恢复离线昵称、最近会话和主聊天区记录，完整构建 427 项通过。B 无新表/DeliveryStore 接口工作，C 后续继承本次公共协议；新一轮服务器与客户端须同步更新，详见 [昵称与会话恢复](contact-conversations.md)。

阶段二已发布 [离线投递精确契约](offline-delivery-contract.md)：common 五种 wire 消息、DeliveryItem、DeliveryStore/DeliveryPage 与 A 两处理器已交付。B 现在按该接口实现 JDBC 事务及群变更清理，C 实现有界分页、模型接纳后确认和去重。正式入口尚未切换，自动重连另行交付；下文“尚未提供确认 DTO”的描述仅保留为初始规划历史，以该精确契约为准。

阶段二后续：C 的 5830064 已整合并补齐旧服务器 DELIVERED 状态文案兼容修复，见 [A/C 整合记录](client-offline-integration.md)。目前等待 B 的实际 JDBC 离线实现，公共字段和 B 四方法不变；正式离线闭环尚未启用。

阶段二正式接线更新：B 的 9c9beee 已整合，ServerApplication 已注册 QueuedChatHandler / DeliveryRequestHandler 并使用 B 真实 JdbcDeliveryStore，C 模型接纳后确认也已接入。以上“等待 B / 尚未启用”保留为阶段记录，当前生产代码与新增检查见 [正式离线接线](offline-delivery-integration.md)。待三人 Swing 增量实机反馈；自动重连仍未实现。

## 范围与阶段

1. 动态群管理：创建、我的群列表、成员列表、按群号加入、普通成员退出、群主解散。群主不能直接退出，需先解散；第一版不增加邀请审批、踢人、转让群主。普通成员不得解散，非成员不得查看成员/发群消息/查询群历史。群名 1–40 个 Java 字符；每群最多 100 人、每人最多 100 个群，B 在事务中落实限额，不能悄悄截断响应。群名无需全局唯一。
2. 离线投递：私聊和群聊正文/表情，先持久化再分发；上线后补发未确认消息。文件邀请/文件字节不离线排队，未完成文件不自动续传。采用至少一次投递及消息 ID 去重，不能宣传网络严格仅一次。接收应用确认与已读是不同概念。
3. 自动重连：已登录客户端异常断线后按 1、2、4、8、15 秒间隔重试同一地址，15 秒封顶；提示当前状态，用户可取消。恢复 TCP 后必须恢复认证、在线名单、群列表及离线消息同步，不能只重连 Socket。主动退出/关闭不重试；不自动重新发送聊天正文或文件，以免重复业务。

自动重连的认证方案采用 A 签发的短期随机恢复令牌，只在客户端内存保存，主动退出时失效；不要求 C 持久化或反复保存登录密码。令牌校验、旧连接失效、过期/服务端重启后的重新登录行为由 A 在第三阶段实现。令牌、确认投递的新增 wire DTO 尚未交付，B/C 不自行复制定义；阶段二/三开始前由 A 补精确契约。

## 阶段一：A 已交付的公共协议

公共代码唯一位置是 common，B/C 继承此分支，禁止各自创建同名协议副本。

- MessageType 新增 GROUP_REQUEST / GROUP_RESULT，现有序列化字段和 v1 编号保持。
- GroupAction：CREATE / LIST_MINE / MEMBERS / JOIN / LEAVE / DISBAND。
- GroupRequestMessage(sender, action, groupId, groupName)：继承 messageId 为请求关联 ID。CREATE 用 groupId=0、有效群名；LIST_MINE 用 groupId=0、groupName=null；其他动作 groupId>0、groupName=null。
- GroupSummary(long groupId, String name, String ownerUsername)：独立 wire DTO，不能把 JDBC ChatGroup 直接放对象流。
- GroupResultMessage(requestId, action, groupId, code, message, groups, members)：groupId 回显请求值，所以 CREATE 的新 ID 在 groups[0].groupId()，不是响应 groupId。isSuccess 等价于 code=OK。
- 成功结果：CREATE/JOIN 返回一个 groups 摘要；LIST_MINE 返回本人所有群，按群 ID 升序；MEMBERS 返回一个群摘要和去重的成员账号列表（含群主，按账号升序）；LEAVE/DISBAND 两个列表均为空。除 MEMBERS 外 members 必须为空。失败两列表都为空，不泄露群成员。
- 已新增有限列表、重复项、动作/目标/内容形状校验及服务端/客户端反序列化白名单；构造与反序列化后均校验。
- 服务端 GROUP_REQUEST 要求登录；未登录返回关联的 GROUP_RESULT/NOT_AUTHENTICATED。伪造 GROUP_RESULT 被拒绝。sender 仅是占位声明，不具有权限。
- 业务路由现已正式注册并对接 B 的 ccd08e3/45ecf5c：登录后发送 GROUP_REQUEST 可执行六项操作。当前 ClientMain 仍未整合 C 的群管理界面/回调，见 [正式接线记录](dynamic-group-integration.md)。
- 初版客户端必须与新服务端同步升级；不能向旧端发送新增消息类型并假设可兼容。

例：
```java
var request = new GroupRequestMessage("alice_test", GroupAction.CREATE, 0, "课程讨论群");
// C 先登记 request.getMessageId()，再异步发送；收到匹配结果后读新群号：
long createdGroupId = result.getGroups().get(0).groupId();
```

## B 现在可以做：阶段一群业务

基于本分支新建自己的 feat 分支。建议在现有 GroupService 新增下列方法；参数 username 必须是 A 从会话取得的真实账号，而不是客户端 sender。业务返回持久化实体/成员数据，A 转换 wire DTO：

```java
ChatGroup createGroup(String username, String groupName);
List<ChatGroup> listMyGroups(String username);
List<String> listMembers(String username, long groupId);
ChatGroup joinGroup(String username, long groupId);
void leaveGroup(String username, long groupId);
void disbandGroup(String username, long groupId);
```

方法声明 DatabaseOperationException / GroupPermissionException，入参问题用 IllegalArgumentException。拒绝规则可复用 GROUP_PERMISSION_DENIED：群不存在/无成员权限/非群主解散/群主试图退出/达到群或人数上限，用户提示由 A 映射，不把原 SQL 错误透传客户端。所有写入和限额检查必须在 SQLite 事务中完成；Memory Repository 保持相同行为。重复加入保持幂等，不覆盖 OWNER；解散由群主校验后删除，现有外键会级联删除该群成员及群历史，UI 需明确确认这一行为。退群后历史权限按当前成员身份拒绝，不能当成全局删除用户私聊。

提交独立分支和测试，不修改 A/C 分支。保留固定测试群初始化和原接口。重点验证群+OWNER 原子创建、并发上限/加入、权限、owner 保护、解散回滚、重开库群关系仍在。成员读写和群消息处理的并发约束需在后续接线时统一，不能只用单独同步块假装跨 JDBC 事务原子。

阶段二预先盘点：当前 message.delivered 只对应私聊 Socket 写出标志，不能表示群逐人投递，更不能直接改名“已读”。需要每消息/接收人的持久化确认与有界待投递分页；群消息保存及发送时成员快照的待投递记录必须同事务，新入群者不补入群前全部消息，退群/解散后的待投递按当前权限过滤/清理。接收确认只允许真实接收人确认本人记录。先不要发布新的确认 DTO；A 在群管理对接后与 B 固定业务签名/迁移方式。

## C 现在可以做：阶段一界面和网关

基于本分支开自己的 feat 分支，先接公共 DTO：群列表、建群、输入群号加入、成员列表、退出、群主解散确认。CREATE 成功读取实际 ID 并加入会话；群名、成员、群主来自服务器。不要硬编码 ID=1，不直接 JDBC。

网关异步发送 GROUP_REQUEST，结果新增 onGroupResult(GroupResultMessage) 等默认兼容回调。先登记请求 ID，再写出；维护有界 pending、响应超时、断线取消，校验 requestId/action/groupId 后交付 EDT；不能将群管理成功误判为登录成功。Mock 可支持演示，但必须标记模拟数据；真实服务端未接线时显示尚未开放，不伪造创建成功。

群窗口保留原 GROUP_CHAT 去重和历史入口。群变化第一版主动刷新列表和成员，不另造群变更推送协议；退群/解散成功清理对应待处理请求并禁用旧窗口发送。其他端下一次刷新发现解散或成员权限错误时提示并更新。

阶段三预先盘点：自动重连期间保留会话草稿/消息 ID 集合，界面进入重新连接状态并禁用发送，不清空会话冒充新登录；不自动提交先前未确认发送的正文，文件失败显示仍沿用现有逻辑。收到离线补发也按稳定消息 ID 去重（包括群消息及历史），不因重连创建第二套重复窗口。恢复令牌由 A 提供后再接认证恢复，当前不保存用户密码实现“伪自动登录”。

## A 接下来负责

1. 群协议已交付；B 接口实现后审查，群管理处理器统一从 session.username 取身份，权限/数据库错误关联回复，并正式接线。与 C 联调一次新群创建、加入/聊天、退出拒发及群主解散闭环。
2. 制定并实现离线确认协议和有界补发协调器，对接 B 逐接收人状态；在线和离线发送用同一确认语义，避免登录同步与实时消息竞态丢失。
3. 实现短期恢复令牌、校验/失效和连接接管规则，供 C 自动重连；服务端重启或令牌失效明确退回登录，不擅自保存密码。
4. 自动回归通过后只针对三项新行为验收，保留已验证的文件/历史/心跳结果；如实现触及旧路径则对相关路径回归，不重复全部手工流程。

## 验收边界与未完成状态

现有 242 项基线测试不证明新功能完成。本轮群协议的新增测试覆盖序列化、反序列化过滤/重新校验、错误不泄露数据、响应关联、不可变集合、未登录/伪造响应方向检查；协议定向测试 49 项、完整 verify 267 项全部通过，0 失败/错误/跳过；构建详情见 [开发记录](extended-features-status.md)。

阶段一业务、界面尚待 B/C 和 A 接线；离线补发、应用确认、恢复令牌及客户端自动重连尚未实现。三项已加入交付清单，不再提前安排“全部完成”的最终发布。不要将计划文档当成已上线功能或教师新增硬性原题。

## A 后续提交：群管理请求处理器（2026-11-02）

新增 GroupManagementHandler 与 server.group.GroupManagementOperations。后者是 A 用于适配 B 业务的内部边界，六个方法与上文建议的 B GroupService 方法相同。B 无需依赖 server 包或实现该接口；B 继续自己的业务层，A 在正式整合时写委托适配器。

处理器已实现 CREATE/LIST_MINE/JOIN/MEMBERS/LEAVE/DISBAND 分派，只将当前 SessionManager 中匹配连接的真实 username 传给业务，匿名/已解绑旧连接不调用业务；统一构造关联 GROUP_RESULT，错误不带群/成员数据。群列表按 ID、成员按账号排序，业务返回重复/错误目标等畸形结果时返回 INTERNAL_ERROR，拒绝把部分数据当成功。数据库错误/未知结果不自动重试创建等写操作，UI 应刷新确认。

MEMBERS 先从 listMyGroups 取有权限的群摘要，再调用 listMembers，并确认真实账号仍在结果中；两次读取不是跨方法数据库事务。B 若提供原子成员详情快照，A 后续在正式适配时优先使用；新处理器不声称消除了所有并发成员变更竞态。群主退出、普通人解散、事务及限额仍是 B 的实际业务责任，本轮测试用适配器替身验证 A 转交身份/映射结果，不能当成 B 业务规则已经验证。

处理器提供 register(MessageRouter)，尚未在 ServerApplication 中调用；正式服务器 GROUP_REQUEST 仍返回 UNSUPPORTED_MESSAGE。没有反射调用 B 未实现方法，也没有临时用内存群代替真实 SQLite。C 的协议和请求字段未变化，不用停下或重做界面。

这部分由 A 独立推进，无需用户操作 Eclipse 或再通知队友修改接口。测试与提交状态见开发记录。

## 后续更新：A/B 正式接线已完成

前文“处理器尚未在 ServerApplication 注册”描述的是 b517f3c 当时状态。B 群业务已整合，A 已注册正式路由并补齐群消息与成员变更的事务边界；新代码/测试和 B 待复核事项见 [动态群整合](dynamic-group-integration.md)。公共 DTO、C 请求字段不变。B/C 原分支未变更，不需等待离线投递/自动重连全部完成才开始群管理界面联调。

## 阶段三正式整合

A 已按原短期令牌方案接入服务端身份恢复、客户端同服务器退避重试、窗口与草稿保留、列表及离线同步、取消/退出和失效回登录。B 无新增持久化接口，C 使用公共生命周期事件适配，不重复开发另一套重连。历史、自动检查与实体增量验收边界见 [阶段三交接](automatic-reconnect.md)。阶段记录中的“尚未实现”不覆盖当前代码。
