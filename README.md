# 见信 · 局域网聊天系统

见信是一款面向局域网小组交流的 Java 桌面聊天软件。用户可以发现在线伙伴、申请好友、开展私聊与群聊，在对话中发送图片表情和文件，并通过历史查询找回讨论内容。系统采用“纸城邮局”主题，将好友、消息、附件和会话状态组织在同一个桌面界面中。

项目由三名同学共同开发，包含客户端、服务端和测试源码，使用 SQLite 保存账号与聊天数据。Windows 便携包内置 Java 17，解压后即可运行。

**[下载 Windows 便携包](https://github.com/1881188/jianxin-lan-chat/releases/latest) · [快速开始](#快速开始) · [功能说明](docs/FEATURES.md) · [界面导览](docs/GALLERY.md) · [技术设计](docs/ARCHITECTURE.md)**

![见信私聊窗口，离线通知与回复显示在同一会话中](docs/assets/private-chat.jpg)

## 主要功能

| 功能 | 已完成的内容 |
|---|---|
| 服务端连接 | UDP 自动发现，手动输入 IPv4 地址和端口连接 |
| 注册与登录 | 创建账号、设置昵称、密码登录，重复账号和异常登录反馈 |
| 好友申请 | 按账号或昵称搜索、发现在线用户、申请好友、查看及处理申请 |
| 用户资料 | 查看头像、昵称和账号，保存、修改及清空个人备注 |
| 私聊 | 好友间一对一文字交流、日期和时间显示、发送状态反馈 |
| 群聊 | 创建群组、按群号加入、群内交流、查看成员、退出及群主解散 |
| 图片表情 | 私聊与群聊发送内置图片表情，在会话和历史中展示 |
| 文件附件 | 私聊与群聊上传文件，接收方按需下载，校验大小与 SHA-256 |
| 历史消息 | 加载更早消息，按关键词、日期及类型检索，定位到原消息 |
| 离线消息 | 服务端保存待接收消息，用户登录后自动补收并返回接收确认 |
| 会话状态 | 未读提示、个人已读进度、切换会话保留未发送草稿 |
| 连接恢复 | 心跳检测、自动重试、恢复登录状态及断线期间消息补收 |

## 界面与使用效果

<table>
<tr><td width="50%"><img src="docs/assets/login.jpg" alt="连接与登录窗口"><br>连接服务端与登录</td><td width="50%"><img src="docs/assets/group-chat.jpg" alt="群聊窗口"><br>群内通知与交流</td></tr>
<tr><td><img src="docs/assets/attachment.jpg" alt="附件下载结果"><br>附件下载与完整性校验</td><td><img src="docs/assets/history.jpg" alt="历史记录查询"><br>关键词检索与消息定位</td></tr>
</table>

[好友申请、个人资料、表情和恢复界面](docs/GALLERY.md) · [约 25 秒截图导览](docs/assets/screenshot-tour.gif)

## 快速开始

### Windows 便携包

1. 从 [Releases](https://github.com/1881188/jianxin-lan-chat/releases/latest) 下载 ZIP，并完整解压。
2. 服务器电脑双击 `start-server.cmd`，保持窗口运行。
3. 双击 `start-client.cmd`。本机使用 `127.0.0.1` 和端口 `5050`，其他电脑填写服务器的局域网 IPv4 地址，或点击「自动发现」。
4. 填写账号和密码，点击「创建账号」并设置昵称，然后登录。
5. 再启动一个客户端，使用另一个账号登录。申请并同意好友后即可私聊，也可以创建群组让其他人按群号加入。

便携包内置 Java 17。`start-demo.cmd` 提供无需连接服务端的界面预览；真实聊天使用 `start-client.cmd`。

### 从源码启动

准备 JDK 17、Maven 3.9.x，在 PowerShell 中执行以下命令。

```powershell
git clone https://github.com/1881188/jianxin-lan-chat.git
cd jianxin-lan-chat
mvn --batch-mode --no-transfer-progress clean verify
```

在项目根目录打开两个终端，依次启动服务端和真实客户端。

```powershell
# 终端一
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java

# 终端二
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" "-Dexec.args=--real" exec:java
```

[完整运行说明、局域网配置与打包方法](docs/RUNNING.md)

## 技术栈与架构

| 方面 | 使用技术 |
|---|---|
| 开发与构建 | Java 17、Maven |
| 桌面界面 | Swing、自定义组件绘制、Swing 事件线程 |
| 网络通信 | TCP Socket、Java 对象流、UDP 服务发现 |
| 并发处理 | 线程池、后台任务、并发会话映射 |
| 数据保存 | SQLite、JDBC、事务、外键与唯一约束 |
| 测试 | JUnit 5、真实 Socket 集成测试、桌面操作及数据库核对 |

```mermaid
flowchart LR
    C[Swing 客户端] -->|TCP 请求| N[连接与会话、消息路由]
    U[UDP 服务发现] --> N
    N --> S[用户、好友、群组和消息业务]
    S --> R[Repository 数据访问]
    R --> D[(SQLite)]
    S --> F[附件文件目录]
    N -->|在线推送、离线补收| P[接收方客户端]
    P -->|接收确认 ACK| N
```

客户端负责交互与会话展示，服务端集中处理用户身份、好友和群成员权限、消息分发及数据保存。消息正文与各接收者的记录在同一事务中写入，客户端接纳消息后返回确认，服务端更新对应状态。附件内容保存为文件，文件信息与会话消息关联。

[模块与类设计](docs/ARCHITECTURE.md) · [数据库关系](docs/DATABASE.md)

## 实现要点

- **离线消息与群分发**　每条消息具有唯一编号，群消息保存一份正文，并为各接收者分别建立记录。上线补收、实时接收和历史查询按消息编号合并。
- **会话附件**　文件上传完成并校验后发布到会话，接收者可以稍后下载。单文件上限 10 MiB，上传和下载核对长度及 SHA-256。
- **历史检索**　按会话范围查询记录，组合关键词、日期和消息类型筛选，并从结果定位回原消息。
- **连接恢复**　心跳发现连接状态变化，客户端按 1、2、4、8、15 秒的间隔重试，通过短期凭证恢复身份，再同步待接收消息。
- **面向对象组织**　消息类继承共同模型，泛型处理器接口分派不同消息，仓储接口连接数据库实现，界面通过客户端网关接收异步事件。

## 测试与交付

项目完成了双机局域网连接、私聊和断网恢复测试，并在同机多客户端环境下验证注册、好友申请、备注、群组操作、离线补收、历史定位和附件下载。

综合场景跟踪一条讨论通知从发送、保存到接收确认的数据变化，并核对下载文件、群通知与数据库记录。便携包通过独立解压、文件摘要、真实 TCP 注册登录及窗口构造检查。

[测试场景与结果](docs/TESTING.md) · [GitHub 自动构建](https://github.com/1881188/jianxin-lan-chat/actions)

## 项目结构

```text
src/main/java/com/team/chat/
  client/       Swing 界面、网络网关、会话和附件交互
  common/       公共消息模型、协议常量和异常
  server/       服务端组装、网络会话、消息处理器
  service/      用户、群组、历史和文件业务
  repository/   数据访问接口及 JDBC、内存实现
  database/     数据库连接和初始化
src/main/resources/  主题图片、头像与表情资源
src/test/java/       单元与集成测试
sql/init.sql         SQLite 初始化结构
scripts/             启动、构建及运行包验证
docs/                功能、架构、数据库、测试和协作说明
```

## 团队与来源

见信由三名同学共同完成，通过功能分支开发并逐步整合。成员 A 为本仓库维护者，参与服务端运行、双机联调、界面问题复核、数据库查询结果核对和材料整合；成员 B 参与数据库与业务并执行综合测试，成员 C 参与 Swing 客户端与界面交互。开发和文档整理使用过 AI 辅助。

`codex/extended-features` 保留团队最终代码及此前历史，`main` 在此基础上整理项目说明。原有提交的作者、时间和合并关系保持一致。

[团队分工、阶段成果与协作来源](docs/TEAM.md) · [原始最终分支](https://github.com/1881188/jianxin-lan-chat/tree/codex/extended-features)

## 使用范围与许可

系统面向可信局域网，采用单服务端部署。当前通信未启用 TLS，附件传输暂不支持断点续传。服务端重启或恢复凭证失效后，用户通过密码重新登录。

项目尚未指定统一开源许可证。[团队代码、依赖及界面素材说明](docs/RIGHTS.md)
