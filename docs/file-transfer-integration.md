# 文件传输正式整合与多机验收

日期：2026-09-21。整合分支：`codex/file-transfer-integration`。

## 整合来源和实现

- A：`codex/file-transfer-server` / `1965d44`，协议、状态机、转发和清理。
- B：`feat/file-transfer-persistence` / `2095716`，SQLite 原子创建、CAS 和重启清理。
- C：`feat/client-file-transfer` / `a6ebd9e`，PR #9，真实客户端磁盘收发与 Swing 文件窗口。

ServerApplication 已使用 FileTransferService 适配 FileTransferStore；初始化数据库后、开放连接前处理遗留 REQUESTED/TRANSFERRING/VERIFYING。正式路由已注册 FILE_REQUEST/ACCEPT/REJECT/DATA/COMPLETE/ABORT。FILE_STATUS 仍只由服务器发送。

ChatServer 拥有协调器生命周期；启动端口失败、正常关闭都会关闭协调器。awaitTermination 同时等待接收线程和文件定时/清理线程退出。ServerMain 在退出时等待最多 15 秒，超过时报告。每个数据库只能供一个活动服务器实例使用，不能同时开第二个实例执行启动遗留清理。

文件仍保存在接收方电脑，不存储于服务器。数据库 storage_path 是逻辑提示，不是接收端实际绝对路径。

验证结果：JDK 17 全量 `clean verify`，225 项测试通过，0 失败、0 错误。随后仅修正帮助文案并重新编译打包。

## 自动化验证范围

ProductionFileTransferTest 使用临时 SQLite、正式 ServerApplication、真实 ChatClient 和真实临时文件：

- 0、1、32768、32769、10485760 字节的接收文件逐字节相同，双方完成通知与 SQLite COMPLETED 一致。
- 文件请求存储认证用户名；文件行不混入文本历史。
- 拒绝为 REJECTED；取消为 FAILED；释放名额后可重试。
- 反向传输及同连接发送聊天消息。
- 关闭服务器处理待接收记录；模拟崩溃遗留记录在下次启动变 FAILED，已完成记录保持 COMPLETED。

其余 A/B/C 测试继续覆盖异常分片、摘要错误、目标重名、事务回滚、并发终态、数据库异常和慢接收端。本机自动测试不代替多台电脑的网络/防火墙及人工 UI 验收。

## Eclipse 操作与下一步

三人统一更新到本整合分支（不是 main 或只更新 C 分支）；保留现有 data/chat.db，不提交数据库或接收的私人文件。已存在未提交代码时先保留，勿直接覆盖项目。

A 先停止旧服务器：Eclipse 下方 Console 工具栏点红色方块；若有多个 Console，切到 ServerMain 对应控制台。左侧选中 java-chat-system，按 F5；右键项目 → Maven → Update Project… → 勾选该项目 → OK。等待右下角构建结束。若有红叉，先查看 Window → Show View → Problems，不要忽略编译错误继续运行。

展开 src/main/java → com.team.chat.server → ServerMain.java，右键 → Run As → Java Application。确认 JRE 为 JDK 17，日志含 FILE_REQUEST、FILE_DATA、FILE_COMPLETE、FILE_ABORT。不要同时运行两个服务器。

B/C 运行 src/main/java → com.team.chat.client → ClientMain.java：右键 → Run As → Run Configurations…，在 Java Application 中选对应 ClientMain，Arguments 的 Program arguments 填 `--real`，JRE 选 JDK 17，点 Run。连接 A 当前 WLAN IPv4，端口 5050（不能沿用此前热点 IP 而不检查）。分别登录不同账号。

先发一个不含个人信息的小 txt 文件：打开文件传输窗口，选择对方账号和文件；接收方接受并选择未存在的保存文件名。核对双方显示完成、文件内容相同、Navicat file_record 为 COMPLETED。然后逐项验证反向、拒绝、取消、断线重连、空文件、10 MiB 文件及边传边聊。不要把“等待校验”或进度 100% 当成成功。

多机验收仍待用户与队友实际执行；跨电脑历史分页/去重也保留待验收。main/develop 尚未合并本轮整合。

## 2026-10-10 后续验收：空文件（用户反馈）

当前统一版本 codex/heartbeat-integration，代码基线 5c7f1d9。历史版本号及测试数量保留为当时记录，不代表当前总数。

用户使用 .tools/acceptance-fixtures/空文件测试.txt 发起双机传输，确认对方正常接收，并在文件属性中确认大小为 0 字节。本轮未单独反馈发送/接收双方的最终完成提示，不能代替数据库 COMPLETED 核对。0 字节文件接收与大小检查通过；10 MiB 边界及超限拒绝仍待手工验证。

本轮排除旧 Eclipse 编译环境问题：项目开启 --release 且编译级别 16 时 HexFormat 不可解析。取消 --release 后仍失败，进一步发现编译库为 JavaSE-16，虽然运行配置已经使用 JDK 17。已将 A 本机项目编译库明确指向已安装 JDK 17，关闭三个旧 ClientMain、重新编译；JDK 17 直接调用空文件 prepare 得到大小 0 和标准空内容 SHA-256。用户刷新/清理并重新启动后，确认接收成功。公共协议、摘要校验和文件实现没有因此修改。

Eclipse 修复细节见 [JDK 17 编译与运行配置](eclipse-jdk17-troubleshooting.md)。本机 .classpath/.settings 属于忽略的本地配置，不上传并覆盖队友环境。本次只补验收记录，未重新执行全量单元测试。

## 2026-10-10 后续验收：10 MiB 上限（用户反馈）

使用本机 .tools/acceptance-fixtures/10MiB边界测试.bin，源文件实际大小为 10,485,760 字节。用户针对“双方显示完成、收到文件大小为 10,485,760 字节”明确反馈本次正常，记录为双机 10 MiB 上限传输与最终界面状态通过。本轮未额外取得接收端独立摘要值或数据库终态核对，不扩大验收结论。

首次尝试出现“服务器未确认成功：无法发起文件传输”。核对服务端源代码，该文案当前仅在接收账号无在线会话时返回 USER_OFFLINE；文件大小符合策略。指导核对接收账号和在线状态后，用户反馈重试正常。本轮没有为此修改文件传输实现。

下一项是 10,485,761 字节的超限拒绝；还需验证传输中实际断网、恢复后新请求及传输时聊天。此前成功场景保留，不重复全量人工验收。

## 2026-11-02 超限文件准备阶段拒绝

用户选择已核实为 10,485,761 字节的测试文件，提供提示：“文件无法发送：请选择合法名称、不超过 10 MiB 的普通文件”。记录客户端超过上限 1 字节的本地拒绝通过；未额外确认接收端无邀请，也不代表本轮向服务器注入超限协议请求。该提示无需修改文件实现。用户随后明确精简已通过的重复测试，未执行的其他边界保持未确认而非判为失败。
