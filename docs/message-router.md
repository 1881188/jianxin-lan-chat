# 消息处理器与路由

本阶段完成成员 A 交接说明第 3 步。依赖会话管理 PR #2，不修改 common 协议、数据库或客户端接口。

## 接口与责任

```java
public interface MessageHandler<T extends ChatMessage> {
    void handle(ClientSession session, T message) throws ChatException;
}

public <T extends ChatMessage> void register(
        MessageType type, Class<T> messageClass, MessageHandler<T> handler);
public void route(ClientSession session, ChatMessage message) throws ChatException;
```

`MessageRouter` 按 MessageType 注册唯一处理器。注册时验证类型与消息类的对应关系，拒绝重复注册与空参数；原处理器不会被后来的注册覆盖。建议在服务器接受连接前完成注册。

路由前检查连接状态、消息版本和类型/类匹配，然后调用一次对应处理器。未注册的类型抛出 `MessageRoutingException`，携带 `UNSUPPORTED_MESSAGE`；版本错误对应 `PROTOCOL_VERSION_MISMATCH`，空消息或类型不匹配对应 `INVALID_REQUEST`。

注册表使用 ConcurrentHashMap 和 putIfAbsent。调用处理器时不持有全局锁，不同连接可并发执行；共享 Handler 本身必须保证线程安全。同一连接的接收循环仍应按顺序调用 route，路由器不会代替服务器安排线程或消息顺序。

网络 DTO 的字段检查由 ClientSession.readMessage 完成。Router 不执行数据库、注册登录、sender 认证或群权限校验；这些业务规则由专用 Handler 与 B 的 Service 负责。

## 错误反馈

`ErrorMessageHandler` 是由接收循环显式调用的错误响应组件，每次创建新的 `ResultMessage(ERROR, false, code, clientMessage)`，发送失败包装为 NetworkException，原始 IOException 保留为 cause。
它不是用来接收客户端 ERROR 的处理器，不应注册到 ERROR 类型，避免双方互相回复错误。它不回显原始请求，也不会自动把异常堆栈或异常正文发送给客户端。

后续 ChatServer 的接收循环应遵守：

1. 调用 session.readMessage()，再调用 router.route(session, message)。
2. 捕获 MessageRoutingException，将其错误码映射为固定、可对用户展示的文案，再显式调用 ErrorMessageHandler。
3. 对业务 ChatException 使用相应业务错误码和固定文案；意外 RuntimeException 使用 INTERNAL_ERROR，服务端记录不含密码的诊断信息。
4. 发送失败或读取失败时结束循环并清理连接。版本错误必须断开；ClientSession.readMessage 已对网络输入的版本错误尽力回复并关闭，接收循环不要再重复回复。
5. 不自动重试失败的业务处理器，避免数据库写入或消息转发发生两次。

处理器抛出的 ChatException 和 RuntimeException 原样向上传递；Router 本身不吞异常、不发送隐式响应、不关闭连接。错误策略由服务器边界落实，后续 TCP/UDP 阶段已接入常驻接收循环，详见 server-network.md。

## 注册示例

```java
router.register(MessageType.LOGIN, LoginMessage.class, loginHandler);
router.register(MessageType.PRIVATE_CHAT, PrivateMessage.class, privateHandler);
```

示例中的 loginHandler 和 privateHandler 是后续接入 B 业务服务的处理器，不是本阶段交付的实现。服务器只注册允许客户端发送的请求类型；结果类型与在线列表不应作为普通客户端请求接收。

## 验证

JDK 17 下 `mvn clean verify` 共 48 项测试通过，其中本阶段增加 11 项：真实 Socket 输入后的准确分派、重复注册、错误注册、未注册类型、版本/关闭状态/伪造类型拒绝、业务和运行时异常传播、并发注册竞争、不同连接同时执行、ERROR 响应与发送失败。

路由阶段不包含服务器和业务处理器；后续 TCP/UDP 阶段已实现 ChatServer 与 UDP 发现，真实注册登录和聊天业务转发仍待接入。
