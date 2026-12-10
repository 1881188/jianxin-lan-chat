# 下载、运行与构建

[项目首页](../README.md) · [功能说明](FEATURES.md) · [版本与测试](TESTING.md)

## Windows 成品下载

在 [Releases](https://github.com/1881188/jianxin-lan-chat/releases/latest) 下载 `JianXin-Windows-x64-20261111-163458-bb1f59b.zip`。包内包括应用 JAR、主题资源、SQLite JDBC、Java 17 运行环境、初始化 SQL 和启动脚本。完整解压后即可运行。

| 文件或目录 | 作用 |
|---|---|
| `start-server.cmd` | 启动服务端 |
| `start-client.cmd` | 启动真实联网客户端 |
| `start-demo.cmd` | 预览本地界面 |
| `app/` | 应用及主题资源 |
| `lib/` | SQLite JDBC 运行依赖 |
| `runtime/` | Java 17 运行环境及许可文件 |
| `sql/init.sql` | 数据库初始化脚本 |
| `scripts/launch.ps1` | 选择运行环境和工作目录 |
| `VERSION.txt`、`SHA256SUMS.txt` | 源码版本、打包信息与文件摘要 |

GitHub 自动提供的 `Source code (zip)` 是源码归档。直接使用桌面程序时，下载带 `Windows-x64` 的便携包。

## 在本机体验

1. 解压完整 ZIP，进入解压目录。
2. 双击 `start-server.cmd`，看到 TCP 5050、UDP 5051 监听信息后，保持终端开启。
3. 双击 `start-client.cmd`，填写 `127.0.0.1` 和 `5050`。
4. 首次使用时，在登录页填写账号和密码，点击「创建账号」，设置昵称并确认，再点击「连接并登录」。
5. 再启动一个客户端，注册并登录另一个账号，处理好友申请后开始私聊，或创建群组并按群号加入。

## 两台电脑在局域网使用

一台电脑运行服务端，两台电脑分别运行客户端。双方接入允许终端互访的局域网。

在服务端电脑执行 `ipconfig`，查看正在使用的网卡的 IPv4 地址。另一台电脑在登录页点击「自动发现」，或填写该 IPv4 地址和 TCP 端口 `5050`。`127.0.0.1` 仅连接当前电脑。

| 用途 | 默认端口 |
|---|---|
| 登录、聊天、查询与附件 | TCP 5050 |
| 自动发现服务端 | UDP 5051 |

服务端防火墙需允许程序在当前局域网接收相应连接。可以在客户端电脑使用下列命令检查 TCP 连通性，将地址替换为实际服务端 IPv4。

```powershell
Test-NetConnection 192.168.1.100 -Port 5050
```

`192.168.1.100` 仅为示例。自动发现依赖局域网广播，无法发现时可手动连接。

## 从源码运行

需要 JDK 17 和 Maven 3.9.x，在 PowerShell 中执行。

```powershell
git clone https://github.com/1881188/jianxin-lan-chat.git
cd jianxin-lan-chat
mvn --batch-mode --no-transfer-progress clean verify
```

保留项目资源及 `sql/init.sql`，在项目根目录分别打开两个终端。

```powershell
# 启动服务端
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java

# 在另一终端启动真实客户端
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" "-Dexec.args=--real" exec:java
```

省略 `--real` 时进入本地界面预览模式。服务端默认绑定所有本机网络接口，控制台会输出数据库绝对路径和监听端口。

## 构建 Windows 便携包

在 Windows x64 上准备 JDK 17 与 Maven，将 `JAVA_HOME` 指向 JDK。使用已提交的工作目录运行打包脚本。

```powershell
powershell -NoProfile -File .\scripts\build-distribution.ps1
```

脚本执行 Maven `verify`，收集应用及运行依赖，用 jlink 构建 Java 运行环境，生成独立目录、ZIP 和校验文件，输出到 `outputs/packages/`。

验证运行包时执行下列命令，将路径替换为实际 ZIP 路径。

```powershell
powershell -NoProfile -File .\scripts\test-distribution.ps1 -ArchivePath "outputs/packages/实际文件名.zip"
```

检查使用独立解压目录、临时数据库及端口，验证启动入口、注册登录、数据库初始化、图片资源和窗口构造。

## 版本对应

| 内容 | 对应记录 |
|---|---|
| Windows 课程交付包 | [bb1f59b](https://github.com/1881188/jianxin-lan-chat/commit/bb1f59bd437dd86ef268eb8852f45d974ff20da4) |
| 保留的团队最终分支 | [codex/extended-features](https://github.com/1881188/jianxin-lan-chat/tree/codex/extended-features)，提交 `0e4243c` |
| 个人仓库默认分支 | 在团队最终提交基础上整理项目文档，应用代码及启动脚本一致 |

`bb1f59b` 到 `0e4243c` 的变化为报告说明与查询脚本，主程序、资源、数据库初始化和启动入口保持一致。

ZIP 的 SHA-256 为下列值，Release 同时提供 `.sha256` 校验文件。

```text
55a249e35c3d7ee37ddb5f3e1f447937a4b00accfe037012a091beb39dfa7105
```

## 数据保存、退出与迁移

服务端首次启动生成 `data/chat.db`，附件保存在 `data/attachments/chat.db/` 下。停止服务端使用终端中的 Ctrl+C。备份或迁移前先停服，再复制整个 `data` 目录。

新运行包不携带现用账号、聊天数据库或上传附件。单独启动客户端不会在该电脑生成服务端聊天库。

## 为什么便携包比源码大

课程交付包约 67 MB。压缩后的组成约为 Java 运行环境 32 MB、SQLite JDBC 14 MB、应用与资源 20 MB，余下为脚本和元数据。源码仓库保存项目代码、图片和版本记录，构建时由 Maven 获取依赖。

下载新版本运行包时，会再次下载该版本携带的运行环境和依赖。Git 拉取或合并源码仅传输所需的 Git 对象，运行包下载量不会累计成为源码仓库大小。
