# 客户端接口与线程约定

阶段 1 已提供真实 ChatClient、MockChatGateway 和紫笺 ChatWindow。两种模式均实现 ChatGateway，使用相同的 ClientEventListener 驱动同一界面。客户端不引用服务端或数据库实现。

## 操作和事件

| 操作或事件 | 对应回调 |
| --- | --- |
| 自动发现、手动连接、认证或断线状态 | onConnectionStateChanged |
| 注册/登录结果 | onRegisterResult / onLoginResult |
| 私聊写出完成 | onPrivateMessageSent，仅表示本地写出，不表示送达 |
| 私聊/群聊接收 | onPrivateMessage / onGroupMessage |
| 在线列表 | onOnlineUsersChanged，稳定只读快照 |
| 文件请求/进度 | onFileRequest / onFileProgress，当前 UI 不实现文件收发 |
| 业务错误/断线 | onError / onDisconnected |

阶段 1 新增的两个本地回调使用 default 方法，已有阶段 0 监听器仍可编译；没有新增 MessageType 或公共消息字段。需 A 在审查时确认本地发送完成与服务端送达回执的区别。

## 线程与生命周期

ChatClient 使用一个后台发送线程和每连接一个接收线程。发现、握手和写出不在 EDT 执行。连接/握手默认 3 秒；认证结果等待上限 15 秒。重复连接和重复挂起的认证请求会被抑制。单一连接的 writeObject/reset/flush 串行执行，输入设置类型过滤并重新校验协议字段。

AbstractChatGateway 将全部 UI 事件排入 EDT，重复监听器不会重复注册；移除后尚未执行的事件被抑制。原 EdtClientEventListener 保留供其他调用者使用。在线列表复制为不可修改快照。监听器异常不影响其他监听器，不回显请求正文或密码。

close 幂等，先关闭 Socket 解除阻塞读写，再关闭后台执行器；logout 尝试发送控制消息后结束连接。窗口关闭会调用两者并移除监听器。断线恢复按钮和提示，退出当前空间后可重新连接。

## UDP 与对象流

请求为 UTF-8 CHAT_DISCOVER_V1，从临时 UDP 端口发往服务器 UDP 5051。同一个 DatagramSocket 接收 CHAT_SERVER_V1|服务器IP|TCP端口，按数据报实际长度解析恰好三个字段，校验前缀、数字地址及 1–65535 端口。使用实际返回端口，不假设 TCP 总是 5050。发送目标含本机、广播地址及网卡广播地址；超时允许手动连接。

TCP 双方先创建 ObjectOutputStream 并 flush，再创建 ObjectInputStream。心跳回复只作为控制消息处理，LOGOUT 不等待不存在的确认。跨电脑广播和防火墙连通性仍需实际局域网验证。

## 私聊展示与边界

每条消息使用 A 的 UUID。发送成功后通过 onPrivateMessageSent 将同一消息对象交回界面，界面按 messageId 去重；先到的 DELIVERED 不会被后到的本地 PENDING 覆盖。真实模式显示“已提交 · 送达待确认”，不把 Socket 写出当作对方已收到。最终回显、离线投递和失败关联语义仍需 A/C 确认。

界面支持伙伴搜索、会话切换、各会话草稿、未读数量、中文换行、Enter 发送与 Shift+Enter 换行；空消息和超过 4000 字符的输入被拒绝。每会话最多保留 500 条内存记录，退出不保存。本阶段不实现群聊、文件传输、持久化历史或自动重连。

## 演示与真实模式

Mock 不接触网络/数据库：演示账号 visitor、密码 demo；任意非空账号密码亦可，wrong 模拟认证失败。在线伙伴为张三、李四、王五；发送后模拟回复；可用“模拟断线”验证状态恢复。演示注册只返回模拟结果，不创建真实账号。

真实模式使用 A 的服务端。当前 A 的 ServerMain 仍未接入 B，因此注册/登录返回 ERROR / UNSUPPORTED_MESSAGE；界面恢复登录操作并如实提示。只有 LOGIN_RESULT 成功才进入已认证状态。B 已提供服务并不等于 A 已接入，不能把 Mock 演示或测试接线当作正式 M1 完成。

## 测试与交接

JDK 17 执行 mvn clean verify。C 测试覆盖 Mock 成功/失败、EDT 事件、发现解析、A 的真实发现/错误、双客户端收发、握手超时、重复连接、关闭、非法对象拒绝。

项目外“客户端阶段1验收/联合验证”还包含临时测试接线：A 网络层 + B UserService/MessageService/JDBC + C ChatClient，用于检查注册、错误密码、登录、私聊和 SQLite 保存。临时 Handler 不属于生产服务端，也不应整目录提交。请 A 参考测试完成正式接入，B 核对业务/保存语义，C 再做完整界面联调。