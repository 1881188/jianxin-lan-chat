> 下一阶段：[文件传输契约与 A/B/C 任务清单](docs/file-transfer-contract.md)。当前为设计草案，文件功能尚未实现。

# 当前历史查询整合版

A/B/C 已整合至 `codex/history-integration`。按 [Eclipse 及多机验收步骤](docs/history-integration.md) 查询原数据库中的私聊与群聊记录；真实界面人工验收待执行。下文保留各阶段说明，以本条整合状态为准。

# Java 局域网聊天系统

> 历史查询客户端已在 `feat/client-history` 接入 A/B 正式服务器（基线 `aeda434`）：私聊与群聊均可“查看历史 / 加载更早”，详见 [C 历史查询交接](docs/client-history.md)。本机验证不代表跨电脑验收或已合入主分支。

正式群聊已整合 A 的处理器、B 的 SQLite 群成员与 C 的群聊界面。请从 **codex/group-chat-integration** 获取整合版，按 [Eclipse 群聊初始化与验收说明](docs/group-chat-integration.md) 操作；群聊核心人工流程已由用户验证，补项与证据边界见整合说明。

基于 JDK 17、Maven、Swing、TCP / UDP 和 SQLite JDBC 的课程设计项目。

**阶段 1 已验收基线：`feat/server-stage1-integration`。** 正式服务器已接入注册、登录、在线列表和持久化私聊。2026-09-20 两台 Windows 电脑在同一手机热点下完成阶段 1 核心多机验收，详见 [验收记录与下一步](docs/stage1-acceptance.md)。此结论不代表群聊、历史消息界面和文件传输已完成，也不代表代码已合入 main/develop。

## 环境与启动

统一 JDK 17、Maven 3.9.x、UTF-8；JUnit 5.11.4、SQLite JDBC 3.47.2.0 固定在 pom.xml。
在项目根目录执行：

```powershell
java -version
mvn -version
mvn clean verify
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
```

另开终端启动真实客户端：

```powershell
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" "-Dexec.args=--real" exec:java
```

服务器默认监听 TCP 5050、UDP 5051，初始化 data/chat.db；从项目根目录读取 sql/init.sql。客户端不访问数据库。ClientMain 未指定 --real 时默认演示模式。

Eclipse：File → Import → Maven → Existing Maven Projects，选择含 pom.xml 的根目录。项目和运行配置均使用 JDK 17。Run → Run Configurations → Java Application 中分别配置 ServerMain 与 ClientMain 完整类名（com.team.chat.server.ServerMain / com.team.chat.client.ClientMain）；客户端 Arguments → Program arguments 填 --real。队友只启动客户端，服务器由 A 运行。工作目录设为项目根目录。

本机客户端连接 127.0.0.1:5050；其他电脑使用服务器当前 WLAN IPv4 地址或自动发现。IP 随网络变化，不应写死验收时的地址。按需为测试设备放行 TCP 5050 和 UDP 5051，无需关闭整个防火墙。

本地工具脚本：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts/maven.ps1
```

脚本可使用 .tools/ 或已配置的 JAVA_HOME / PATH，结束后恢复环境变量。.tools/、运行数据库和接收文件不提交 Git，队友需自行准备工具。本次 JDK 17 / clean verify 共 117 项测试通过。自动化测试及本次整合范围见 [正式群聊整合说明](docs/group-chat-integration.md)；群聊人工验收结果见整合说明。

## 分工与当前范围

| 成员 | 已接入阶段 1 | 后续对接 |
| --- | --- | --- |
| A | 公共协议、TCP/UDP、会话、路由、注册登录、私聊/群聊与历史查询接线 | 历史客户端整合验收、文件传输状态管理 |
| B | SQLite 初始化、JDBC、用户认证、消息保存、群组/成员及分页历史业务 | 配合历史验收、文件记录及业务校验 |
| C | Swing 登录注册、私聊/群聊、真实连接及历史分页窗口 | 历史多机验收、文件选择及传输状态 |

后续功能须先核对 B/C 已有实现和接口，再分工补齐；表中后续事项不表示其本地实现均不存在。

私聊先保存再向在线接收者写出，成功更新数据库后给发送者回显。界面“服务端标记已送达”不代表已读或客户端应用层确认。离线接收者当前不入库、不自动补发；重新登录后可点击“查看历史”读取服务器已保存记录，不自动灌入实时消息或增加未读。

## 文档与协作

- [历史查询接口草案与三人分工](docs/history-query-contract-draft.md)

- [阶段 1 验收及下一阶段分工](docs/stage1-acceptance.md)
- [群聊接入盘点与三人对接清单（待确认）](docs/group-chat-handoff.md)
- [正式私聊：顺序、错误及持久化语义](docs/private-chat-integration.md)
- [正式注册登录](docs/auth-integration.md)
- [公共协议](docs/protocol-v1.md)
- [TCP/UDP 服务](docs/server-network.md)
- [会话管理](docs/server-sessions.md)
- [消息路由](docs/message-router.md)
- [客户端接口](docs/client-contracts.md)
- [B 的阶段 1 业务契约](docs/member-b-stage1-contract.md)

当前群聊整合成果从 codex/group-chat-integration 获取，阶段 1 基线仍保留。旧网络层文档中的阶段描述仅代表当时范围，当前集成状态以本页和验收记录为准。通过 PR 审查后再合入 develop，稳定后合入 main；不要强推共享分支。此次验收不自动合并既有 PR。
