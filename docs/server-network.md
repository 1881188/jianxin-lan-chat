# TCP 服务与 UDP 发现

本阶段在会话管理和路由之上接入可常驻运行的 ChatServer。没有接入 B 的 UserService、数据库或真实聊天处理器。

## 启动与停止

JDK 17 + Maven 环境中，在项目根目录执行：

```powershell
mvn clean verify
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
```

本机使用项目内独立工具时：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/maven.ps1 "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
```

默认绑定所有本地网卡，TCP 5050、UDP 5051。启动日志显示实际端口和已注册控制处理器，并明确说明数据库与认证未实现。按 Ctrl+C 触发 JVM shutdown hook 关闭服务。

可选参数顺序：`bind-address tcp-port udp-port`。例如仅允许本机连接：

```powershell
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" "-Dexec.args=127.0.0.1 5050 5051" exec:java
```

端口 0 表示由操作系统分配空闲端口，仅用于测试或临时调试。IDE 中运行 ServerMain，Program arguments 使用同样三个参数即可。

ServerMain 当前注册 HEARTBEAT（回复 HEARTBEAT）与 LOGOUT（关闭连接）。这只是控制包支持，尚无定时心跳检测或超时踢出。

## 服务生命周期

- `ChatServer.start()` 同步完成 TCP、UDP 绑定，再启动后台接受循环；单实例只允许启动一次。
- TCP 接受线程不执行对象流握手。默认固定 32 个连接工作线程，SynchronousQueue 不积压等待任务；超额连接直接关闭，客户端必须提示连接失败或重试。
- 握手默认最多等待 5 秒。未完成握手的 Socket 也纳入统一管理。
- 一个连接的读取错误、版本错误、业务异常或非法对象不会退出整个服务器。非法输入会被关闭；未实现请求返回 UNSUPPORTED_MESSAGE。
- 私聊、群聊、文件请求要求已绑定的会话身份，未登录返回 NOT_AUTHENTICATED；客户端提交服务端结果类型被拒绝，收到客户端 ERROR 时直接关闭以避免错误回声循环。
- 处理器 ChatException / RuntimeException 转为固定文案的 INTERNAL_ERROR；日志仅记录异常类名，不回显密码或请求正文。真实业务错误以后由相应 Handler 映射成约定的注册/登录结果。
- 认证连接断开后移除会话，并在单独的广播线程发布剩余在线列表。广播队列最多保留一个待办，避免重复更新无限排队。
- `close()` 幂等，停止接受、关闭 UDP、所有已接受 Socket（包括握手中的连接）、ClientSession 和线程池。`awaitTermination(timeout, unit)` 用于验证实际线程退出；`awaitShutdown()` 只等待关闭请求执行。
- UDP 绑定失败会回滚 TCP 监听；TCP 绑定失败不会遗留 UDP 服务。

同步 Socket 写入仍可能等待慢客户端，但发生在工作/广播线程；关闭服务器会关闭 Socket 以解除阻塞。完整慢客户端写超时、出站队列和心跳监控仍属后续工作。

## UDP 发现格式（新增，供 C 对接审查）

请求：客户端从临时 UDP 端口向服务端 UDP 5051 发出 UTF-8 `CHAT_DISCOVER_V1`。局域网可以发到广播地址；测试或手动回退可向具体服务器 IP 发出同样请求。

响应：服务端单播回复到请求方 IP 和临时源端口，正文是无换行的 UTF-8：

```text
CHAT_SERVER_V1|192.168.1.10|5050
```

- 三个字段以竖线分隔，依次为前缀、服务器 IP、TCP 端口。
- Java 按字面竖线分隔可用 `String.split("\\|", -1)`；要求恰好 3 项，前缀匹配，端口在 1–65535。
- 默认绑定所有网卡时，服务端根据到请求方的路由选择可到达网卡地址，避免回复 0.0.0.0。指定单网卡绑定时，返回该地址。
- 实际 TCP 使用随机端口时，响应包含实际端口，不能固定假设为 5050。
- 错误口令或附带多余字符的请求被忽略；客户端自行设置发现超时，失败时允许手动连接。
- 新增 `ProtocolConstants.DISCOVERY_RESPONSE_PREFIX`，未改变已有消息类、消息类型或序列化字段。该格式补齐此前未明确的 UDP 响应，请 C 按本说明审查并实现客户端解析。

## 接入 B/C 的下一步

B 提供可调用的 UserService.register / authenticate 与 Memory Repository 后，A 注册相应处理器。在身份认证成功后调用 SessionManager.bind，先向当前客户端发送 LOGIN_RESULT，再调用 `server.requestOnlineUsersBroadcast()`。

C 实现 UDP 请求与响应解析，然后按“先输出流并 flush、后输入流”的顺序建立对象流，读取服务器消息。当前 LoginMessage 会返回 ERROR/UNSUPPORTED_MESSAGE，因此不能当作 M1 登录成功；不得在 UI 或服务器伪造真实登录结果。

## 验证

JDK 17 下 Maven clean verify 共 63 项测试通过，本阶段新增 15 项真实 TCP/UDP 集成测试，使用系统分配的空闲端口，不占用 5050/5051。

覆盖发现响应与实际连接、通配地址选择、错误口令忽略、两个客户端、握手未完成时继续接受、连接数上限、未实现请求、未认证私聊、服务端消息方向检查、非法对象和版本隔离、异常文案过滤、退出/异常断线在线广播、端口占用回滚、重复关闭、端口释放及线程终止。

发现测试使用本机 UDP 单播；跨电脑广播和校园/宿舍网络、防火墙环境仍需 A/C 联调验证。测试中的临时登录 Handler 只用于验证会话绑定与清理，不是生产认证服务。
