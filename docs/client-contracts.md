# 客户端接口与线程约定

成员 C 阶段 0 提供 `com.team.chat.client.network.ChatGateway`、`ClientEventListener` 和 `EdtClientEventListener`。基于 PR #1 的公共协议 v1 编写，使用现有 `com.team.chat.common.model` 类型，不新增消息 DTO、数据库依赖或网络协议。

本阶段定义客户端操作边界并实现 EDT 回调转交；尚未实现真实 ChatClient、MockChatGateway、聊天窗口或网络连接。

## 操作与结果

| ChatGateway 操作 | 结果通道 |
| --- | --- |
| register | onRegisterResult(ResultMessage) |
| login | onLoginResult(ResultMessage) |
| sendPrivate / sendGroup | 对端消息分别为 onPrivateMessage / onGroupMessage；发送回显与回执规则由 A/C 在阶段 1 前确认 |
| 服务端在线列表 | onOnlineUsersChanged(List<UserSummary>) |
| requestFile / acceptFile / rejectFile | 请求与进度由 onFileRequest / onFileProgress 通知；完整状态机在阶段 4 定义 |
| 服务端 ERROR | onError(ResultMessage) |
| 连接关闭 | onDisconnected(Throwable)，主动正常关闭时允许 null |

discoverAndConnect 与 connect 分别用于自动发现和手动连接。连接状态回调、文件接受/拒绝/完成回调不在交接接口中，本次不擅自扩展。close 继承 AutoCloseable 的声明；窗口控制器后续需在退出时处理其异常，同时保证清理流程不阻塞 EDT。

## 线程和生命周期

1. UI 只依赖 ChatGateway，不持有 Socket、ObjectInputStream 或 JDBC Connection。
2. 网关将发现、连接、发送、文件读取、关闭清理放到后台；界面事件不能等待网络响应。
3. 接收线程或 Mock 把事件交给 EdtClientEventListener，由其使用 SwingUtilities.invokeLater 调用原始监听器。
4. 所有事件始终排队，即使调用源已在 EDT。单一生产线程的提交顺序被保留；多个生产线程的业务顺序由网关协调。
5. 在线列表在排队前复制为不可修改快照，避免排队期间原列表变化。其他消息使用 A 提供的只读公共对象；适配器不负责网络反序列化验证。
6. 监听器应快速返回，不抛出未处理异常、不执行阻塞任务。适配器不吞掉监听器异常，也不把它伪装成服务器 ERROR。
7. 未来网关需维护“原始监听器 → EDT 包装器”对应关系，避免重复注册，并支持按原始监听器移除。适配器本身不管理订阅或取消已排队事件；窗口销毁后的事件抑制由控制器/网关负责。

## 用法

```java
// uiListener 是实现 ClientEventListener 的界面控制器。
ClientEventListener uiEvents = new EdtClientEventListener(uiListener);
// 后台接收循环验证消息后，按消息类型调用对应回调：
uiEvents.onPrivateMessage(privateMessage);
```

不要为每条消息重复注册监听器；真实网关与 Mock 应使用相同回调路径。

## 验证

在已包含公共协议和本次 C 文件的项目根目录，使用 JDK 17 执行：

```shell
mvn clean verify
```

`EdtClientEventListenerTest` 覆盖全部九种回调的 EDT 转交、顺序和载荷，在线列表快照、EDT 调用时的异步性及非法空载荷。测试使用真实公共消息类，不建立另一套协议。

## 下一阶段的依赖

- A：UDP 格式和基础服务端已由 feat/server-network 提供；仍需确认私聊发送端回显/投递语义及客户端连接状态呈现方案。
- B：阶段 0 无直接代码依赖。错误码映射和账号规则需 A/B 确认；历史与未读协议在阶段 2，文件记录在阶段 4 对接。
- 群组管理、文件完成通知、心跳重连仍按对应阶段讨论，不属于本阶段已实现功能。

## 与网络基础分支的对接补充

已核对 `feat/server-network` 提交 `a2aa896` 的 README、docs 和实现。公共消息构造器与 PR #1 一致，新增 `ProtocolConstants.DISCOVERY_RESPONSE_PREFIX`，原有 C 接口签名无须改变。本说明确认客户端采用该发现格式，不表示已经发布团队审查或完成真实客户端实现。

### UDP 发现

- 从客户端临时 UDP 端口发送 UTF-8 `CHAT_DISCOVER_V1`，服务端默认 UDP 5051。
- 同一个 DatagramSocket 接收单播响应，不能发送后换一个 Socket 等待响应。
- 响应为无换行的 `CHAT_SERVER_V1|服务器IP|TCP端口`。
- 按数据报 offset/length 解码；`split("\\|", -1)` 后必须恰好 3 项，前缀匹配、地址非空且可作为目标 IP、十进制端口在 1–65535。不能把整个接收缓冲区当正文，也不能写死返回端口为 5050。
- 实现应拒绝畸形响应、设置发现超时，失败时允许手动连接。局域网广播地址和多网卡选择在真实客户端阶段实现；本机单播测试不能替代跨电脑广播测试。
- 当前 5 个阶段 0 文件不引用新增常量，因此仍能编译于 PR #1；未来发现实现依赖网络分支，上传时须确认该常量已进入目标基线。

### TCP 与对象流

客户端在后台连接并设置连接/握手超时，先构造 ObjectOutputStream 并 flush，再构造 ObjectInputStream。A 的服务端握手默认等待 5 秒，客户端不能把对象流创建放在 EDT。

每条发送的 `writeObject → reset → flush` 作为同一串行操作执行，不能多个线程同时写同一对象流；同一连接只由一个接收循环读取。接收端仍需设置允许类型过滤器并验证消息类型、版本和字段，不能因构造器有校验就信任反序列化结果。C 不导入服务端内部的 SessionProtocol；公共验证逻辑若要共享，另提公共接口变更。

正常断开、握手超时和意外断线要清理资源并恢复 UI；先关闭 Socket 解除阻塞读写，不在 EDT 等待接收线程退出。发现、连接与认证是不同状态，TCP 连接成功不代表登录成功。

### 当前服务端能力及 UI 处理

| 发出的消息 | 当前服务端结果 | C 的处理要求 |
| --- | --- | --- |
| RegisterMessage / LoginMessage | ResultMessage(ERROR, false, UNSUPPORTED_MESSAGE, ...) | onError 显示认证尚未接入，结束待处理登录/注册状态，恢复按钮；不能只等待专用结果回调 |
| 未认证 PrivateMessage / GroupMessage / FileMessage | ERROR / NOT_AUTHENTICATED | 提示需要登录，不展示为发送成功 |
| SystemMessage(HEARTBEAT, sender) | SystemMessage(HEARTBEAT, SERVER) | 网络层处理控制响应，不当作聊天消息或登录成功 |
| SystemMessage(LOGOUT, sender) | 关闭连接，无成功结果消息 | 正常关闭并清理，不等待不存在的确认 |

只有未来收到 `LOGIN_RESULT` 且 `isSuccess()` 为 true 时才进入已认证状态。A 的预定顺序为先发送 LOGIN_RESULT，再广播 ONLINE_USERS。当前 ServerMain 未接入 B 的注册、登录、聊天处理器，因此不能验收真实账号、在线列表业务或私聊成功，也不能拿 Mock 的成功结果冒充真实联调。

当前 ResultMessage 不携带原请求 ID；客户端阶段 1 应防止重复提交，并避免同时挂起多个无法区分的登录/注册操作。通用 ERROR 结束当前认证尝试的状态，断线也须解除等待。后续若需要多请求并发关联，由 A/C 协商协议扩展。

### 消息构造对照

```java
new RegisterMessage(username, password, nickname);
new LoginMessage(username, password);
new PrivateMessage(authenticatedUsername, receiver, content);
new GroupMessage(authenticatedUsername, groupId, content);
new SystemMessage(MessageType.HEARTBEAT, sender);
new SystemMessage(MessageType.LOGOUT, sender);
```

以上消息类来自 common.model，MessageType 来自 common.protocol。sender 不作为认证依据；消息 ID 与时间由构造器生成。密码不输出日志；读取 ResultMessage 使用 isSuccess/getCode/getMessage，UserSummary 使用 username/nickname/status 或对应 get 方法。
