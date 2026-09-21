# C 文件收发对接

开发分支：`feat/client-file-transfer`。基于 A 的 `codex/file-transfer-server`（`1965d44`），包含此前历史消息客户端。正式服务器仍需接入 B 的文件事务实现并完成联合验收。

## 已完成

- `ChatClient` 通过原认证 Socket 收发 FILE_REQUEST / ACCEPT / REJECT / DATA / COMPLETE / STATUS，取消发送 FILE_ABORT；客户端不访问 SQLite。
- `ClientFileTransfers` 管理单个活跃传输。磁盘操作在专用后台线程执行，接收队列最多 64 项；队列满时关闭连接并清理，避免内存无界增长。逐片等候共享 writer 的写入结果，再发送下一片，避免文件任务堆满聊天发送队列；单次写入等待上限 5 秒。
- 复用公共 10 MiB、32 KiB、60 秒等待、30 秒空闲、10 分钟总时限。支持零字节文件。发送前计算 SHA-256，接收时校验元数据、顺序、每片长度、累计大小和摘要。
- 接收方先创建同目录、绑定本次传输标识的 `.part` 临时文件，再接受。文件名只作显示信息，保存路径由用户选择，不覆盖已有文件，错误/取消/断线只清理本次临时文件。
- 接收方完成保存后发送 COMPLETE 确认；双方仅在服务器 FILE_STATUS=COMPLETED 时显示成功。已经保存但最终确认失败时保留文件，提示状态未确认，不自动重试。
- 浅紫色文件窗口：选择接收账号和文件、接受并选择保存位置、拒绝、进度、取消、保存位置、最近 50 条本次登录会话记录。隐藏窗口不停止任务，退出登录清理任务。Mock 模式明确禁用真实收发。

## 客户端接口

原有 `requestFile(receiver, path)`、`acceptFile(id, path)`、`rejectFile(id)` 已接通，新增 `cancelFile(id)`。

`ClientEventListener.onFileTransferUpdated(FileTransferUpdate)` 是仅供本地 UI 使用的不可变快照，通过 EDT 分发，包含方向、对方账号、文件名、字节进度、阶段、说明和接收保存位置。不是新增网络 DTO，不需要 B 依赖客户端类。

通用 ERROR 仍由主窗口显示。由于 A 的未知 ID/配额/未注册路由等通用错误没有 transferId，客户端不将无关错误猜测关联到正在传输的文件；用户可取消，等待状态也有超时。正式服务器未装配文件路由时不能用于文件验收。

## 验证与复现

JDK 17，`mvn -B -ntp verify`。本机使用已有 Maven 离线缓存，`mvn -o -B -ntp verify`：212 项通过，其中新增 C 文件测试 26 项。

- 磁盘及真实 Socket 测试覆盖 0、1、32768、32769、10485760 字节。
- 覆盖拒绝、取消后重试、已有目标文件和落盘时重名冲突、源文件修改、摘要失败、乱序/短分片、提前完成通知、元数据变化、接收中取消/断线后临时文件清理、最终数据库确认失败保留文件、邀请/取消期间继续聊天。
- Socket 测试使用真实 `ChatClient`、A 的 `ChatServer` / `FileTransferCoordinator` 和故障注入内存 Store。不是生产 SQLite 文件事务测试，也不是跨电脑验收。
- 修正 A 原有 `ChatServerTest.malformedObjectDoesNotStopOtherConnections` 的 Windows 断线时序：非法对象可在发送 reset/flush 时就被服务器断开；仍检查坏连接关闭、健康连接继续响应。未修改服务端生产代码。
- 已操作两个本机 UI 窗口完成中文文件选择、接受保存及双方完成显示。

可视化本机联调入口位于测试目录：先 `mvn -DskipTests test-compile`，再运行 `com.team.chat.client.ui.FileTransferPreview`（classpath 为 `target/classes;target/test-classes`）。它只绑定回环地址与随机端口，自动连接 `alice_preview` / `bob_preview` 两个临时账号，使用内存 Store。不可用于正式部署。两个窗口全部关闭后退出。

## B 仍需交付

1. 文件请求对应 message 与 file_record 的单事务创建，transferId 唯一约束和重复保护。
2. 按 expected → next 条件更新状态，冲突返回 false；数据库失败不得当作成功。
3. 启动时将未完成遗留记录清理为失败；SQLite 锁等待有界。
4. 提供业务接口/分支及事务回滚、状态冲突、重启清理测试，供 A 适配 FileTransferStore。

## A 仍需交付

1. 用 B 的正式业务实现适配 FileTransferStore，启动时完成遗留记录清理。
2. 在 ServerApplication / ServerMain 正式构造、注册文件协调器，服务器关闭时关闭协调器并等待接收线程退出。不能使用测试 Store。
3. 整合本分支后完成生产 SQLite + 客户端联调，核对失败状态和资源回收。

最后三人同一局域网验收：双向文件传输、边传边聊、拒绝/取消、断网与重连、空文件/最大文件、文件摘要一致、SQLite 状态及重启清理，并补做历史消息跨电脑查询/分页/去重。当前不在 A 的局域网不影响上述本机开发与自动测试。
