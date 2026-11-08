# 第一章 课题背景与需求

## 1.1 课题背景与设计目标

局域网内的小组交流既需要及时发送文字，也需要共享文件和查看先前讨论。单纯建立 Socket 连接只能解决字节传输，仍需处理用户身份、消息保存、群成员权限、界面响应及断线后的状态恢复。本项目以“见信”为桌面客户端，围绕这些实际使用问题完成 Java 网络聊天系统的设计与实现。

课程题目要求局域网用户侦测与在线列表、双人私聊、群聊和文件发送。系统以这四项能力为基础，进一步加入注册登录、好友申请与备注、动态群管理、历史检索、图片表情、离线补收与自动重连。功能按客户端和服务端分工实现，避免在界面中直接执行数据库操作。扩展用于完善交流流程，部署范围仍是单服务器的可互通局域网。

## 1.2 功能需求与业务边界

| 功能 | 使用需求 | 主要边界 |
| --- | --- | --- |
| 在线用户 | 自动发现服务器，登录后取得在线用户列表 | 支持手工地址；网络隔离时先核对连通性 |
| 私聊 | 与好友发送文字、表情和附件 | 陌生人先申请并由接收者同意；离线好友保留 |
| 群聊 | 创建、加入、查看成员、交流、退出与解散 | 发送、历史与下载受当前群成员资格限制 |
| 历史记录 | 加载更早消息，组合日期、类型和关键词查询 | 查询限制在当前账号有权访问的会话 |
| 文件附件 | 上传一次，接收者可稍后自行下载 | 普通文件最多 10 MiB，下载校验后才保存成功 |
| 恢复通信 | 异常断线后重连、保留草稿、补收新消息 | 主动退出不重试，失效凭证需重新输入密码 |

表 1-1 功能需求与业务边界

好友关系与在线状态分开保存。账号离线不会删除好友，在线列表也不会将陌生人自动加为联系人。群主与普通成员有不同的管理权限，群主不能通过普通退群留下失去管理者的群；解散会清理该群相关数据。文件使用聊天内的附件卡片，服务器保存后即可提供后续下载，不要求双方同时在线接受。

## 1.3 非功能需求与技术选型

实现采用 Java 17、Swing、TCP/UDP 与 SQLite JDBC。Swing 提供桌面交互，TCP 承载认证和业务对象，UDP 用于服务器发现，SQLite 保存服务端数据。项目使用 Maven 管理构建与依赖，以 JUnit 5 编写测试，不引入 Spring 等应用开发框架。只有服务端访问 SQLite，Navicat 用作查看和展示工具，并非程序运行依赖。

界面操作需要及时响应，因此网络等待与磁盘读写放在后台，控件更新回到事件派发线程。数据写入需要在失败时保持一致，消息结果和未读状态需要有明确含义。系统提供输入、权限、协议、数据库及网络异常反馈；对结果未知的发送不自动重试。当前不包含 TLS、文件断点续传或面向大规模部署的性能保证。

# 第二章 总体架构与程序设计

## 2.1 系统架构与模块职责

系统采用客户端与服务器结构。ClientMain 启动 Swing 界面，ServerMain 启动正式服务；ServerApplication 组装会话、路由、处理器和 JDBC 依赖。客户端通过异步网关发起业务请求，服务端确认真实身份后调用业务层和仓储。图 2-1 给出主要调用方向，其中业务响应沿原 TCP 连接返回，UDP 发现不传输聊天正文。

![系统架构](assets/system-architecture.png)

图 2-1 系统分层与调用关系

网络层管理连接和协议，SessionManager 管理登录身份，MessageRouter 分派类型，Service/Repository 负责业务规则与数据。正式入口使用 JDBC，内存实现用于隔离测试或演示；附件元信息与字节分存，数据库一致性和磁盘恢复分别处理。

| 层次 | 代表类 | 职责 |
| --- | --- | --- |
| 界面与模型 | ChatWindow、GroupChatWindow、PeopleDirectory | 会话、草稿、未读和资料显示 |
| 客户端网关 | ChatClient、ClientEventListener | 后台收发、请求关联、超时与恢复事件 |
| 网络会话 | ChatServer、ClientSession、SessionManager | TCP 接入、对象流、真实身份及在线状态 |
| 路由与处理器 | MessageRouter、QueuedChatHandler、DeliveryRequestHandler | 类型分派、身份/输入检查、提交后转发 |
| 业务与持久化 | GroupService、HistoryService、JdbcDeliveryStore | 权限、分页、事务、SQLite 读写 |

表 2-1 主要模块及职责

## 2.2 消息封装与继承结构

公共抽象类 ChatMessage 将 messageId、type、sender、timestamp 和 protocolVersion 封装为私有字段，具体消息类增加自己的目标和业务数据。这样既保留一致的网络封装，又避免为每一种功能复制身份和版本字段。图 2-2 选择私聊、群聊、历史请求说明继承关系；系统还有其他请求和响应 DTO。

![消息继承](assets/message-inheritance.png)

图 2-2 公共消息与具体消息的继承关系

对象实现 Serializable 后可由 ObjectOutputStream 写入网络流，并由对应输入流恢复。[1] 反序列化不会替应用完成业务校验，服务端另设置类型白名单、深度和数组上限，再核对字段、版本及类型对应关系。由客户端提交的 sender 仍不作为身份证明；真正调用者取自认证会话。

## 2.3 泛型接口与多态分派

处理器通过 MessageHandler<T extends ChatMessage> 统一定义调用入口。MessageRouter 注册类型、DTO Class<T> 和对应实现，在分派前检查消息类是否与枚举一致，然后调用具体处理器。接口使网络接收循环不必了解每一个业务类，泛型则把处理器与消息类型关联起来。以下为项目实际接口的核心定义。

```java
@FunctionalInterface
public interface MessageHandler<T extends ChatMessage> {
    void handle(ClientSession session, T message) throws ChatException;
}
```

仓储采用 Repository<T, ID> 描述保存、查找、更新和删除。JdbcUserRepository 与 MemoryUserRepository 等实现通过同一契约提供实际存储或测试行为；业务组合这些接口，不把 SQL 和控件逻辑混在一起。这里的多态体现在同一接口调用会执行实际对象的实现，而不只是使用继承语法。

```java
public interface Repository<T, ID> {
    T save(T entity) throws DatabaseOperationException;
    Optional<T> findById(ID id) throws DatabaseOperationException;
    List<T> findAll() throws DatabaseOperationException;
    T update(T entity) throws DatabaseOperationException;
    boolean delete(ID id) throws DatabaseOperationException;
}
```

## 2.4 集合 数据结构与并发协作

SessionManager 使用并发映射维护账号与活动连接；消息路由也以类型为键保存注册关系。客户端以消息 ID 为键合并同一会话中的消息，用集合判断是否接纳过某条投递，并用独立映射保存不同聊天对象的草稿。选用映射和集合是为了按身份/标识定位及去重；显示顺序仍按业务时间与 ID 排序，不能把哈希遍历顺序当作时间顺序。

ClientSession 为每条连接串行化 writeObject、reset 和 flush，防止群广播、心跳与业务回复并发写坏同一对象流。客户端由后台写线程管理输出，读取线程负责接收；文件工作逐块等待关联结果。对本机模型和 UI 的更新通过 EDT 交付，这与 Swing 对事件线程和后台任务的分工一致。[2]

请求与响应通过稳定请求 ID 关联。超时或断线时清理待处理调用，恢复后核对连接代次，避免旧页面或旧断线回调覆盖新会话。后台任务不无限积压文件分片，停止/关闭会释放相应连接和任务。

## 2.5 身份 权限与异常处理

建立 TCP 连接后还没有业务身份。密码或恢复证明通过验证后，SessionManager 才绑定账号和具体活动连接。处理器既取绑定账号，也检查该连接仍是当前会话；旧连接不能继续以相同账号提交请求。好友与群成员资格随后由业务层检查。

异常按边界处理：协议类/版本错误在接收和路由边界拒绝，未认证或权限不足返回相应业务结果，JDBC 失败由 DatabaseOperationException 等异常上交，网络错误触发幂等清理。界面获得可理解的提示，内部 SQL 与恢复令牌不发给用户。统一错误处理保留失败原因类别，而不是捕获所有异常后假装成功。

# 第三章 数据库设计

## 3.1 存储方案与访问边界

系统采用 SQLite 保存账号、群组、消息和相关状态，通过 JDBC 完成读写。SQLite 以文件形式运行，适合本课程设计的单服务端部署方式，不需要另行启动数据库服务。客户端只通过 Socket 发送请求，由服务端确认登录身份、检查业务权限后调用 Service 和 Repository；Swing 客户端不建立数据库连接，也不直接执行 SQL。

数据库初始化依据为项目根目录下的 sql/init.sql，默认运行库为 data/chat.db。DatabaseManager 将该相对路径解析为实际绝对路径，连接时启用 foreign_keys=ON，并设置 busy_timeout=5000。三人取得同一份源码后，可以各自生成运行数据库，无须修改个人电脑路径。Navicat 17 用于结构检查、只读查询和答辩展示，不是程序运行依赖。

SchemaInitializer 在事务内通过 IF NOT EXISTS 增建表与索引，正常初始化保留旧数据；既有字段变化仍需专门迁移，不由初始化自动完成。

系统当前包含十二张业务表、59 个字段和六个显式索引。sqlite_sequence 是 SQLite 维护的内部表，不计入业务表。用户、群组和消息构成核心关系，逐人接收记录用于离线补收；联系人、好友和阅读位置保存不同用户的会话状态；两种文件记录分别对应原实时传输与服务器保存附件。

## 3.2 实体及关系

图中箭头从被引用表指向引用表；线上的字段名是子表外键。关系标记左侧表示一条子表记录可关联的父记录数，右侧表示一条父记录可被多少子记录引用。例如 1 : 0..N 表示每条子记录必须有一个父记录，一个父记录可以有零到多条子记录。NULL 标注表示该字段可空，不表示该业务记录可以没有任何目标。以下三张分图按核心消息、社会关系与附件划分，完整字段列于附录 A。

![用户群组消息及接收记录](member-b/assets/er-core.png)

图 3-1 用户群组消息及接收记录关系

user.username 为唯一业务账号，其余表中的用户外键实际引用 username，而不是 user.id。用户与群之间通过 group_member 建立多对多关系，联合主键 (group_id, username) 防止重复成员。chat_group.owner_username 保存群主账号，群主身份与 OWNER 成员行由业务事务共同建立，外键本身不保证这两者相同。[3]

message 保存一份消息正文。私聊使用 receiver，群聊使用 group_id，CHECK 要求两个目标恰好一个非空。message_id 是稳定的消息标识；群消息不会为每个接收者重复保存正文，而是在 message_delivery 为每位接收成员建立一条状态记录。唯一键 (message_id, recipient_username) 避免同一条消息对同一人建立重复投递记录。

group_read_state 通过复合外键 (group_id, username) 引用 group_member，一名群成员最多有一条群阅读位置。退出群或解散群时，数据库级联清理相应阅读状态。message_delivery.sequence 是全局自增序号，跨账号与会话分配，不能用两个序号的差值表示某个群的未读条数。

![联系人好友申请与个人备注](member-b/assets/er-social.png)

图 3-2 联系人好友申请及个人备注关系

private_contact 保存本人保留的私聊对象和阅读位置；contact_note 保存本人对另一账号的备注。二者都以 (owner_username, peer_username) 为联合主键，备注属于查看者本人，不是被备注账号的公共昵称。friend_request 保存申请双方、状态和时间；friendship 保存有向好友关系。申请被接收者同意后，事务写入两个方向的好友关系。SQL 唯一键只能限制重复方向，互为好友的业务语义由 Java 层保证。

![原实时文件及服务器附件](member-b/assets/er-files.png)

图 3-3 原实时文件与服务器附件关系

file_record 保留原在线文件传输的状态及元数据，message_id 唯一引用 FILE_REQUEST 消息。attachment 记录服务器附件的上传者、私聊接收账号或群号、文件信息、发布状态和会话消息。STAGING 状态尚不关联消息；READY 状态必须关联消息，message_id 同时具有唯一约束。服务器附件字节保存在附件目录中，不将完整文件内容写入 SQLite，也不把原实时传输的 COMPLETED 改成服务器附件状态。

## 3.3 主要表及约束

表 3-1 当前十二表的主键及用途

| 表 | 主键与唯一关系 | 主要用途 |
| --- | --- | --- |
| user | id 自增；username 唯一 | 账号、昵称、密码摘要和随机盐 |
| chat_group | id 自增 | 群名、群主、创建时间 |
| group_member | (group_id, username) | 群成员、角色、加入时间 |
| message | message_id | 正文、发送者、会话目标、发送时间、接收标志 |
| message_delivery | sequence 自增；(message_id, recipient_username) 唯一 | 每位接收者的待补收和应用确认 |
| private_contact | (owner_username, peer_username) | 私聊联系人与本人阅读游标 |
| contact_note | (owner_username, peer_username) | 仅查看者可见的个人备注 |
| friendship | (owner_username, peer_username) | 两个方向共同表达互为好友 |
| friend_request | request_id；(sender, receiver) 唯一 | 好友申请与处理状态 |
| group_read_state | (group_id, username) | 本群成员的阅读游标 |
| file_record | transfer_id；message_id 唯一 | 原实时文件传输元数据及状态 |
| attachment | attachment_id；message_id 唯一且可空 | 服务器保存附件的准备与发布状态 |

完整字段、类型、默认值和复合外键见附录 A；建表约束同时保留在 init.sql 和字段字典中。

约束分为数据库约束与 Java 业务校验。SQL 约束处理账号唯一、成员联合主键、外键、目标互斥、状态取值等结构规则；服务层负责调用者身份、当前成员资格、群主权限、分页上限和状态跳转。message.type 与 file_record.status 的原 SQL CHECK 只要求非空，合法消息类型与文件状态由 Java 层约束；attachment.file_hash 的 SQL 只检查长度为 64，合法小写十六进制摘要由模型验证。这些规则由 SQL 结构约束与 Java 业务校验共同保证。

数据库的删除规则服务于关系一致性，不等于界面提供了所有删除操作。例如群删除级联成员与群消息，消息删除级联投递行及相关文件元数据；被消息引用的发送、接收账号采用限制删除规则。当前系统没有因此自动获得用户注销或任意删除消息的功能。

## 3.4 索引与初始化

六个显式索引分别支持群成员按账号查询、私聊历史、群历史、旧未接收私聊、逐人补收队列和接收方好友申请。idx_delivery_pending(recipient_username, state, sequence) 对应有界顺序扫描，唯一键产生的自动索引不计入这六项。


# 第四章 关键功能实现

## 4.1 注册登录与在线发现

注册请求先校验账号和昵称等输入，并依靠账号唯一约束防止重名。PasswordHasher 使用 Java 标准库的 PBKDF2WithHmacSHA256，产生 16 字节随机盐，以 120000 次迭代生成 256 位摘要；数据库保存编码后的摘要和盐，不保存明文密码。登录按原盐计算并校验，失败返回错误密码或重复在线等相应结果。密码摘要用于存储保护，不意味着 TCP 传输已经加密。

UDP 发现请求发送约定标记，服务器返回可达地址与 TCP 端口。监听全部网卡时，0.0.0.0 是绑定地址而不是客户端连接目标，发现响应需要给出实际可达地址。登录之后由服务器推送在线用户；掉线清理比较具体连接，避免旧连接的关闭移除恢复后的新身份。

## 4.2 私聊保存与接收确认

当前生产私聊和群聊入口为 QueuedChatHandler。私聊以当前登录账号重新构造可信发送者，校验目标、正文、好友资格以及附件引用合法性，再调用 DeliveryStore 保存正文与逐人记录。提交成功后尝试转发给在线接收者，并向发送端回显已保存的消息。对方离线时保留待接收记录，不因暂时没有 Socket 就丢弃已提交消息。

message_delivery 采用稳定消息 ID 与接收者唯一关系。网络可能导致补发或确认重试，接收端模型接纳并去重后才发送 ACK；Socket 写出成功不直接代表应用接收，更不代表人已阅读。打开会话后上报的阅读位置另行保存，不用 ACK 清空其他会话未读。

## 4.3 群管理与群消息事务

群管理提供建群、列出我的群、加入、成员列表、退出及群主解散。JdbcGroupRepository 的组合写入在写事务内检查成员、角色和数量，再修改记录。建群将群与 OWNER 成员共同提交；普通成员退群清理本人的队列和阅读状态，群主需使用解散操作。

群消息保存时，在同一事务内确认发送者资格、读取成员快照、插入正文和各接收成员的投递行。成员变动和消息提交据此按写事务顺序协调：若退出或解散先提交，后续无权限发送被拒绝；事务任一步失败不会留下只给一部分成员保存的队列。SQLite 支持多个读取事务，但同时只能有一个写事务，因此本方案优先保持课程部署规模下的一致性，不能宣称无限并发写入。[4]

## 4.4 历史分页与条件查找

主会话顶部按需加载更早消息，避免一次读入全部历史；单独查找用于组合日期、类型和关键词并定位回原消息。私聊查询范围是当前账号与指定联系人，群历史先核对当前成员资格。历史记录与日历匹配计数使用相同范围条件，表情分类只匹配合法完整标记，未知标签与混合正文仍归为文字。

游标由时间戳和消息 ID 组成。同一毫秒存在多条记录时，只比较时间会漏掉边界；因此向前查询同时比较 ID，按严格顺序取有限记录。下面给出其关键条件，具体查询还包含会话权限和筛选参数。

```sql
AND (sent_at < ? OR (sent_at = ? AND message_id < ?))
ORDER BY sent_at DESC, message_id DESC
LIMIT ?
```

数据库取出新到旧的一页后，整理为旧到新供界面显示。页面以消息 ID 去重，并在插入顶部时保持阅读锚点。搜索命中使用原消息标识定位与高亮，不复制成一条“新消息”；浏览旧记录也不等于读完随后到达的新消息。

## 4.5 桌面交互与图片表情

界面采用纸城邮局主题，将全局入口与当前会话操作分开。好友/群聊位于左侧导航；会话标题旁放查找记录，附件操作在输入区。账号、昵称和本人备注分别保留，显示优先采用备注，其次昵称和账号，避免离线时只剩账号或同名联系人混淆。

主窗口、群窗口和群列表以有描边的圆点提示未读，适应深浅背景。进入某个会话并上报有效阅读位置后清除对应提示；打开群列表不代表读完所有群。输入内容按会话保存，切换对象和短暂断线保留草稿。鼠标悬浮效果在离开时取消，键盘遍历仍保留可辨识的焦点，减少点击后边框残留带来的误解。

图片表情使用内置资源和版本化文本标记传输，服务端保存原文，私聊、群聊及历史共享解析与显示。客户端把磁盘和网络工作置于后台，在事件线程更新进度、错误及消息列表。最终界面图在 UI 定稿后补入，依次展示私聊、群聊与历史查找，采用真实连接的同一版本。

## 4.6 服务器附件上传与下载

新界面的常规文件入口使用服务器附件：发送者选择普通文件后，先检查大小并计算 SHA-256，再按最多 32 KiB 的数据块上传。服务端核对实际长度与摘要，验证目标权限，成功后将 READY、正文及逐人接收行放在同一 SQLite 事务发布。接收者可上线后点击附件卡片，自行选位置下载。

![附件处理流程](assets/attachment-publication.png)

图 4-1 附件准备 发布与下载流程

文件字节保存在 data/attachments/chat.db/ 中，SQLite 记录元信息。磁盘改名和数据库提交不是一个跨资源原子事务，目录独占锁与启动恢复用于清理遗留准备状态，保留有效已发布数据。下载逐块核对当前权限，接收端使用临时文件校验并以不覆盖方式保存；失败或取消只清理自己的临时内容。

原 FILE_* 在线实时机制及 file_record 仍保留兼容，其 COMPLETED 与新附件 READY 不能混用。新方案的“服务器已保存”表示上传发布成功，“下载完成”表示当前电脑校验落盘，不宣称对方或全群已经下载；本次不提供自动续传。

## 4.7 离线补收与独立阅读位置

DeliveryRequestHandler 从当前会话取得账号，只返回其有权接收的待投递页。第一次同步确定 throughSequence 上界，后续请求沿用上界、按序号向前推进，每批最多 50 条；期间较新的消息由后续同步处理。权限过滤在分页前完成，不让无权限记录占满一页。

ACK 幂等更新当前接收者自己的记录，重复请求不创建新正文或重复投递行。阅读序号还需属于该账号和会话，不能拿另一个群或用户的序号标记已读。全局 sequence 跨会话分配，只能用于定位和比较，不能将 latestSequence 与 readSequence 相减当作某群的未读条数。

## 4.8 心跳与自动重连

客户端每 15 秒通过原对象流发送心跳，服务器每 5 秒检查失联连接，连续 60 秒无有效活动则清理。客户端同样依据有效服务器消息判断超时，聊天等正常消息也刷新活动时间。静默断网可能到下一次检查才被发现，实测中需等待窗口实际出现重连提示。

![恢复状态](assets/session-recovery.png)

图 4-2 异常断线后的身份恢复与退出路径

持有有效恢复证明的客户端进入 RECONNECTING，按 1、2、4、8、15 秒间隔重试原服务器，之后封顶 15 秒。证明由服务端随机生成，双方只在内存中使用，服务端保存摘要，默认有效期 30 分钟，恢复成功后延长。它不能挤掉后来通过密码建立的新登录，也不能被用于另一账号。

恢复成功后刷新联系人、群和待接收数据，复用窗口与草稿；旧连接代次的页面、回调和排队正文被隔离，不自动重放文件或结果未知操作。主动退出或停止重连会清除客户端证明。服务端重启或证明失效后需要密码重新登录，同账号可保留会话草稿，切换账号则清理前一人的内存内容。

# 第五章 系统测试与结果

## 5.1 测试环境与策略

测试同时覆盖方法级规则、真实 JDBC、正式服务器入口与 Swing 模型。数据库测试使用临时库，网络测试使用系统分配的随机端口，文件检查使用临时目录；避免在自动回归中修改实际聊天库或占用正式服务端。JUnit 5 的断言、参数化与临时目录机制用于组织正反例和隔离数据。[5]

| 环境 | 作用 | 已记录结果 |
| --- | --- | --- |
| Windows 与 JDK 17 | 本地构建及真实窗口相关检查 | 533 项完整通过；最后圆点调整另有 26 项相关检查 |
| GitHub Actions Ubuntu 与 JDK 17 | 完整持续构建 | B 代码 4fe79e1 共 535 项，533 通过、2 项窗口检查因 headless 跳过 |
| 两台 Windows 电脑与 Eclipse | 实际局域网通信和断网恢复 | 2026-11-08 用户确认免密码恢复、草稿保留及私聊/群聊各补收一次 |

表 5-1 测试环境及已记录的验证范围

上述数字属于不同阶段和环境，不能相加，也不把跳过的窗口检查计为通过。B 新回归纳入统一分支后，A 本地执行 10 项相关数据库检查全部通过。各阶段保留对应构建记录。

## 5.2 代表性测试用例

| 场景与输入 | 预期行为 | 验证方式与结果 |
| --- | --- | --- |
| 错误密码或账号重复在线 | 拒绝进入另一身份会话并提示原因 | 正式认证测试与用户反馈通过 |
| 客户端伪造 sender | 使用真实会话账号，不能冒充其他人 | 正式入口身份检查通过 |
| 非成员访问群或已解散群 | 拒绝发送/历史，不返回无权数据 | 权限回归与三人群验收反馈通过 |
| 同毫秒多条历史、连续翻页 | 按时间与 ID 边界取页，不重复漏取 | 历史/JDBC 回归通过；本地分页 30→34 有人工反馈 |
| 新旧合法表情与未知标记 | 合法完整标记为表情，未知或混合内容为文字 | JdbcStickerHistoryTest 私聊/群聊及日历检查通过 |
| READY 更新处注入失败 | 正文、全体接收行与发布状态回滚 | JdbcLatestPersistenceTest 通过 |
| 好友同意的第二方向写入失败 | 双向关系和联系人一起回滚，申请仍可处理 | JdbcLatestPersistenceTest 通过 |
| 重复 ACK 并重新打开数据库 | 原接收记录保留，ACK 不自动已读 | JdbcRecoveryAuditTest 及跨功能回归通过 |
| 插入其他会话的投递序号 | 目标会话未读不按全局序号差计算 | 临时 SQLite 回归通过 |
| 私聊/群聊服务器附件 | 校验大小/摘要，按权限下载，拒绝覆盖已有目标 | 真实客户端、服务器、磁盘集成检查通过 |
| 过期证明或服务端生命周期更换 | 停止自动认证并要求密码登录 | RecoveryExpiryTest 通过 |
| 两台电脑关闭接收端 Wi-Fi | 恢复后免输密码、草稿保留、新消息各显示一次 | 用户按步骤实际执行并确认通过 |

表 5-2 代表用例的输入 预期与已有结果

用例同时检查失败后的状态。例如附件发布处建立临时触发器制造错误后，除判断抛出异常外，还查询正文、所有接收行及 READY 是否一起回滚；撤销触发器后再验证重试。好友同意测试也检查双向关系和申请状态，避免只验证返回值。

## 5.3 多机验收与数据核对

此前已经收到双向私聊、三人群聊、历史分页、表情重登录显示以及原实时空文件/10 MiB 等现场结果。2026 年 11 月 8 日，接收端保留未发送草稿并关闭自身 Wi-Fi，出现自动重连提示后，发送端发送唯一标记的私聊和群聊；恢复网络后，用户确认免输密码、草稿仍在，两条消息各显示一次。该结论对应本轮操作，不扩大成文件续传或全部可选异常已经验证。

Navicat 仅打开 ServerMain 打印的同一数据库文件，重新执行只读查询观察记录。check-recovery.sql 可展示 PENDING/ACKNOWLEDGED、确认时间及独立 read_sequence；相同 UUID/sequence 不因补收重建。数据库中只有一条记录不能单独证明客户端没有重复显示，需结合界面反馈。实际 Navicat 截图在最终采集时补入，不用内存测试库冒充现场。

## 5.4 联调问题与修复

Eclipse 曾出现运行 JDK 17 而编译库仍为旧版本，导致 HexFormat 无法解析。修复时分别核对项目库、编译设置和运行 JRE，并刷新重建；只改变运行配置不能自动解决编译错误。重复启动 ServerMain 则会占用同一 TCP 端口，通过停止原服务器后保留一个实例解决。

网络联调还出现能 ping 通但 TCP 5050 不可达，需检查端口和可互通网络。平台回归中，对端关闭有时表现为 EOFException，有时为 SocketException；保留协议错误码与关闭状态断言，仅兼容最终关闭形式，读超时仍属失败。界面历史窗口局部重绘曾擦除其他区域，修复后增加脏区像素检查；新好友窗口与自动恢复生命周期整合时，短暂断线改为隐藏而非永久销毁。

## 5.5 结果与适用范围

现有结果说明核心交流、持久化、权限和恢复流程在已执行场景中达到预期。尚未进行生产级负载测量，也不把旧实时文件的现场结果当作每一种新附件界面都已人工覆盖。后续 UI 调整只检查受影响的入口、绘制和操作；最终截图、PPT 与交付目录启动仍需统一，不为收尾重复全部旧测试。

# 第六章 总结与成员分工

## 6.1 工作总结

本项目完成了网络接入、身份管理、持久化和桌面交互的聊天系统。消息继承与封装、泛型接口、集合、多线程和异常机制分别承担明确职责；通过保存后转发、逐人确认及界面去重，连接能力扩展为有状态的业务流程。开发与联调也说明，各模块分别运行成功后仍需核对正式组装及生命周期。

当前系统面向单服务端局域网，仍有无 TLS、不自动续传及未做生产负载测量等限制。后续扩大规模应依据实际负载评估存储和传输保护；本次以已完成能力和已有证据作为结果范围。

## 6.2 成员分工与实现体会

| 成员 | 主要工作 | 重点实现 |
| --- | --- | --- |
| A | 框架、协议、网络会话、正式接线、心跳恢复及多机整合 | 真实身份、旧回调隔离、保存后转发 |
| B | 数据模型、JDBC/内存仓储、业务、分页/投递、数据库回归 | 群快照事务、ACK/阅读隔离、回滚与游标 |
| C | Swing 邮局界面、网关交互、表情/历史/好友/群及附件卡片 | EDT、草稿、去重、入口与局部重绘 |

表 6-1 三人分工与重点实现

A 将身份校验和业务入口统一到真实服务器，处理了断线清理与新会话恢复之间的竞争，避免把连接成功等同于登录成功。B 通过失败注入、重开库和分页边界验证组合事务，保持确认和阅读独立。C 把异步请求与会话模型转为可操作的桌面流程，关注草稿、提示和绘制状态。后期好友、附件和恢复由团队共同整合，不将全部同目录代码归为个人独立成果。

# 参考文献

[1] Oracle. Java Platform Standard Edition 17 API Specification ObjectOutputStream[EB/OL]. [2026-11-08]. https://docs.oracle.com/en/java/javase/17/docs/api/java.base/java/io/ObjectOutputStream.html.

[2] Oracle. The Java Tutorials Concurrency in Swing[EB/OL]. [2026-11-08]. https://docs.oracle.com/javase/tutorial/uiswing/concurrency/index.html.

[3] SQLite. SQLite Foreign Key Support[EB/OL]. [2026-11-08]. https://www.sqlite.org/foreignkeys.html.

[4] SQLite. Transaction[EB/OL]. [2026-11-08]. https://www.sqlite.org/lang_transaction.html.

[5] JUnit Team. JUnit 5 User Guide Version 5.11.4[EB/OL]. [2026-11-08]. https://docs.junit.org/5.11.4/user-guide/index.html.

# 附录 A 数据库完整字段清单

以下十二表共 59 个字段，依据当前 init.sql 在内存 SQLite 初始化后核对。显式 NOT NULL 记录 SQL 声明，不将 INTEGER PRIMARY KEY 或 Java 模型校验自动写成该列的显式声明。复合主键序号与外键应结合正文中的关系图阅读。

表 A-1 user 用户账号

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| id | INTEGER | 1 | 未显式声明 | — | — |
| username | TEXT | — | 是 | — | — |
| password_hash | TEXT | — | 是 | — | — |
| password_salt | TEXT | — | 是 | — | — |
| nickname | TEXT | — | 是 | — | — |
| created_at | INTEGER | — | 是 | — | — |

表 A-2 chat_group 群组

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| id | INTEGER | 1 | 未显式声明 | — | — |
| name | TEXT | — | 是 | — | — |
| owner_username | TEXT | — | 是 | — | user.username |
| created_at | INTEGER | — | 是 | — | — |

表 A-3 group_member 群成员

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| group_id | INTEGER | 1 | 是 | — | chat_group.id |
| username | TEXT | 2 | 是 | — | user.username |
| role | TEXT | — | 是 | — | — |
| joined_at | INTEGER | — | 是 | — | — |

表 A-4 message 会话消息

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| message_id | TEXT | 1 | 未显式声明 | — | — |
| sender | TEXT | — | 是 | — | user.username |
| receiver | TEXT | — | 未显式声明 | — | user.username |
| group_id | INTEGER | — | 未显式声明 | — | chat_group.id |
| type | TEXT | — | 是 | — | — |
| content | TEXT | — | 是 | — | — |
| sent_at | INTEGER | — | 是 | — | — |
| delivered | INTEGER | — | 是 | 0 | — |

表 A-5 file_record 原实时文件传输记录

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| transfer_id | TEXT | 1 | 未显式声明 | — | — |
| message_id | TEXT | — | 是 | — | message.message_id |
| file_name | TEXT | — | 是 | — | — |
| file_size | INTEGER | — | 是 | — | — |
| file_hash | TEXT | — | 是 | — | — |
| storage_path | TEXT | — | 是 | — | — |
| status | TEXT | — | 是 | — | — |

表 A-6 message_delivery 逐人接收确认

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| sequence | INTEGER | 1 | 未显式声明 | — | — |
| message_id | TEXT | — | 是 | — | message.message_id |
| recipient_username | TEXT | — | 是 | — | user.username |
| state | TEXT | — | 是 | 'PENDING' | — |
| acknowledged_at | INTEGER | — | 未显式声明 | — | — |

表 A-7 private_contact 私聊联系人与阅读位置

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| owner_username | TEXT | 1 | 是 | — | user.username |
| peer_username | TEXT | 2 | 是 | — | user.username |
| read_sequence | INTEGER | — | 是 | 0 | — |

表 A-8 contact_note 个人备注

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| owner_username | TEXT | 1 | 是 | — | user.username |
| peer_username | TEXT | 2 | 是 | — | user.username |
| remark | TEXT | — | 是 | — | — |

表 A-9 friendship 好友关系

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| owner_username | TEXT | 1 | 是 | — | user.username |
| peer_username | TEXT | 2 | 是 | — | user.username |

表 A-10 friend_request 好友申请

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| request_id | TEXT | 1 | 未显式声明 | — | — |
| sender | TEXT | — | 是 | — | user.username |
| receiver | TEXT | — | 是 | — | user.username |
| state | TEXT | — | 是 | — | — |
| created_at | INTEGER | — | 是 | — | — |

表 A-11 group_read_state 群阅读位置

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| group_id | INTEGER | 1 | 是 | — | group_member.group_id |
| username | TEXT | 2 | 是 | — | group_member.username |
| read_sequence | INTEGER | — | 是 | 0 | — |

(group_id, username) 共同引用 group_member 的同名联合主键，不是两个独立外键。

表 A-12 attachment 服务器附件元数据

| 字段 | 类型 | 主键序号 | NOT NULL | 默认值 | 引用字段 |
| --- | --- | --- | --- | --- | --- |
| attachment_id | TEXT | 1 | 未显式声明 | — | — |
| owner_username | TEXT | — | 是 | — | user.username |
| peer_username | TEXT | — | 未显式声明 | — | user.username |
| group_id | INTEGER | — | 未显式声明 | — | chat_group.id |
| file_name | TEXT | — | 是 | — | — |
| file_size | INTEGER | — | 是 | — | — |
| file_hash | TEXT | — | 是 | — | — |
| state | TEXT | — | 是 | — | — |
| message_id | TEXT | — | 未显式声明 | — | message.message_id |

# 附录 B 运行与材料说明

## B.1 环境与启动

使用 JDK 17、Maven 3.9.x 和 UTF-8。工作目录是包含 pom.xml、src 和 sql 的项目根目录；初次构建执行 mvn verify。默认库为 data/chat.db，上传附件在 data/attachments/chat.db/，Navicat 不作为运行依赖。

服务器入口为 com.team.chat.server.ServerMain；客户端入口为 com.team.chat.client.ClientMain，真实模式的 Program arguments 为 --real。本机连接 127.0.0.1:5050，其他电脑填写服务器当前 WLAN IPv4:5050，UDP 自动发现使用 5051。一个服务器保持运行，两端使用不同账号。

Eclipse 更新后先关闭旧客户端并停止旧服务器，选项目按 F5，Project → Clean 只选择聊天项目，构建结束后重启。旧 Eclipse 的编译级别、项目库与运行 JRE 需分别核对 JDK 17，不忽略编译错误运行。服务器重启或恢复凭证失效后重新输入密码。

## B.2 源码与数据归档

交付源码保留 pom.xml、src/main/java、src/main/resources、src/test/java、sql 和必要说明。当前 Maven 普通 JAR 未内置全部依赖；正式运行包在界面定稿后统一。完整备份先停止服务器，再同时保留数据库与对应附件目录。个人账号库、真实聊天记录、上传附件和下载文件不混入公共源码。

本轮主源码统计为 192 个 Java 文件、12576 物理行及 11849 非空行，测试源码为 100 个 Java 文件。该口径不含第三方库与图片，非空行并非教师有效代码行数的同义词；代码结构与实际应用应结合各章节和源码判断。完整字段字典、ER 图源、测试与运行文档随项目材料保存。
