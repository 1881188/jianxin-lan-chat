# 见信 · 纸城邮局

基于 JDK 17、Maven、Swing、TCP / UDP 和 SQLite JDBC 的局域网聊天项目。

**当前统一联调版本：[codex/extended-features](https://github.com/YDZ-R/java-chat-system/tree/codex/extended-features)。** 基于 A/B/C 文件传输整合提交 `1198be2`，包含正式注册登录、在线联系人、私聊、群聊天、历史分页和文件收发，并应用 C 最新确认的剪纸邮局界面；A/B/C 动态群管理已整合且多机增量验收通过。默认分支不一定包含这些成果。

## 新功能开发分支

用户已决定增加动态群管理、私聊/群聊离线投递和自动重连。开发使用 [codex/extended-features](https://github.com/YDZ-R/java-chat-system/tree/codex/extended-features)，动态群管理已完成三方整合和多机界面增量验收。离线投递已整合 B 的 `9c9beee`、C 的 `5830064` 与 A 处理器并接入正式入口；2026-11-06 用户确认本机双客户端 Swing 私聊/群聊补收各一次、私聊接收确认正常，见 [正式离线接线与实测](docs/offline-delivery-integration.md)。跨电脑离线增量尚未单独反馈，自动重连仍待实现。原稳定分支保留，整体状态见 [开发记录](docs/extended-features-status.md)。

## A、B 获取同一套界面

1. 打开上面的分支页面，确认分支为 `codex/extended-features`，再下载 ZIP；已有开发项目时解压到新文件夹。
2. 用 JDK 17 将含 `pom.xml` 的目录作为 Maven 项目导入 Eclipse 或 IDEA。完整保留 `src/main/resources`，界面插图和表情均已随源码提供。
3. 运行 `com.team.chat.client.ClientMain`，Program arguments 填 `--real`。
4. 连接 A 的服务器当前 WLAN IPv4 / TCP 5050，或使用自动发现；两台客户端登录不同账号。

真实连接与演示模式共用界面；真实联系人、昵称和消息由服务器提供，截图中的示例聊天只出现在演示模式。A 的服务器已使用 `codex/file-transfer-integration` / `1198be2` 时，心跳整合沿用已有 HEARTBEAT 类型和数据库接口，客户端与服务器都应更新为当前统一分支。详细交接见 [C 客户端界面联调说明](docs/client-ui-handoff.md)。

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
- B：复核原有消息、附件元数据及投递行的事务和约束，并整合数据库课程材料；新附件表与旧 file_record 状态须分别说明。

主窗口右上方提供独立“群聊”入口，入口和各群显示未读圆点；打开列表不清除所有群未读，进入对应群后才保存阅读位置。工具箱保留按账号发起私聊、查看更早记录（分页）和退出登录，移除重复群聊和文件项。要给本次登录从未见过的离线用户留言，可用“工具箱 → 按账号发起私聊”，输入对方已注册的完整账号；服务器返回真实昵称，标题小字保留账号，并保存该联系人。左侧搜索框输入完整账号后按 Enter 也可打开会话，普通输入仍用于筛选已有联系人。登录后分批恢复联系人（每批 50 人，自动继续加载），不自动打开会话；私聊未读显示暖红色圆点，打开对应主聊天并成功保存阅读位置后清除。打开联系人载入最近 30 条，主聊天按日期分隔；更早内容继续使用历史分页，历史查询不清除未读。详见 [联系人、日期与未读状态](docs/contact-read-state.md)。群聊空间可创建群、查看我的群、按群号加入、查看成员、退出及群主解散；群消息显示完整日期时间。解散会删除该群历史；用户自定义头像未增加。表情以版本化文本标记通过原有私聊/群聊协议传输，两端更新后显示图片，旧客户端可按文字显示。

私聊/群聊新消息会保存逐人投递记录，离线接收者登录后自动补收；接收模型成功接纳才确认。私聊“服务器已保存”和“接收端已确认”含义不同，均不代表已读；群回显不代表全员送达。升级沿用原数据库自动增量建表，旧历史不批量补发。私聊回形针及群聊“发送附件”将文件先保存到服务器，对方可上线后在聊天或历史附件卡片中点击下载，无需同时在线接受；单个 10 MiB，群成员分别下载，SHA-256 校验并保存后才显示下载完成。附件详情见 [服务器附件](docs/stored-attachments.md)。不自动续传。

已通过的私聊、群聊、表情历史和文件增量验收见 [新版界面验收记录](docs/postal-ui-integration.md)，无需因 UI 更新全量重做。心跳空闲与失联恢复已验收；动态群管理的一次增量验收也已通过，见 [三端整合](docs/client-group-integration.md)。其他未确认的边界场景见 [需求核对与收尾分工](docs/requirements-audit.md)。文件进度 100% 不等于服务端确认完成。

## 心跳与连接恢复

真实客户端连接后每 15 秒通过原 TCP 对象流发送 HEARTBEAT；服务器每 5 秒检查连接，连续 60 秒未收到有效消息则关闭并清理在线身份。普通聊天和文件等有效请求也刷新活动时间。客户端连续 60 秒收不到有效服务器消息，会在下一次心跳检查时显示断线提示；恢复网络后仍需重新连接和登录。旧客户端没有定时心跳，空闲时可能被新版服务器清理，三人须统一更新。

规则、测试及逐步验收见 [心跳整合说明](docs/heartbeat-integration.md)。

## 交接与设计记录

- [离线投递精确契约与 B/C 开工交接](docs/offline-delivery-contract.md)
- [离线投递正式接线与增量验收](docs/offline-delivery-integration.md)
- [离线昵称与登录后最近会话恢复](docs/contact-conversations.md)
- [离线投递 C 客户端审查与 A/C 协议整合](docs/client-offline-integration.md)
- [动态群管理三端整合与最短验收](docs/client-group-integration.md)
- [动态群管理正式接线与并发规则](docs/dynamic-group-integration.md)
- [需求核对与收尾分工](docs/requirements-audit.md)
- [B 收尾整合与数据库核对](docs/member-b-final-integration.md)
- [数据库 ER、字段约束和 B 实现说明](docs/database-design.md)
- [心跳整合说明](docs/heartbeat-integration.md)
- [新版界面验收记录](docs/postal-ui-integration.md)
- [C 客户端界面联调说明](docs/client-ui-handoff.md)
- [当前界面实现与验证记录](docs/client-reference-skin.md)
- [文件传输正式整合与多机验收](docs/file-transfer-integration.md)
- [文件传输契约](docs/file-transfer-contract.md)
- [历史查询整合](docs/history-integration.md)
- [群聊整合](docs/group-chat-integration.md)
- [阶段 1 多机验收](docs/stage1-acceptance.md)
- [客户端接口](docs/client-contracts.md)
- [公共协议](docs/protocol-v1.md)

阶段文档保留当时的实现与验收状态；当前统一版本以本页为准，C 原分支保留界面交接基线。本次提交在联调分支中，尚未合并到 `develop/main`。
