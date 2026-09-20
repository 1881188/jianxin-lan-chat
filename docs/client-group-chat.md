# 成员 C 群聊客户端交接（待正式群聊接入）

> 整合更新：codex/group-chat-integration 已接入 B 的 JDBC 群成员及 C 的群聊界面；下文保留原交接记录。当前运行步骤与限制见 [正式群聊整合说明](group-chat-integration.md)。

基线：A 的阶段 1 验收分支；已合入 `codex/group-chat-server` 的 `11658a0`。本功能在 `feat/group-chat-ui` 开发。

## 已实现

- 登录后点击主窗口右上角“群聊空间”。浅紫色独立窗口与主窗口共用同一个 ChatGateway，不新建网络连接。
- 演示群 1“项目讨论室”、群 2“灵感交流站”，提供本人回显和模拟成员回复。
- 真实模式通过“打开群会话”输入群 ID，可附本地备注。这只是打开本地会话，不是创建群或申请入群；服务器必须验证成员资格。
- 收到群消息可自动建立本地会话；每个群有独立草稿、未读和消息列表，按 messageId 去重。最多 50 个群、每群 500 条消息，退出登录清空。
- Enter 发送、Shift+Enter 换行；正文 1–4000 个 Java 字符；未登录、无群会话、断线时不能发送。
- 同一群一次等待一条回显，等待期间禁用该群发送；收到本人同群同内容回显时清除未被修改的草稿。10 秒未回显则恢复发送并明确提示结果未知，不自动重试。
- ERROR 缺少请求 ID，故只显示通用提示、解除等待并保留草稿，不把某个气泡标成 FAILED。回显只表示服务器返回该消息，不等于全体成员收到或已读。
- 关闭群窗口仅隐藏；继续接收和统计未读。主窗口退出或关闭时注销监听器、停止本地计时器并释放群窗口。

## 沿用协议

C 自身改动没有修改 common、ClientEventListener、ChatGateway、数据库或服务端；A 的公共模型与处理器通过正常合并引入。真实 ChatClient 使用既有 `sendGroup(long groupId, String content)` 构造 `GroupMessage`，沿用后台单发送线程和 EDT `onGroupMessage` 回调。

客户端期望服务器广播给在线成员（包含发送者），保留原消息 ID、群 ID、正文和时间。当前正式服务器尚未注册 GROUP_CHAT，真实发送会收到 UNSUPPORTED_MESSAGE。测试用群处理器仅用于验证客户端传输，不代表生产群权限或持久化实现。

## 请 A 确认或补齐

1. A 已提供 GROUP_CHAT 处理器：使用登录会话身份、校验群存在与成员权限、调用 B 保存、向在线成员广播并包含发送者回显。收到 B 的 JDBC 群仓储后，由 A 在 ServerApplication 中注入并注册该处理器。
2. 已对齐 A 的保存后广播顺序；离线成员跳过，单个成员写出失败不阻止其他成员，不能将全体群成员统一标为已读。
3. A 已补齐 GroupMessage.withSender，覆盖不可信 sender 并保留原 ID/时间。C 仍按 messageId 去重，无需变更监听器或公共协议。
4. 群列表/群名/成员列表目前没有网络请求与响应。当前手输群号可用于首轮联调；正式列表需共同确认 DTO 与消息类型，再由 C 对接。C 不读取 B 的 SQLite 或 Repository。
5. 若不广播本人回显，请先确定替代回执；客户端不能把本地 Socket 写出当作成功回显。

## 请 B 提供

- 可供正式服务器使用的 JDBC 群组/成员实现（已有 GroupRepository 与 MemoryGroupRepository，尚无 JdbcGroupRepository）。
- 群存在、用户是否为成员、成员用户名列表的调用方式和异常规则；现有 MessageService.saveGroup 可复用。
- 可复现的测试群初始化方式，以及群 ID、名称、至少两个测试账号的成员关系。不要只依赖某一台电脑手动插入的数据库。
- 若需要离线群消息与逐成员投递状态，请先确认持久化设计；本次客户端不假定已有该能力。

## 验证

JDK 17：`mvn clean verify`。110 项通过（A 基线 103 项，加 C 的 4 项群客户端与 3 项群会话存储测试）。包括 Mock/EDT、输入校验、双真实客户端经测试路由接收同 ID 群消息、去重/未读/会话隔离与内存上限。

新增三客户端联合测试使用 A 的真实 LoginMessageHandler/GroupMessageHandler、B 的 UserService/JDBC 消息仓储、C 的 ChatClient：验证三方同 ID 接收、只保存一条群消息、不将单一 delivered 标记设为全群已送达、不存在群被拒绝。群成员仍使用 MemoryGroupRepository；临时建群 SQL 仅为测试夹具，不属于生产初始化。正式 JDBC 群成员与多机群聊仍待 B/A 接入后验收。

演示：运行 ClientMain → 进入演示空间 → 群聊空间 → 群 1 发消息 → 群 2 切换 → 隐藏窗口后重新打开。阶段一真实注册、登录和私聊回归测试仍通过。
