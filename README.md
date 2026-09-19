# Java 局域网聊天系统

基于 JDK 17、Maven、Swing、Socket / ServerSocket / UDP 和 SQLite JDBC 的课程设计项目。
当前交付为**阶段 0 基础框架与公共消息协议**，可以编译、测试和运行入口自检；尚未实现实际聊天、端口监听、数据库初始化或 Swing 界面。

## 环境与构建

统一 JDK 17、Maven 3.9.9、UTF-8；JUnit 5.11.4、SQLite JDBC 3.47.2.0 固定在 `pom.xml`。

已配置 JDK 17 和 Maven 的电脑，在项目根目录运行：

```powershell
java -version
mvn -version
mvn clean verify
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" exec:java
```

后两个命令只输出骨架自检结果并退出，不会启动聊天服务或窗口。

本次开发电脑已在 `.tools/` 放置独立 JDK 17 与 Maven，可直接运行：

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
| `server/network`、`server/session`、`server/handler` | A | 预留包，下一步实现 |
| `database`、`repository`、`service`、`sql` | B | 预留目录，业务与 SQL 待 B 交付 |
| `client/network` | C | 阶段 0 网关接口、事件接口及 EDT 回调适配器已实现 |
| `client/ui` | C | 预留包，Mock、真实客户端与 Swing 界面在下一阶段实现 |
| `src/test/java/com/team/chat/common` | A | 消息序列化与协议边界测试 |

数据库实体由 B 在 `common/model` 中补充，不能复制公共网络 DTO。
数据库仅由服务端访问，客户端通过 Socket 请求服务端；运行数据库为 `data/chat.db`，接收文件为 `data/files/<username>/`，均不提交。

### 成员 C 阶段 0 交接

客户端调用边界、九类事件回调和 Swing 线程约定见 [客户端接口与对接说明](docs/client-contracts.md)。
`ChatGateway` 与 `ClientEventListener` 直接使用公共消息类；`EdtClientEventListener` 将事件异步交给 EDT，并为在线列表创建只读快照。
此阶段不包含 MockChatGateway、真实 ChatClient 或聊天窗口，ClientMain 仍为入口自检。成员 A 可审阅回调与协议映射；成员 B 无需向客户端提供 Repository 或数据库接口。

在本分支执行 `mvn clean verify` 可运行公共协议及 C 的回调测试。后续联调使用的 UDP 格式和当前认证限制已记录在客户端说明中；真实服务端代码位于 A 的网络分支，不包含在本客户端接口提交中。

## 公共协议

详见 [协议与构造示例](docs/protocol-v1.md)。公共协议统一版本 1、TCP 5050、UDP 5051、文件分片最大 32 KiB；消息 ID 使用 UUID，时间为 Unix 毫秒。

本次补充的错误码、状态字符串及构造方式列在协议说明中，供 B/C 在首次联调前审查。文件状态机与 UDP 响应格式仍待对应阶段确定。

## 协作与下一步

仓库通过一个空初始化提交建立 `main`、`develop` 的共同起点，基础框架由 `feat/project-scaffold` 提交 PR 到 `develop`。B/C 审查公共协议并合并后，三人从最新 `develop` 创建各自的短期功能分支。
后续功能使用 PR 合入 `develop`，联调稳定后由 `develop` 合入 `main`；不要强推共享分支。首次 PR 合并前，B/C 可切换到 `origin/feat/project-scaffold` 查看和验证框架。

下一步由 A 实现 `ClientSession`、`SessionManager`，再实现 `MessageHandler`、`MessageRouter` 和 TCP/UDP 服务。B 交付 Repository、内存实现和业务服务，C 基于 common 开发网关和界面。

第一次系统联调 M1 需要：真实服务端与两个客户端、注册登录、在线列表、私聊以及 SQLite 中实际生成的数据记录。本骨架尚未达到 M1。
