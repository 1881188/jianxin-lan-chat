# 见信 · 纸城邮局

基于 JDK 17、Maven、Swing、TCP / UDP 和 SQLite JDBC 的局域网聊天项目。

**当前统一联调版本：[codex/extended-features](https://github.com/YDZ-R/java-chat-system/tree/codex/extended-features)。** 包含注册登录、在线用户、好友私聊、动态群聊、历史/日历、图片表情、服务器附件、离线补收与自动重连，采用纸城邮局界面。代码基线 `b195ab5`；2026-11-08 两台电脑断网恢复现场确认通过，记录见 [统一整合与验收](docs/integration-20261108.md)。当前成果尚未合并到默认分支。

## 当前收尾安排

功能主体已完成，三人合交一份课程报告。现在并行整理架构/数据库/测试章节与 UI 收尾，界面定稿后统一截图、打正式运行包及准备 PPT/答辩。无需重复已经通过的全套手工测试；界面流程变化只补相关检查。

- [最终交付清单与 A/B/C 分工](docs/final-delivery-checklist.md)
- [Eclipse / Maven 启动及演示说明](docs/startup-and-demo-guide.md)
- [合交报告框架与素材索引](docs/course-report-outline.md)
- [A/B 已有正文、ER 图与报告装配表](docs/report/README.md)

新环境可使用附带 Java 17 的 Windows x64 运行包，解压后双击服务器/客户端脚本，详见 [运行包与验证](docs/runtime-package.md)。开发者仍可按启动说明导入源码构建；源码 ZIP 不包含本机工具缓存、运行数据库或个人下载文件，普通 Maven JAR 与完整运行包应区分。

## A、B 获取同一套界面

1. 打开上面的分支页面，确认分支为 `codex/extended-features`，再下载 ZIP；已有开发项目时解压到新文件夹。
2. 用 JDK 17 将含 `pom.xml` 的目录作为 Maven 项目导入 Eclipse 或 IDEA。完整保留 `src/main/resources`，界面插图和表情均已随源码提供。
3. 运行 `com.team.chat.client.ClientMain`，Program arguments 填 `--real`。
4. 连接 A 的服务器当前 WLAN IPv4 / TCP 5050，或使用自动发现；两台客户端登录不同账号。

真实连接与演示模式共用界面；真实联系人、昵称和消息由服务器提供。所有端使用统一版本。具体启动操作见 [启动说明](docs/startup-and-demo-guide.md)，C 的界面更新记录见 [新版导航交接](docs/client-postal-navigation.md)。

## 构建和启动

统一 JDK 17、Maven 3.9.x、UTF-8。JUnit、SQLite JDBC 版本固定在 `pom.xml`。

```powershell
java -version
mvn -version
mvn verify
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

Eclipse：File → Import → Maven → Existing Maven Projects，选择含 `pom.xml` 的目录；项目和 Run Configurations 都选择 JDK 17。更新已有项目后按 F5，再执行 Project → Clean，只选择聊天项目；A 的旧 Eclipse 注意 [JDK 17 兼容设置](docs/eclipse-jdk17-troubleshooting.md)，Maven Update Project 可能恢复不匹配的选项。启动入口仍在 `src/main/java/com/team/chat/client/ClientMain.java`。

服务器默认监听 TCP 5050、UDP 5051；从项目根目录读取 `sql/init.sql` 并使用 `data/chat.db`。客户端不直接访问 SQLite。其他电脑填写 A 当前的 WLAN IPv4，不要填写自己的 `127.0.0.1`。已有数据库和接收文件保留在本地，不提交到 Git。

## 本次交付与联调

- C：登录、私聊、群聊、历史和文件窗口的邮局主题；狐狸邮票头像、纸片消息、图片表情、联系人搜索、会话草稿及缩放布局。
- A：沿用正式整合服务器，组织多机连接、消息与断线恢复验收。
- B：复核原有消息、附件元数据及投递行的事务和约束，并整合数据库课程材料；新附件表与旧 file_record 状态须分别说明。

“我的好友”“群聊”“在线用户”“更多”是主窗口最左侧的四个独立纸签，群聊入口保留未读圆点；联系人列表紧接搜索框下方，私聊标题区只放当前会话的操作。左侧列表仅显示已同意申请的好友，离线好友保留；搜索框按账号、昵称或我的备注查询已注册用户，包含离线用户。同名结果可核对账号。非好友结果打开资料、发出申请，接收者可在“我的好友 → 新的朋友”处理，双方无需同时在线；同意后才能发送新私聊及私人附件。旧联系人和历史不自动转为好友，不清空原数据。独立“在线用户”入口自动更新当前在线伙伴，点击可查看资料、申请好友，保留老师要求的在线列表。

私聊标题/头像、群消息头像/名字、群成员列表都可打开个人资料，查看昵称、账号及设置仅自己可见的备注；显示顺序为备注、昵称、账号。群成员显示头像，群列表提供最新发送者及消息摘要。主聊天顶部“加载更早消息”直接向前翻页，阅读位置保持；当前会话“查找记录”支持日期、关键词、文字/文件/表情筛选，点击结果定位并高亮原消息。浏览旧记录不会误清新消息未读。左下“更多”只放我的资料、帮助和退出等全局操作。详见 [好友与聊天记录入口整合](docs/friends-and-conversation-navigation.md)。

服务器与所有客户端必须使用同一整合版本并重启，避免旧的序列化 DTO/编译输出混用。群聊可创建、列出、按群号加入、查看成员、退出及由群主解散；解散会删除群历史。头像沿用默认素材，未增加自定义上传。表情使用版本化文本标记，经原有私聊/群聊消息保存。

私聊/群聊新消息会保存逐人投递记录，离线接收者登录后自动补收；接收模型成功接纳才确认。私聊“服务器已保存”和“接收端已确认”含义不同，均不代表已读；群回显不代表全员送达。升级沿用原数据库自动增量建表，旧历史不批量补发。私聊回形针及群聊“发送附件”将文件先保存到服务器，对方可上线后在聊天或历史附件卡片中点击下载，无需同时在线接受；单个 10 MiB，群成员分别下载，SHA-256 校验并保存后才显示下载完成。附件详情见 [服务器附件](docs/stored-attachments.md)。不自动续传。

已通过的私聊、群聊、表情历史和文件增量验收见 [新版界面验收记录](docs/postal-ui-integration.md)，无需因 UI 更新全量重做。心跳空闲与失联恢复已验收；动态群管理的一次增量验收也已通过，见 [三端整合](docs/client-group-integration.md)。其他未确认的边界场景见 [需求核对与收尾分工](docs/requirements-audit.md)。文件进度 100% 不等于服务端确认完成。

## 心跳与连接恢复

真实客户端连接后每 15 秒通过原 TCP 对象流发送 HEARTBEAT；服务器每 5 秒检查连接，连续 60 秒未收到有效消息则关闭并清理在线身份。普通聊天和文件等有效请求也刷新活动时间。客户端连续 60 秒收不到有效服务器消息，会在下一次心跳检查时显示断线提示；成功登录后异常断线会按 1、2、4、8、15 秒间隔自动重试同一服务器，用内存中的短期令牌恢复认证，并刷新好友、群列表和离线消息。保留窗口与未发送草稿，不自动重发正文或文件；更多菜单可停止重连。主动退出不重试，服务器重启或令牌失效需要重新输入密码，客户端不缓存密码。三人须统一更新。

规则与最新现场结果见 [自动重连说明](docs/automatic-reconnect.md)，早期心跳接线见 [心跳整合说明](docs/heartbeat-integration.md)。

## 交接与设计记录

- [2026-11-11 日期、头像对齐、表情时间及发送端附件显示修复](docs/conversation-display-fix-20261111.md)
- [C 最终 UI 细节、群聊未读红点与 A/B 更新步骤](docs/client-ui-final-polish.md)

- [2026-11-08 B/C 改动统一整合与真实断网验收](docs/integration-20261108.md)
- [B 恢复持久化复核、ACK/阅读只读核对](docs/member-b-recovery-20261108.md)
- [自动重连、恢复认证与增量验收](docs/automatic-reconnect.md)
- [历史日历筛选与按钮反馈](docs/history-calendar-and-buttons.md)
- [好友、个人资料与聊天记录入口整合](docs/friends-and-conversation-navigation.md)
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
