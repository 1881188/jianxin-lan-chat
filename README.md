# 见信 · 纸城邮局

基于 JDK 17、Maven、Swing、TCP / UDP 和 SQLite JDBC 的局域网聊天项目。

**当前界面联调版本：[feat/client-postal-ui](https://github.com/YDZ-R/java-chat-system/tree/feat/client-postal-ui)。** 基于 A/B/C 文件传输整合提交 `1198be2`，包含正式注册登录、在线联系人、私聊、固定群聊天、历史分页和文件收发，并应用 C 最新确认的剪纸邮局界面。默认分支不一定包含这些成果。

## A、B 获取同一套界面

1. 打开上面的分支页面，确认分支为 `feat/client-postal-ui`，再下载 ZIP；已有开发项目时解压到新文件夹。
2. 用 JDK 17 将含 `pom.xml` 的目录作为 Maven 项目导入 Eclipse 或 IDEA。完整保留 `src/main/resources`，界面插图和表情均已随源码提供。
3. 运行 `com.team.chat.client.ClientMain`，Program arguments 填 `--real`。
4. 连接 A 的服务器当前 WLAN IPv4 / TCP 5050，或使用自动发现；两台客户端登录不同账号。

真实连接与演示模式共用界面；真实联系人、昵称和消息由服务器提供，截图中的示例聊天只出现在演示模式。A 的服务器已使用 `codex/file-transfer-integration` / `1198be2` 时，本次界面更新不需要改公共协议或数据库。详细交接见 [C 客户端界面联调说明](docs/client-ui-handoff.md)。

## 构建和启动

统一 JDK 17、Maven 3.9.x、UTF-8。JUnit、SQLite JDBC 版本固定在 `pom.xml`。

```powershell
java -version
mvn -version
mvn clean verify
```

正式服务器由 A 启动：

```powershell
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
```

客户端：

```powershell
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" "-Dexec.args=--real" exec:java
```

不传 `--real` 可进入本地演示模式，无需服务器。Windows 已配置 JDK / Maven 时也可运行 `scripts/start-client.ps1`，附加 `-Real` 启动真实模式。

Eclipse：File → Import → Maven → Existing Maven Projects，选择含 `pom.xml` 的目录；项目和 Run Configurations 都选择 JDK 17。更新已有项目后按 F5，再执行 Maven → Update Project。启动入口仍在 `src/main/java/com/team/chat/client/ClientMain.java`。

服务器默认监听 TCP 5050、UDP 5051；从项目根目录读取 `sql/init.sql` 并使用 `data/chat.db`。客户端不直接访问 SQLite。其他电脑填写 A 当前的 WLAN IPv4，不要填写自己的 `127.0.0.1`。已有数据库和接收文件保留在本地，不提交到 Git。

## 本次交付与联调

- C：登录、私聊、群聊、历史和文件窗口的邮局主题；狐狸邮票头像、纸片消息、图片表情、联系人搜索、会话草稿及缩放布局。
- A：沿用正式整合服务器，组织多机连接、消息与断线恢复验收。
- B：配合核对原有消息历史和文件状态的持久化结果；本次 UI 不新增数据库接口。

工具箱提供群聊、查看历史、文件传输和退出登录；群聊仍通过已加入的群号打开。本轮界面更新不新增创建群、加入群或用户自定义头像功能。表情以版本化文本标记通过原有私聊/群聊协议传输，两端更新后显示图片，旧客户端可按文字显示。

本地自动化构建和界面检查不代替跨电脑验收。多机时需要确认私聊、群聊、历史分页与表情恢复，以及文件接受、拒绝、取消和完成状态；文件进度 100% 不等于服务端确认完成。

## 交接与设计记录

- [C 客户端界面联调说明](docs/client-ui-handoff.md)
- [当前界面实现与验证记录](docs/client-reference-skin.md)
- [文件传输正式整合与多机验收](docs/file-transfer-integration.md)
- [文件传输契约](docs/file-transfer-contract.md)
- [历史查询整合](docs/history-integration.md)
- [群聊整合](docs/group-chat-integration.md)
- [阶段 1 多机验收](docs/stage1-acceptance.md)
- [客户端接口](docs/client-contracts.md)
- [公共协议](docs/protocol-v1.md)

阶段文档保留当时的实现与验收状态；当前界面版本以本页与 C 交接说明为准。本次提交在界面分支中，尚未合并到 `develop/main`。
