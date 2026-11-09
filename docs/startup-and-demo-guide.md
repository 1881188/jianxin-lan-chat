# 见信：启动、使用与答辩演示说明

适用统一分支：`codex/extended-features`。当前界面已获用户认可，以下按功能名称说明；最终截图待统一汇入。

使用成品 Windows 运行包时，全部解压后双击 `start-server.cmd` 或 `start-client.cmd` 即可，完整包自带 Java 17。下面的 Eclipse/Maven 步骤供源码开发使用。运行包构建与检查见 [运行包说明](runtime-package.md)。

主窗口最左侧为“我的好友、群聊、在线用户、更多”四个纸签；联系人列表位于搜索框下方。最新 UI 调整及重新构建步骤见 [C 界面细节交接](client-ui-final-polish.md)。

## 运行环境和目录

- JDK 17、Maven 3.9.x、UTF-8；使用支持 Java 17 的 Eclipse，或通过 Maven 构建。
- 一台电脑运行服务器，其他电脑运行客户端；同机可启动多个客户端，但登录不同账号。
- 运行工作目录为包含 `pom.xml`、`sql`、`src` 的项目根目录。服务端初始化 SQLite，无需单独安装数据库服务；Navicat 仅用于查看数据。
- TCP 5050 用于聊天，UDP 5051 用于发现服务器。服务器保存 `data/chat.db`；附件字节保存在 `data/attachments/chat.db/`。客户端保存下载文件时自行选择位置。

## Eclipse：第一次导入

1. 从统一分支取得源码，解压到独立目录，确认该层能看到 `pom.xml`。
2. Eclipse 顶部选择 **File → Import… → Maven → Existing Maven Projects → Next**。
3. **Root Directory → Browse…** 选择含 `pom.xml` 的目录；勾选识别出的项目，点击 **Finish**，等待依赖下载和构建。
4. **Window → Preferences → Java → Installed JREs** 添加 JDK 17；项目 **Properties → Java Build Path → Libraries** 中的 JRE 库和 **Run Configurations… → JRE** 也使用它。
5. 支持 Java 17 的 Eclipse 将项目 **Java Compiler** 设为 17。A 的旧 Eclipse 如下拉最高仅 16，沿用已调通的本机设置，具体见 [旧 Eclipse 排查](eclipse-jdk17-troubleshooting.md)；不要忽略编译错误继续运行。

## Eclipse：启动服务器

1. 左侧展开项目 **src/main/java → com.team.chat.server**。
2. 右键 **ServerMain.java → Run As → Java Application**。若弹出入口选择，选 **ServerMain - com.team.chat.server** 并点 **OK**。
3. 第一次使用会创建数据库与表；不要求手工执行 Navicat SQL。看 Console 中数据库绝对路径是否符合当前项目。
4. 出现以下内容后，保持服务器运行：

```text
TCP listening on 0.0.0.0:5050
UDP discovery listening on port 5051
RESUME_REQUEST ready: ...
```

只运行一个正式服务器。`FixedGroupSetupMain` 是可选的固定群准备工具，不是服务器入口；当前可以直接用界面创建群，无需每次执行该工具。

## Eclipse：启动真实客户端

1. 展开 **src/main/java → com.team.chat.client**，右键 **ClientMain.java → Run As → Java Application**。首次创建的默认配置可能进入演示模式。
2. 顶部 **Run → Run Configurations… → Java Application**，选中刚创建的 ClientMain 配置，可将名字改成“客户端”。
3. 右侧 **Arguments → Program arguments** 填 `--real`；它不放在 VM arguments。**Working directory** 使用该项目根目录。点击 **Apply → Run**；关闭先前演示窗口。
4. 服务器也在本机时，登录页地址填 `127.0.0.1`、端口 `5050`。其他电脑填服务器电脑当前的 **WLAN IPv4 地址**，或先点击自动发现。
5. 新库先注册账号、密码和昵称，再登录。旧库使用原账号；同一账号不能在两端同时正常登录。不在公开说明中保存测试密码。
6. 同机第二客户端可在 Run Configurations 中复制客户端配置，命名“客户端2”，保留 `--real`，使用另一个账号运行。

更新同一项目后：先关闭旧客户端、停止旧服务器，选中项目按 F5，**Project → Clean…** 只勾选聊天项目，构建结束后重启服务器及客户端。旧 Eclipse 不要机械执行 Maven Update Project，避免恢复不匹配的 Java 设置。不要把另一份 ZIP 解压覆盖正在运行的源码和数据。

## Maven 启动（可作为 Eclipse 的替代方式）

在项目根目录打开 PowerShell。已安装 JDK/Maven 时先确认 `java -version` 与 `mvn -version` 均指向 JDK 17。首次准备执行：

```powershell
mvn --batch-mode --no-transfer-progress verify
```

一个终端运行服务器，保持终端开启：

```powershell
mvn "-Dexec.mainClass=com.team.chat.server.ServerMain" exec:java
```

另一个终端运行真实客户端：

```powershell
mvn "-Dexec.mainClass=com.team.chat.client.ClientMain" "-Dexec.args=--real" exec:java
```

A 已有项目本地工具时，可将上述 `mvn` 替换为 `powershell -NoProfile -ExecutionPolicy Bypass -File scripts/maven.ps1`，保留后面的参数。无参数调用该脚本默认 clean verify；运行中的系统不需要重复执行它。普通 JAR 未打入 SQLite/JUnit 等依赖，不将 `java -jar target/...jar` 作为现有启动方式。

## 局域网连接检查

服务器电脑按 **Win + R → 输入 cmd → 回车 → 输入 ipconfig**，取当前 WLAN 的 IPv4。IP 随网络改变，不把曾使用的地址写成永久服务器地址。

队友在 PowerShell 输入下式，将占位文字替换为实际 IPv4：

```powershell
Test-NetConnection <服务器IPv4> -Port 5050
```

`TcpTestSucceeded : True` 才表示端口可达。False 时先确认服务端运行、两端连接同一可互通网络，以及 Windows 防火墙允许当前 Java/TCP 5050；UDP 自动发现还需 UDP 5051。不要关闭整个防火墙。校园/访客 Wi-Fi 可能隔离终端，可换双方都能互通的热点。能 ping 通不等于 TCP 端口可达。

## 常规功能的演示顺序

这是答辩排练顺序，不是要求重新全量验收。提前准备不同账号、一个小文本文件和已有群，使用真实连接。

| 步骤 | 操作 | 展示重点 |
| --- | --- | --- |
| 1 | 服务器启动，两端登录；打开在线用户 | 当前在线状态来自服务器；可查看个人资料 |
| 2 | 搜索一个注册账号/昵称，查看资料、申请好友；对方在“我的好友 → 新的朋友”同意 | 可向离线账号申请；陌生人不自动进入好友列表 |
| 3 | 好友之间发文字及图片表情 | 备注/昵称显示、头像、草稿、消息原文持久化；接收确认不代表已读 |
| 4 | 左侧群聊创建群，另一个账号按真实群号加入，发消息、查看成员 | 群权限、成员资料、未读圆点；第三位同学可加入展示三人群聊 |
| 5 | 当前聊天顶部加载更早消息；“查找记录”组合日期、类型、关键词并定位 | 分页与搜索是同一会话的不同浏览方式；日历标出匹配日期 |
| 6 | 私聊回形针或群聊发送附件，另一端点击卡片下载 | 服务器保存后可稍后下载，单文件最多 10 MiB，SHA-256 校验；不再要求在线接受 |
| 7 | 有时间时展示已验证的断 Wi-Fi 恢复 | 只断接收端，服务器不停；检测可能需 60–75 秒，自动恢复保留草稿并补收 |

课堂演示时长尚未给定，可按老师时限缩减；不为了展示等待长时间断网而挤掉四项核心功能。离线留言也可用接收者退出登录、发送者发送、接收者重新登录的短流程展示。

## 数据与退出

客户端主动退出不会触发自动重连。服务器停止时，在 Eclipse Console 选择 ServerMain 对应运行项，点红色方块；在 Maven 终端按 Ctrl+C。服务器重启或恢复凭证过期后需要密码重新登录，属于当前设计。

完整备份先停止服务器，再一起复制数据库和对应附件目录。正常启动不会删除旧数据。新环境空库没有测试账号、好友或固定群，按界面注册、申请、建群即可。

| 常见现象 | 处理 |
| --- | --- |
| Address already in use / BindException | 停止原来的 ServerMain，只保留一个服务端；不直接结束身份不明的 Java 进程 |
| HexFormat cannot be resolved / class version 不兼容 | 核对编译库、运行 JRE 与 JDK 17，见 Eclipse 排查文档；刷新并重建后运行 |
| 无法找到 sql/init.sql 或创建到另一份 chat.db | 核对运行工作目录和 Console 的数据库绝对路径 |
| 看不到好友或私聊受限 | 用搜索/在线用户查看资料，申请并由对方同意；旧聊天不自动转成好友 |
| 找不到断网提示 | 看接收端私聊主窗口底部输入框下方的小字；重连期间“更多”有停止自动重连 |
| 文件卡片显示服务器已保存 | 表示上传已保存；接收端点击下载、完成校验和落盘后才是本机下载完成 |
