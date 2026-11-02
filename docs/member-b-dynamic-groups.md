# B：动态群管理业务交接（阶段一）

日期：2026-11-02。分支：`feat/dynamic-group-service`。
基线：A 的 `codex/extended-features` / `3c9d142`；公共协议仅继承，不复制、不修改。

## 六个可接入接口

复用 `GroupService(GroupRepository, UserRepository)`；正式环境仍用 JdbcGroupRepository / JdbcUserRepository。
`username` 必须取自 A 的已认证 session.username，不能取客户端 sender。

| 方法 | 返回及规则 |
| --- | --- |
| `createGroup(username, groupName)` | ChatGroup，实际群号由数据库生成；同名群可重复创建；新群与 OWNER 同事务提交 |
| `listMyGroups(username)` | 本人创建和加入的全部群，按群号升序，返回不可修改列表，不截断 |
| `listMembers(username, groupId)` | 只有当前成员可读；含群主，账号升序、无重复、不可修改列表 |
| `joinGroup(username, groupId)` | ChatGroup；重复加入幂等，OWNER 不被降级；按群号直接加入，无审批 |
| `leaveGroup(username, groupId)` | void；当前非群主成员可退出；群主必须解散；非成员/重复退出拒绝 |
| `disbandGroup(username, groupId)` | void；只有群主可解散；SQLite 同事务级联删除群成员和该群历史，不删除用户或私聊 |

异常口径：入参非法为 IllegalArgumentException；群不存在、权限不足、未知用户、群主退出、上限或超出协议列表容量为 GroupPermissionException；数据库故障为 DatabaseOperationException。A 按既有契约映射 INVALID_REQUEST / GROUP_PERMISSION_DENIED / DATABASE_ERROR，不把 SQL 原因发给客户端。

群名非空白且不超过 40 个 Java UTF-16 字符，不擅自 trim/改名；账号需非空白、不超过 wire 约定的 100 字符且为已注册用户。群号必须大于 0。每群最多 100 人（包括群主），每人最多 100 个群（创建与加入合计），限额沿用公共 GroupRequestMessage 常量。重复加入先检查已有成员，因此在人数/群数恰好达限时仍可幂等成功。

## 事务与兼容性

- JDBC 动态写入以 `BEGIN IMMEDIATE` 在读权限/数量前取得 SQLite 写锁，同连接检查与写入、COMMIT；失败 ROLLBACK。两个不同仓储实例也不能同时抢到最后一个群/成员名额；沿用 5 秒 busy timeout，数据库忙仍可能报 DatabaseOperationException，不能声称无限等待。
- 成员读取使用单条带 EXISTS 成员权限条件的 SELECT；`requireMemberUsernames` 沿用原签名，转调该安全读取，历史查询继续据当前成员身份授权。
- Memory 实现在同一仓储对象锁内检查和修改群/成员，六个接口的权限、幂等、限额与 JDBC 相同。SQLite 的群历史级联由真实外键完成；MemoryGroupRepository 不持有独立 MemoryMessageRepository，不模拟跨仓储外键删除，不用于正式持久化。
- 不修改 init.sql，不新增表/字段，现有运行库无需迁移；不访问或上传真实 chat.db。
- 保留固定群初始化与旧仓储接口，供原测试/受控初始化使用。旧 save/addMember/removeMember/delete 不承担动态权限与限额；A 不能把它们直接暴露为群管理入口。已有超额数据读取时报错，不偷偷截断或删除。

## A 接线注意

本分支不注册 GROUP_REQUEST 路由，不修改 ServerApplication / GroupMessageHandler，也不改 C 的 Swing/ChatClient。因此仅取得此分支并不表示客户端群管理已经能用。

1. 六个动作统一调用上面的 GroupService 接口；实体 ChatGroup 在 A 层转成公共 GroupSummary，不能直接写进对象流。
2. CREATE 响应的 groupId 仍回显 0，新群号来自 groups[0]。LIST_MINE / MEMBERS 按约定传列表；LEAVE / DISBAND 成功列表为空；失败不携带群/成员数据。
3. 已只读核对 A 开发期间追加的 `b517f3c`：GroupManagementOperations 六个签名与本次 B 接口一致，B 无需依赖 server 包或实现 A 的接口，A 写委托适配器即可。该版 MEMBERS 从 listMyGroups 取得有权限的群摘要，再调用 listMembers；中途退群/解散后本次成员读取会拒绝，不能回旧缓存。两次调用仍不是一个跨方法快照，不声称已消除所有成员变化竞态。
4. **正式启用动态群前仍须统一发送并发边界。** 原 GroupMessageHandler 是“查群/成员→另一次连接保存→广播”；本次只保证六个群管理操作及成员读取的事务语义，不会自动使原发送链路原子。A/B 后续接线需让认证发送者的成员检查、消息保存和接收成员快照在同一事务完成，并明确与退群/解散的顺序；不要用某个 Service 对象上的 synchronized 冒充跨连接事务。阶段二逐人离线投递记录也要与这份快照同事务创建。本轮没有自行发布新的发送/确认契约。
5. 解散会删除该群全部历史；C 按 A 交接提供明确确认。退群仅撤销当前成员资格，不删除群公共历史或私人聊天。

## 定向验证

新增测试使用 JUnit 临时目录、真实 SQLite 或内存仓储，不启动额外正式服务器、不删除用户文件：

- 两种仓储共同验证六动作、同名不同群、空群列表、排序/不可修改、重复加入、OWNER 保护、非成员和退群后权限、非法参数。
- 两种仓储共同验证 100 群/100 人边界与释放名额、旧超额数据不截断；独立 Service/仓储的并发创建、并发加入争抢用户群数/群人数最后名额，以及同账号并发重复加入。
- JDBC 故障注入验证 OWNER 插入、加入、退出及解散级联失败整体回滚；解散成功保留私聊，foreign_key_check 无异常；重开库后群、成员、OWNER 角色仍在；退群后群历史接口拒绝。

2026-11-02 使用 JDK 17 / Maven 3.9.9 执行 `verify`：290 项测试通过（267 项协议/既有基线 + 23 项新增业务测试），0 失败、0 错误、0 跳过，JAR 构建成功。`git diff --check` 通过。测试基线为 3c9d142，后续 A 的 b517f3c 只读核对，未合并，A 整合后的测试数应以实际构建为准。未执行 clean 或文件删除。不把定向测试当成 A/C 动态群管理的 Socket/界面验收，也不重复已完成的旧版多机手工流程。

## 后续阶段（未实现）

三项均已被用户正式纳入交付，但阶段一此次只交付 B 群业务。逐接收人离线状态、应用确认、补发分页/成员快照迁移方案，待 A 在群对接后发布精确契约再实现；不复用 message.delivered 冒充群逐人确认，不新增自制 wire DTO。自动重连的令牌由 A 签发、C 内存管理，B 不存客户端明文密码。
