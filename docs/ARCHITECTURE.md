# 系统架构与 Java 实现

[项目首页](../README.md) · [数据库设计](DATABASE.md) · [系统测试](TESTING.md)

## 客户端与服务端

见信采用 C/S 架构。多个客户端连接同一个服务端，服务端集中管理账号、在线会话、好友关系、群组、消息和附件。SQLite 数据库及附件目录由服务端维护。

| 层次 | 主要入口 | 职责 |
|---|---|---|
| 桌面界面 | [ChatWindow](../src/main/java/com/team/chat/client/ui/ChatWindow.java)、[GroupChatWindow](../src/main/java/com/team/chat/client/ui/GroupChatWindow.java) | 登录、好友、会话、群聊和状态展示 |
| 客户端网络 | [ChatGateway](../src/main/java/com/team/chat/client/network/ChatGateway.java)、[ChatClient](../src/main/java/com/team/chat/client/network/ChatClient.java) | 异步请求、消息接收、发现、心跳和重连 |
| 服务端组装 | [ServerApplication](../src/main/java/com/team/chat/server/ServerApplication.java) | 将业务、存储、会话和消息处理器接入正式服务端 |
| 消息处理 | [MessageRouter](../src/main/java/com/team/chat/server/handler/MessageRouter.java)、[QueuedChatHandler](../src/main/java/com/team/chat/server/handler/QueuedChatHandler.java) | 请求分派、身份与权限检查、消息保存和分发 |
| 数据访问 | [repository](../src/main/java/com/team/chat/repository) | 查询、事务及数据库对象转换 |
| 数据库 | [SchemaInitializer](../src/main/java/com/team/chat/database/SchemaInitializer.java)、[init.sql](../sql/init.sql) | 建表、约束、索引和初始化 |

## 通信方式

UDP 服务发现使用默认端口 5051。客户端发送发现请求，取得服务端地址及 TCP 端口后建立连接，也可以手动填写地址。TCP 默认端口为 5050，客户端和服务端使用 Java 对象流收发公共消息模型。

每条消息带有唯一编号、消息类型、发送时间和协议版本。服务端从已登录会话识别调用者，并按消息类型分派给相应处理器。历史、好友、群组和附件请求通过请求编号关联异步结果。

## 消息从发送到接收

```mermaid
sequenceDiagram
    participant A as 发送方客户端
    participant S as 服务端
    participant D as SQLite
    participant B as 接收方客户端
    A->>S: 发送私聊或群消息
    S->>S: 检查登录身份、好友或群成员资格
    S->>D: 同一事务保存正文与各接收记录
    D-->>S: 提交成功
    opt 接收者在线
        S->>B: 推送消息
    end
    S-->>A: 返回已保存的消息
    opt 发送时接收者离线
        B->>S: 上线后请求待接收消息
        S->>B: 返回待接收记录
    end
    B->>B: 按消息编号合并到会话
    B-->>S: 返回接收确认 ACK
    S->>D: 更新对应接收记录
```

消息正文和接收状态分开保存。一条群通知只保存一份正文，每个接收成员各有一条记录。客户端确认接收后，状态由 `PENDING` 更新为 `ACKNOWLEDGED`。用户打开会话时另外更新已读进度，用于计算未读提示。

对应实现为 [JdbcDeliveryStore](../src/main/java/com/team/chat/repository/jdbc/JdbcDeliveryStore.java)、[DeliveryRequestHandler](../src/main/java/com/team/chat/server/handler/DeliveryRequestHandler.java) 和 [DeliveryInbox](../src/main/java/com/team/chat/client/ui/DeliveryInbox.java)。

## 附件处理

客户端选择文件后计算长度和 SHA-256，并分块上传。服务端接收、核对文件后，将附件信息、会话消息和接收记录一并发布。接收方下载时重新校验文件长度与摘要。

数据库保存附件编号、上传者、会话目标、名称、大小、摘要及状态。文件内容保存在 `data/attachments/` 下。附件发布和访问检查由 [AttachmentMessageHandler](../src/main/java/com/team/chat/server/handler/AttachmentMessageHandler.java) 与 [JdbcAttachmentStore](../src/main/java/com/team/chat/repository/jdbc/JdbcAttachmentStore.java) 完成。

## 封装、继承与多态

| Java 特性 | 本项目中的使用 |
|---|---|
| 封装 | [ChatMessage](../src/main/java/com/team/chat/common/model/ChatMessage.java) 保存公共消息字段；[ClientSession](../src/main/java/com/team/chat/server/network/ClientSession.java) 管理连接、账号绑定和收发状态 |
| 继承 | 私聊、群聊和系统请求继承公共消息模型；Swing 界面扩展标准组件并重写绘制方法 |
| 泛型接口 | [MessageHandler](../src/main/java/com/team/chat/server/handler/MessageHandler.java) 通过消息类型参数约束处理方法 |
| 接口多态 | 真实客户端和界面预览共用网关接口；[UserRepository](../src/main/java/com/team/chat/repository/UserRepository.java) 对接 JDBC 与内存实现 |
| 依赖传入 | 业务服务接收仓储接口，正式运行与单元测试可使用不同的数据访问实现 |

## 并发与桌面交互

服务端使用线程池处理客户端连接，并维护并发在线会话映射。每条连接的发送保持串行，客户端的网络收发、文件任务及超时检查在后台执行。界面事件经网关回到 Swing 事件线程，避免网络等待阻塞窗口操作。

客户端在会话中保留草稿、未读状态和已接纳消息。消息编号用于合并实时消息、补收结果和历史记录。

## 登录与恢复

密码使用带独立随机盐的 PBKDF2-HMAC-SHA256 摘要保存。服务端在登录成功后绑定会话身份，好友私聊、群操作和附件访问再检查各自权限。

连接恢复使用短期随机凭证。客户端在内存中保留恢复信息，服务端验证后恢复登录状态。服务端进程重新启动后，用户通过账号密码重新登录。当前 TCP 通信未启用 TLS，运行范围为可信局域网。
