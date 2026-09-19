# 服务端连接与在线会话管理

本阶段实现成员 A 交接说明的第 2 步，保持 common 消息协议与 pom.xml 不变。

## ClientSession

`com.team.chat.server.network.ClientSession` 接管一个已连接的 Socket，创建 ObjectOutputStream 并 flush，再创建 ObjectInputStream。对端也必须采用同样顺序。
构造阶段默认等待流头最多 5 秒，可通过第二个构造参数指定毫秒数；成功后恢复传入 Socket 原有的读取超时设置。构造失败自动关闭 Socket。

| 方法 | 用途 |
| --- | --- |
| `send(ChatMessage)` | 发送锁覆盖 writeObject、reset、flush；失败关闭连接 |
| `readMessage()` | 一个接收工作线程循环调用；重新校验消息后返回；EOF、输入错误和协议错误均关闭连接 |
| `username()` | 未认证为空；不能因为收到 LoginMessage 就自动认证 |
| `bindUsername(String)` | 业务验证成功后绑定；同名幂等；禁止同连接更换身份 |
| `lastActiveAt()` | 最近一次成功读取合法消息的 Unix 毫秒时间；发送不刷新 |
| `onClose(Runnable)` | 注册资源清理回调；每次注册执行一次；已关闭时立即执行 |
| `close()` / `isClosed()` | 幂等关闭；先关闭 Socket 以解除阻塞读写，不等待发送锁或读取锁 |

输入过滤器只允许公共消息、DTO、枚举以及协议使用的 ArrayList、String、Object[]、byte[]，限制对象图深度 16、数组长度 32768。不会对长连接的累计字节数或累计引用数设一个误伤正常聊天的总额度。
读取后再次验证消息类型与类匹配、UUID、必要字段、分片长度等。版本不匹配时尽力发送 `PROTOCOL_VERSION_MISMATCH` 错误后断开。
这些校验是网络格式检查；用户名规则、密码、权限和业务消息长度等仍由后续 Handler / Service 处理。过滤器不等于完整的流量或资源配额机制。

## SessionManager

`com.team.chat.server.session.SessionManager` 使用 ConcurrentHashMap 保存在线会话。绑定和移除通过独立锁维护身份一致性；广播不持有成员锁执行网络 I/O。

- `bind(String, ClientSession)` 保留交接说明签名，昵称暂用用户名。
- `bind(UserSummary, ClientSession)` 接收 B 的认证结果，保留昵称，将在线状态设为 ONLINE。
- 同一用户名的不同连接竞争绑定时，仅一个成功，另一个抛 DuplicateLoginException。
- 同一连接不能切换到另一个用户名；重复绑定原用户名幂等。
- `find(String)` 返回 Optional；`onlineUsers()` 返回按用户名排序的不可修改快照。
- `unbind(ClientSession)` 只移除该连接，不关闭 Socket；旧连接清理不会误删同名用户的新连接。
- bind 注册关闭回调；收到 EOF、收发失败或显式 close 后，会话自动移除。
- `broadcastOnlineUsers()` 向当前快照发送同一在线列表。发送失败者被关闭和移除，再向幸存者发送修正列表；重试次数受初始收件人数约束。

## 后续接入顺序

1. ChatServer 接受 Socket 后，在工作线程构造 ClientSession 并执行接收循环，不能在接受连接的主线程等待对象流握手。
2. LoginMessageHandler 调用 B 的 UserService 验证身份，再使用 `manager.bind(userSummary, session)`；重复登录异常映射成 LOGIN_RESULT 失败。
3. 向登录用户先发送 LOGIN_RESULT 成功，再调用 `broadcastOnlineUsers()`，避免 UI 在登录结果前先收到在线列表。
4. 消息处理器从 `session.username()` 获取真实身份；不得直接信任消息 sender。
5. 接收循环在 finally 中调用 `session.close()`，随后安排一次在线列表广播。

close 回调只移除会话，**不自动执行网络广播**，避免资源清理被慢客户端阻塞。新用户加入或广播期间成员变化由处理器/接收循环再触发下一次广播。
目前 send 和广播均为同步 I/O，ChatServer 已将接收工作与广播放在后台线程，不能在 Swing EDT 或成员锁中调用；慢客户端的写入超时/出站队列、心跳超时和完整服务器关闭由后续阶段补充。

## 已验证与边界

执行 `scripts/maven.ps1`（或 JDK 17 下 `mvn clean verify`），共 37 项测试通过，其中新增 17 项测试使用 127.0.0.1 / 系统回环地址和系统随机分配端口。

覆盖对象流握手、120 条并发发送、reset 后重新序列化、中文列表、32 KiB 文件分片、版本错误返回并断开、非法类/超大数组/被篡改字段拒绝、阻塞读取时关闭、重复关闭、握手超时、并发重复登录、昵称保留、旧会话清理、远端退出和广播失败清理。

以上是会话阶段测试，不代表真实注册登录、业务私聊转发、SQLite 或 Swing 联调已完成。后续 TCP/UDP 阶段已接入常驻 ServerMain 和 UDP 发现，详见 server-network.md；ClientMain 仍是入口自检。
