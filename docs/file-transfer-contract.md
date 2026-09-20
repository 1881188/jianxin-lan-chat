# 文件传输第一轮契约与任务清单

状态：2026-09-20 代码与原始交接材料核对后的设计草案，尚未实现文件传输功能，也未得到 B/C 接口确认。开发基线 codex/history-integration。跨电脑历史查询独立保留待验收，不阻止本轮接口讨论。

## 范围与已有实现

首轮支持在线用户之间的单文件传输、接受/拒绝、分片、进度、SHA-256 完整性校验、状态入库及断线清理。沿用 TCP 5050 的认证连接，文件字节不放进 SQLite；不包含群文件、离线文件、断点续传或自动重试。原方案已明确 32 KiB 分片及小写 SHA-256。

已有 FileMessage(type,sender,receiver,transferId,fileName,fileSize,fileHash,chunkIndex,data)，五种 FILE_* 类型、FileRecord、file_record 表、MessageService.saveFileRecord 和仓储状态更新。C 有 requestFile/acceptFile/rejectFile，但仍是未开放占位；无服务端文件处理器。FileMessage 缺少保留消息 ID 的 sender 替换方法。

拟采用的首轮资源限制（实施默认值，非原题硬性指标）：单文件最大 10 MiB，最大分片 32768 字节；每账号同时参与最多 1 个传输，全服最多 8 个；请求等待 60 秒、数据/最终确认空闲 30 秒。总超时及队列上限需写成公共配置并测试，不能无限等待。支持零字节文件：没有 DATA，直接进入完成校验。

## 参与者和元数据规则

transferId 是一轮传输的 UUID，所有事件沿用它；每个报文另有自己的 messageId。FILE_REQUEST 的 messageId 作为 file_record.message_id，对应 message 表的 FILE_REQUEST 记录。A 以认证会话确定实际操作者；不得信任 sender。后续请求必须来自该传输最初绑定的具体会话，不能仅凭同名重新登录接管。

数据/请求从发送者发向接收者；ACCEPT、REJECT、完成确认从接收者发向原发送者。每个报文 sender 为实际操作者、receiver 为对方，原始双方另存于服务端状态。fileName/size/hash 在所有报文中与初始值一致，不接受中途替换；业务终态报文由 SERVER 发出。

fileName 只允许基本文件名，禁止路径分隔符、绝对路径、盘符、..、NUL 和控制字符；不能根据远端路径写文件。实际目标由接收方选择，先写临时 .part 文件；重名不能静默覆盖。

## 状态及协议顺序

1. FILE_REQUEST：空 data、chunkIndex=0、有效大小与 64 位小写 SHA-256。A 校验双方在线、资源限制、元数据，再通过 B 事务保存 message + file_record，状态 REQUESTED，随后转发请求。重复 transferId 拒绝，不建第二份记录。
2. 接收者 FILE_ACCEPT：准备好本地暂存后发出；A 确认确为目标会话且状态 REQUESTED，更新 TRANSFERRING 后转发给发送者。FILE_REJECT 仅在 REQUESTED 状态有效，入库 REJECTED 并通知双方，不接收数据。
3. FILE_DATA：只允许原发送者在 TRANSFERRING 发送。索引从 0 连续递增，非末片恰为 32768 字节；末片长度等于剩余字节。累计不能超过 fileSize；重复、乱序、越界均终止为 FAILED，不做自动重传。A 和 C 接收方都校验索引/长度；A 流式计算 SHA-256，不整体缓存文件。
4. 发送者 FILE_COMPLETE：空 data，chunkIndex 为已发送分片总数（零字节为 0）。A 核对累计大小与 SHA-256，进入 VERIFYING，并将结束信号转给接收方。这个事件只是“发送结束”，不能当作最终成功。
5. 接收者写完临时文件并核对大小/SHA-256、安全落盘后，回复 FILE_COMPLETE 确认；A 仅在 VERIFYING 状态接受它，调用 B 将记录变为 COMPLETED。B 更新成功后，A 通知双方最终成功。若磁盘已保存但数据库最终更新失败，必须提示“文件可能已保存，状态未确认”，不自动重新发送。
6. 拒绝、超时、断线、读取/写入/校验失败进入终态；关闭文件句柄、删除未完成的临时文件、释放内存和资源配额。重登不得接管已失败的旧 transferId。服务器重启时 B 将遗留 REQUESTED/TRANSFERRING/VERIFYING 标为 FAILED，不伪装恢复传输。

服务器每传输串行更新状态，终态只进入一次；不在全局锁中执行 Socket/数据库 I/O。C 后台读取文件并有界分批提交到写线程，不把全部分片一次性塞入无界队列，允许聊天消息穿插。慢接收端不得无限占用发送线程：A 后续实现有界输出与超时断开，并测试回收行为。

## 必需的公共协议补充（由 A 发布后再使用）

现有通用 ERROR 没有 transferId，无法可靠驱动文件 UI。拟新增 FILE_STATUS 与 FileStatusMessage：transferId、原发送者/接收者、status、code、message。服务器通知时 sender=SERVER；状态至少含 REQUESTED、TRANSFERRING、VERIFYING、COMPLETED、REJECTED、FAILED。该响应不广播给无关用户。

拟新增 FILE_ABORT：参与者在准备、读取、写入、校验失败或主动取消时提交，仅针对自己当前参与的 transferId；终态由服务器统一返回 FILE_STATUS。禁止客户端伪造 FILE_STATUS。

FileMessage 增加完整字段构造和 withSender，保留旧构造、messageId 与时间。新状态类与类型必须同时更新白名单、类型映射、路由和双方客户端分发。同版本统一升级，不承诺旧程序识别新增消息类型。本文件只定义计划，没有已存在的新 API 可调用。

## B：可准备的业务接口与事务

拟提供 FileTransferService（方法名可协商）：createTransfer(authenticatedRequest,logicalStoragePath)、transition(transferId,expectedStatus,nextStatus)、findTransfer(transferId)、failIncompleteTransfers()。

- createTransfer 将 FILE_REQUEST 的 MessageRecord 与 FileRecord 原子保存；任一失败全部回滚。
- transition 做条件状态更新并返回结果，避免重复完成、拒绝后继续或并发覆盖终态；不能沿用无条件 updateFileStatus 当最终状态机。
- file_record.storage_path 表示接收端逻辑相对目标提示，非服务器本地文件的存在证明。建议 data/files/<receiver>/<transferId>/<safeName>，C 默认目录按此布局，但用户选择自定义路径不得把个人绝对路径发到服务器。若表字段必须代表实际文件路径，需 B/C 提出迁移方案后再落实，不能填一个服务器不存在的路径并宣称已保存。
- COMPLETED 以接收端确认且数据库更新成功为准；文件字节永不写数据库，文本历史继续排除文件记录。
- 补充事务回滚、重复 ID、非法状态转换、并发终态、重启遗留状态清理和 SQLite/内存一致性测试。

## C：可准备的客户端工作

文件选择、文件名/大小/发送状态面板、接受/拒绝、保存位置及进度。文件摘要与读写都在后台，UI 回调走 EDT。增加独立文件状态回调，不使用聊天已送达文案；onFileProgress 表示本地传输字节，不代表对方成功保存。接收方未确认前只能显示“等待校验确认”。

requestFile 需要让 UI 尽早取得 transferId；建议由请求入口返回 ID 或增加准备请求对象，具体签名与 A 核对。cancel/abort 与新状态回调采用兼容方法扩展。不要自行复制公共 DTO。Mock 的模拟传输必须明确标注。

接收端临时文件命名绑定 transferId，目标路径由用户选择并规范化；失败时只清理本次临时文件，不删除现有目标文件。大小/hash 不匹配不改名为最终文件。断线或关闭释放后台任务和文件流；不能卡住 EDT。

## A：实施顺序

先发布公共 DTO、常量、校验和测试 → 实现每传输状态机、鉴权、分片/摘要核验、超时及有界资源回收 → 接入 B 的事务服务 → 与 C 联调生产入口。当前核心处理仍是待开发，不能让启动日志提前宣称文件功能可用。

## 验收清单

零字节、1 字节、32 KiB、32 KiB+1、上限文件；超过上限拒绝；双方 SHA-256 相同；拒绝、非参与者注入、重复/乱序分片、大小/hash 不符、读取失败/磁盘失败、传输中断线、重启遗留状态、重复终态与数据库异常；传输时聊天仍响应；临时文件和配额最终释放。先用隔离临时目录/数据库自动化，再做双方多机 UI 验收。

## 当前其他待办

历史查询跨电脑验收未完成；动态群管理、离线消息投递、心跳清理策略、最终整合到 develop/main、打包与课程报告仍需按原任务要求逐项核对，不能因固定群和历史可用就算整套系统完成。


## 2026-09-20 公共协议首批实现（codex/file-transfer-protocol）

本节更新上文的“拟新增”说明：已提供 FileTransferStatus、FileStatusMessage、FileAbortMessage、FileMessage 完整构造与 withSender，以及 FileTransferPolicy.validate(FileMessage)。旧构造保留。新增类型已加入序列化白名单、类型映射和认证方向检查。

调用方式：

```java
FileMessage trusted = incoming.withSender(sessionUsername);
FileTransferPolicy.validate(trusted);
FileAbortMessage abort = new FileAbortMessage(username, transferId, "用户取消");
FileStatusMessage result = new FileStatusMessage(transferId, originalSender, receiver,
        FileTransferStatus.COMPLETED, ErrorCode.OK, "接收方已确认保存");
```

FILE_STATUS 仅允许服务端发送；originalSender/receiver 始终为最初发起方/接收方。FAILED 必须配非 OK 错误码，其余状态（包括正常拒绝 REJECTED）配 OK。message 最长 256 字符，取消 reason 为 1～256 字符。FILE_ABORT 需要登录，后续处理器还必须核对参与者和绑定会话。

静态策略限制文件 10 MiB、基本文件名 255 字符、小写 SHA-256，以及 DATA 长度/索引与 COMPLETE 分片总数。策略必须在处理器替换真实 sender 后调用；当前仍保留旧 FileMessage 的传输层基本检查，尚未启用严格业务校验。超时/并发常量只是供后续实现使用，目前不代表已执行资源管控。

B 可使用状态枚举名称存储状态，继续完成创建事务、条件状态更新和启动失败清理。C 可使用这些 DTO 准备收发和 UI；ChatClient 的 FILE_STATUS 回调分发、FILE_ABORT 发送入口和实际磁盘处理仍待 C 接入。A 后续完成状态机、流式校验、限流超时及正式接线。当前生产服务器尚未注册文件处理器，不能进行真实文件收发验收。双方静态检查不能替代累计字节、顺序、元数据一致性、实际 SHA-256 和落盘安全校验。


## A 服务端核心第二批（codex/file-transfer-server）

新增 `server.transfer.FileTransferState` 与 `FileTransferRegistry`。这是可独立测试的内存核心，尚未注册到生产服务器，不能据此宣称 Socket 文件转发完成。

- `FileTransferState` 绑定发起方和接收方的具体连接对象；实际接线必须传入原始 ClientSession，不能传用户名或客户端自报的标识。所有状态操作串行化，但内部无 Socket/数据库 I/O。
- `receive(connection, frame)` 使用绑定身份替换 sender，验证角色、元数据、分片顺序和长度，流式计算 SHA-256，不保留整个文件。外部连接无权取消或修改此传输；原参与者提交非法帧使本轮失败。
- 发送者 COMPLETE 通过大小/hash 校验后进入 VERIFYING；接收者 COMPLETE 仅设置 receiverConfirmed。B 持久化 COMPLETED 成功后，调用方才能执行 `commitCompleted()` 并通知成功。数据库失败调用 `fail`，不能提前显示成功。
- `expire()` 使用注入的单调时钟：请求 60 秒、数据及确认空闲 30 秒，总时限新增 10 分钟。后续接线必须周期调用；目前不是运行中的定时清理器。
- `abort`、`disconnected`、`fail` 只首次进入失败终态有效，不改写已完成或已拒绝结果。
- `FileTransferRegistry.reserve` 限制双方账号各参与最多 1 个，全服最多 8 个。`release(id, expectedState)` 必须用于终态且匹配原实例，避免旧清理误删新登记；先记录终态再释放。历史 transferId 防重由 B 的持久层负责，本登记表仅保留活跃传输。

后续 A 必须补齐：正式消息处理器、B 事务适配、每传输外层串行编排（含状态更新/入库/转发顺序）、周期超时、断线回调、慢接收端的有界输出/写超时，以及配额释放。不能将核心方法各自同步视为整个数据库和网络流程已具备原子性。B 接口失败和终态持久化失败也必须释放运行资源并留待重启清理，不能无限占用配额。

B/C 可继续使用上一批公共协议，不依赖这些 A 内部类。跨电脑历史验收及文件真实收发验收仍待执行。


## A 转发与定时清理第三批（codex/file-transfer-server）

新增 `FileTransferCoordinator` 与对接端口 `FileTransferStore`。协调器可通过 `register(router)` 注册五种 FileMessage 和 FILE_ABORT，已用真实回环 Socket 测试；ServerApplication/ServerMain 仍未启用它，正式 SQLite 适配和 C 文件界面尚未集成。

B 的适配端口只要求：

```java
void create(FileMessage authenticatedRequest) throws Exception;
boolean transition(String transferId, FileTransferStatus expected,
                   FileTransferStatus next) throws Exception;
```

create 必须事务保存消息与文件记录，并由唯一键拒绝任何历史 transferId 重用；transition 为条件更新，冲突返回 false。B 无需修改自身服务签名，A 可以编写小的适配类调用它。create/transition 必须在有限时间内返回或抛错，SQLite 锁等待不能无限；本协调器不提供任意数据库调用的强制终止。B 的启动遗留记录清理仍在正式装配前执行。

协调器以 SessionManager 中的实际登录连接鉴权，再由状态机替换 sender。每传输锁覆盖校验、事务更新及转发次序；先入库 REQUESTED 再通知/转发请求，先入库 TRANSFERRING 再转发接受，先入库 VERIFYING 再转发发送结束，接收方确认后先入库 COMPLETED 再通知成功。完成通知发送失败不将数据库的 COMPLETED 改写为 FAILED。

无关连接、未知 ID、重复活跃请求及配额冲突返回通用 ERROR，不泄露另一个传输的参与者；已登记的失败返回关联 transferId 的 FILE_STATUS。客户端需保留对通用 ERROR 的处理，不能假定每个非法请求都有状态事件。数据库异常不返回 SQL 或文件系统细节。终态持久化失败仍释放运行配额并记录警告，遗留记录由 B 的重启清理处理。

转发逐片同步执行，最多保留正在处理的分片，通过 TCP 反压限制发送速率，不建立文件分片无界队列。每次写入（含等待共享发送锁）设置 5 秒截止，超时关闭目标连接；超时任务取消后及时移出队列。250 毫秒扫描器只提交清理工作，清理任务按传输合并，最多 8 个线程/8 个排队任务，慢接收端通知不占用扫描线程。连接关闭后周期检测失败，空闲/总时限使用单调时钟。繁忙传输锁不阻塞扫描，由下一轮处理；数据库调用仍必须按前述要求有界。

正式装配待办：构造 B 的适配器、执行启动遗留清理、创建并注册协调器、在服务器关闭时调用协调器 close，并等待所有服务器接收工作线程退出。close 会关闭正在传输的双方连接以解除写阻塞。不得只创建协调器却遗漏关闭，也不得用测试 Store 启动正式服务器。

本轮自动测试覆盖认证后的真实分片转发、零字节、接收确认前不完成、拒绝/取消、无关用户注入、无流量超时、连接关闭、慢接收端、摘要不符、创建事务失败、接受状态入库失败、最终状态入库失败和失败记录无法落库时释放配额。测试存储是故障注入替身，不是 SQLite 验收；C 的真实磁盘保存、同时聊天响应和多机传输仍需联合测试。
