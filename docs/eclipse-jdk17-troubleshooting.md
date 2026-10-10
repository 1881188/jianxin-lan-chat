# Eclipse：JDK 17 编译与运行配置

适用问题：文件窗口停在准备阶段，Console 显示 HexFormat cannot be resolved / Unresolved compilation problem。文件准备尚未完成，不能将此误判为接收方没接文件或网络超时。

## 必须分别核对的设置

运行 JRE、项目编译库和编译级别是三个设置。Run Configurations 已选择 JDK 17，并不保证 Java Build Path 也用了同一个 JDK。

1. Window → Preferences → Java → Installed JREs，确认已添加真实 JDK 17 目录；有多个 JRE 时按路径辨认。
2. 右键项目 → Properties → Java Build Path → Libraries，选 JRE System Library → Edit；选择 Alternate JRE，再选择步骤 1 的 JDK 17 → Finish。不要让当前测试项目仍指向 JavaSE-16 的旧库。
3. Properties → Java Compiler：支持 Java 17 的 Eclipse 选择编译级别 17。当前 A 的旧 Eclipse 下拉最高只有 16，可临时在已明确选中 JDK 17 库的前提下取消 Use '--release' option；仅取消此项而库仍是 16，不足以修复。
4. Run → Run Configurations → 对应 ClientMain/ServerMain → JRE，也选择 JDK 17。真实客户端 Arguments 填 --real。
5. 关闭旧客户端。刷新项目 F5，Project → Clean，等构建结束，再启动一个新 ClientMain。若已有多个旧进程，只关闭此项目的客户端，避免同账号旧连接干扰。

临时兼容方案不改变 pom.xml 的正式 JDK 17 要求。最终交付建议采用支持 Java 17 的 Eclipse；旧 Eclipse 的 Maven → Update Project 可能恢复不匹配的环境选项，更新后重新核对上述设置。不要忽略编译错误点击继续运行。

## 本次已定位的事实（2026-10-10）

A 本机 .classpath 原先指向 JavaSE-16，项目 compiler source/compliance 为 16；运行中的 ClientMain 是 JDK 17。取消 --release 生效后仍报相同错误。把本机编译库改为已注册的 jdk-17.0.20.1+1 后，JDK 17 Maven clean compile 成功；直接调用空文件 prepare 成功，用户刷新重启后确认对方正常接收 0 字节文件。

上述 .classpath/.settings 为本地忽略文件，不提交到公共分支。其他电脑按各自安装位置配置，不照搬 A 的绝对工具路径。
