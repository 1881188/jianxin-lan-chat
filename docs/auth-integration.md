> 后续更新：正式私聊已接入，当前共 96 项测试通过；以下是注册登录阶段记录。最新私聊操作见 private-chat-integration.md。

# 正式注册登录联调

分支 feat/server-stage1-integration 汇集 A 网络层、B 的 bd8f569 业务契约及 C 的 863063e 客户端，尚未合入 develop。

ServerMain 使用 ServerApplication 创建数据库和真实处理器；默认从项目根目录读取 sql/init.sql，初始化 data/chat.db。测试使用临时目录，不修改正式数据库。每次连接启用外键，密码由 B 的 PBKDF2 服务保存摘要和盐。

注册返回 REGISTER_RESULT；重复用户名对应 DUPLICATE_USERNAME。登录错误对应 LOGIN_RESULT/AUTHENTICATION_FAILED，重复登录对应 LOGIN_RESULT/DUPLICATE_LOGIN。空字段返回 ERROR/INVALID_REQUEST，数据库失败返回 ERROR/DATABASE_ERROR，响应不包含底层 SQL 或密码。

登录时先预留用户名防止并发重复登录，再写出 LOGIN_RESULT，成功后发布在线会话并安排广播。网络发送不占用会话成员锁，发送失败释放预留并关闭连接。注册不会自动登录。

## Eclipse 操作

1. 停止旧的服务器进程，选中项目按 F5 刷新；必要时 Maven → Update Project。
2. 运行 com.team.chat.server.ServerMain，工作目录设为项目根目录。应看到 SQLite initialized、TCP/UDP 监听及 REGISTER、LOGIN 处理器信息。
3. 运行 com.team.chat.client.ClientMain，在界面模式中选择“真实连接 · 局域网服务器”；也可在 Run Configurations 的 Program arguments 填写 --real。
4. 同机地址使用 127.0.0.1、端口 5050，创建临时测试账号，然后使用该账号登录。也可使用自动发现。
5. 再开一个客户端验证另一用户登录、在线列表以及重复登录提示。不要使用个人常用密码。

当前只验收注册、登录、在线列表和退出。私聊尚未注册处理器，已登录发送会返回 UNSUPPORTED_MESSAGE；此时不要把演示模式的模拟回复当作真实聊天。

## 已验证

JDK 17 Maven clean verify 共 91 项通过。新增正式组装集成测试使用 C 的 ChatClient 和临时 SQLite，覆盖注册、重复注册、错误密码、正确登录、重复登录、两个用户上线、退出广播、账号重登、密码摘要、重启持久化以及数据库失败后固定错误反馈与恢复。

该自动验证不替代 Eclipse 手动界面验收或跨电脑网络验收。下一步接入 MessageService 与正式私聊转发。
