> **当前联调分支进度**：已接入 B 的 SQLite/UserService 与 C 的真实客户端，注册登录、重复登录和在线列表可用。`mvn clean verify` 共 91 项测试通过。私聊尚未接入，之前各阶段的说明保留为历史记录；以 [注册登录联调说明](docs/auth-integration.md) 为准。

# Java 局域网聊天系统

基于 JDK 17、Maven、Swing、Socket / ServerSocket / UDP 和 SQLite JDBC 的课程设计项目。
当前已交付**公共消息协议、会话管理、消息路由、常驻 TCP 服务和 UDP 发现**。服务端可以启动并接受多客户端连接；正式服务端尚未接入注册登录业务、聊天转发或数据库初始化。客户端已提供 Swing 界面、演示模式及真实 TCP / UDP 网络实现。

## 环境与构建

统一 JDK 17、Maven 3.9.x、UTF-8；JUnit 5.11.4、SQLite JDBC 3.47.2.0 固定在 `pom.xml`。

已配置 JDK 17 和 Maven 的电脑，在项目根目录运行：

```powershell
java -version
mvn -version
mvn clean verify
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" exec:java
```

`ServerMain` 持续运行，默认监听 TCP 5050、UDP 5051，按 Ctrl+C 关闭。`ClientMain` 现在打开紫笺 Swing 客户端，默认演示模式；添加 `--real` 使用真实网络客户端。服务端目前支持 HEARTBEAT 回应和 LOGOUT；注册/登录返回明确的暂不支持错误，不会产生假账号。

如果本机已配置 JDK 17 和 Maven，或在 `.tools/` 放置了对应工具，可使用：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/maven.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/maven.ps1 "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
```

脚本只在调用期间选择本地工具，结束后恢复环境变量；不更改系统 Java 8。
`.tools/` 不提交 Git，队友克隆后需自行安装 JDK 17 和 Maven。脚本也支持使用已配置的 `JAVA_HOME` 和 PATH 中的 Maven。

IntelliJ IDEA 打开项目根目录的 `pom.xml`，选择作为 Maven 项目导入；将 Project SDK、Language level 和 Maven Runner JRE 设为 17，编码设为 UTF-8，然后 Reload Maven。可运行两个入口类或 JUnit 测试。

## 目录与分工

所有 Java 源码位于 `src/main/java/com/team/chat/`。

| 目录 | 负责人 | 当前状态 |
| --- | --- | --- |
| `common/protocol`、网络 DTO、网络异常 | A | 已建立协议基线 |
| `server/network`、`server/session` | A | ChatServer、UDP 发现、ClientSession、输入校验、SessionManager 已实现 |
| `server/handler` | A | 类型安全分派、结构化路由异常、显式错误响应 |
| `database`、`repository`、`service`、`sql` | B | 本分支保留目录；B 已在 feat/message-service 等分支交付，待正式整合 |
| `client/network`、`client/ui` | C | Mock、真实连接与浅紫色 Swing 客户端已实现；正式账号联调待 A 接入 B |
| `src/test/java/com/team/chat/common`、`server` | A | 共 63 项协议、会话、路由及 TCP/UDP 集成测试 |

数据库实体由 B 在 `common/model` 中补充，不能复制公共网络 DTO。
数据库仅由服务端访问，客户端通过 Socket 请求服务端；运行数据库为 `data/chat.db`，接收文件为 `data/files/<username>/`，均不提交。

## 公共协议

详见 [协议与构造示例](docs/protocol-v1.md)。公共协议统一版本 1、TCP 5050、UDP 5051、文件分片最大 32 KiB；消息 ID 使用 UUID，时间为 Unix 毫秒。

本次补充的错误码、状态字符串及构造方式列在协议说明中，供 B/C 在首次联调前审查。UDP 响应新增为 `CHAT_SERVER_V1|服务器IP|TCP端口`，请求口令保持不变，详见 [服务启动与发现协议](docs/server-network.md)，请 C 在对接时确认。文件状态机仍待阶段 4 确定。

## 协作与下一步

仓库通过一个空初始化提交建立 `main`、`develop` 的共同起点，基础框架由 `feat/project-scaffold` 提交 PR 到 `develop`。B/C 审查公共协议并合并后，三人从最新 `develop` 创建各自的短期功能分支。
后续功能使用 PR 合入 `develop`，联调稳定后由 `develop` 合入 `main`；不要强推共享分支。首次 PR 合并前，B/C 可切换到 `origin/feat/project-scaffold` 查看和验证框架。

本阶段 `feat/server-sessions` 基于框架分支开发；框架 PR 尚未合入 develop 时，会话 PR 暂以 `feat/project-scaffold` 为基线，避免重复审查基础代码。框架合并后，再将会话 PR 的目标调整为 develop；不要将会话功能合回已经审查中的框架分支。

会话接口与验证说明见 [服务端连接与会话管理](docs/server-sessions.md)。路由接口见 [消息处理与路由](docs/message-router.md)。`feat/message-router` 在会话分支上开发，PR 暂以 `feat/server-sessions` 为基线；依赖 PR 合并后再调整目标到 develop。TCP/UDP 阶段在 `feat/server-network`，暂以路由分支为 PR 基线；各依赖依次合入 develop 后再调整后续 PR 目标。启动方式、限制及发现格式见 [TCP/UDP 服务说明](docs/server-network.md)。下一步由 A 接入 B 的 UserService 完成真实注册登录与在线列表；B 已在独立分支交付 Repository、JDBC 和业务服务，需配合 A 整合；C 已基于 common 提供网关和界面。

第一次系统联调 M1 需要：真实服务端与两个客户端、注册登录、在线列表、私聊以及 SQLite 中实际生成的数据记录。当前尚未达到 M1。

## 客户端阶段 0

成员 C 已提供 ChatGateway、ClientEventListener 和 EDT 回调适配器，详见 [客户端接口](docs/client-contracts.md)。

## 运行紫笺客户端

在 Eclipse 中导入 Maven 项目，Project JRE / Java Compiler 使用 JDK 17，运行 `com.team.chat.client.ClientMain`。默认进入明确标注的演示模式，账号 visitor / 密码 demo；输入 wrong 可测试登录失败。也可直接在界面切换真实连接。`scripts/start-client.ps1` 自动编译后启动，`-Real` 选择真实模式。

演示支持登录、注册提示、在线伙伴、搜索、私聊、草稿、未读、发送与模拟回复、断线。真实客户端支持 UDP 发现、手动 TCP 连接、对象流、注册/登录请求、在线列表和私聊回调；当 A 的正式服务端尚未注册业务处理器时，将如实提示 UNSUPPORTED_MESSAGE，不伪造登录成功。群聊、文件传输和持久化历史尚未作为 UI 功能开放。

消息写出后显示“已提交 · 送达待确认”，不是送达回执；界面按 messageId 去重。聊天内容只保留在当前进程会话，退出不保存。窗口关闭释放网络/调度线程。

C 新增两个本地 default 回调：onConnectionStateChanged 和 onPrivateMessageSent，兼容既有监听器，不新增网络消息类型；请 A 审阅回调语义。第二个回调只代表本地写出，用于消息 ID 去重和恢复发送按钮。