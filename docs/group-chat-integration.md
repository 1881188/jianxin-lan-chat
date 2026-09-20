# 正式群聊整合与 Eclipse 验收

整合分支：codex/group-chat-integration。已合入 B 的 feat/group-service（9875d2c）和 C 的 feat/group-chat-ui（PR #7），保留双方提交历史；未合并远程 PR 或 main/develop。

## 正式接线

ServerApplication 使用同一 DatabaseManager 创建 JdbcGroupRepository、JdbcMessageRepository，注册 A 的 GroupMessageHandler。生产路径读取真实 SQLite 群及成员，不使用 MemoryGroupRepository。处理器沿用现有 GroupRepository 校验；GroupService 用于受控固定群初始化。成员在本轮保持固定，不承诺动态加退群的事务快照。

ServerMain 能力日志包含 GROUP_CHAT。FixedGroupSetupMain 是一次性本地管理入口，与常驻服务器分开运行，不会自动注册用户。重复运行调用 B 的 ensureFixedGroup，返回原群并补齐成员。数据库故障可能留下待补齐的群成员，修复后可重跑；不要并发启动多个初始化工具。本轮初始化不宣称群及全部成员是单个原子事务（B 保证群和群主一起创建）。

## 1. 更新项目并启动服务器（A）

1. 停止旧 ServerMain 和客户端；队友保存自己的开发成果后获取此整合分支，勿覆盖未提交代码。
2. Eclipse 左侧选中项目，按 F5，等待构建完成。必要时右键项目 → Maven → Update Project。
3. Run → Run Configurations → Java Application → ServerMain；JRE 选择 JDK 17，Arguments 中工作目录使用含 pom.xml、sql 文件夹的项目根目录。
4. 点击 Run，确认日志包含 GROUP_CHAT。仍使用 TCP 5050、UDP 5051。

## 2. 准备三个账号

使用真实客户端连接当前服务器，保留已有 alice_test、bob_test。第三名测试成员账号为 carol_test，昵称可用小绿；通过登录页填写账号、自选测试密码后点击创建账号，在弹窗填写昵称。注册成功即可，不需直接改数据库。

如果账号已存在，使用其现有密码，不重置或覆盖账号。每个账号只登录一次；三台客户端进程可运行在两台电脑上。

## 3. 在服务器电脑创建固定群

1. Eclipse：Run → Run Configurations → 双击 Java Application 新建配置。
2. Name 填“初始化固定群”；Project 选择当前 java-chat-system。
3. Main class 填 com.team.chat.server.FixedGroupSetupMain。
4. JRE 选择 JDK 17。Program arguments 留空；Working directory 与 ServerMain 完全相同。
5. 点击 Apply → Run。该程序打印后正常结束，服务器仍继续运行。
6. 先核对打印的 SQLite database 路径与 ServerMain 相同，再记录 Fixed group ready. Group ID: 后的真实群号。
7. 群名“阶段二测试群”；成员 alice_test、bob_test、carol_test；alice_test 为群主。不能假定群号为 1。

如提示账号不存在，先在连接该服务器的真实客户端完成注册，再重跑。不要运行队友电脑上的初始化工具，否则操作的是队友本地数据库。

## 4. 三人群聊

1. 三个客户端使用 --real，分别登录三个账号。A 本机可连接 127.0.0.1，队友使用当前服务器 WLAN IP 或自动发现。
2. 各自点击主窗口右上角“群聊空间” → “＋ 打开群会话”。
3. 群号填初始化输出的实际值，本地备注可填“阶段二测试群”，点击确定。这不会创建群或更改成员资格。
4. 三人轮流发不同内容，每次另外两人及发送者自己均应只显示一次，输入框在回显后恢复。
5. 群回显表示服务端已保存并返回该连接，不是全员已送达或已读；数据库 delivered=0 是当前群聊语义，不能据此判失败。

## 5. 人工验收结果（用户逐项反馈）

本轮用户已实际初始化群 1，成员为 alice_test、bob_test、carol_test，并确认多机三人收发正常、第三人重新登录后聊天正常、SQLite 群消息内容对应、5 分钟群聊全程正常，以及服务器重启后无需重新初始化即可继续三人聊天。不存在群和 outsider_test 非成员发送均返回“群不存在或你不是该群成员”。

证据边界：非成员拒绝提示已确认，但其他三个窗口是否完全未收到该条消息没有单独明确回复；离线期间剩余两人聊天也没有单独明确确认，保留为人工验收补项，相关自动化场景已有覆盖。截图和逐项反馈来自用户，不代表助手直接操作三台客户端。关闭客户端再打开不会自动加载数据库历史，这是后续历史查询功能。

只读查询（将群号换成真实值）：

```sql
SELECT group_id, username, role FROM group_member ORDER BY group_id, username;
SELECT message_id, sender, group_id, content, sent_at, delivered
FROM message WHERE type = 'GROUP_CHAT' ORDER BY sent_at DESC LIMIT 30;
```

## 自动验证范围

ProductionGroupChatTest 使用正式 ServerApplication、B 的 JDBC 群/消息仓储和三个真实 ChatClient，验证实际群号非 1 的情况、三人轮流发送、成员持久化、非成员及不存在群拒绝、缺账号不创建用户或半成品群、服务器重启后不重新初始化仍可聊天、离线成员不阻断转发。所有数据库均在临时目录，未操作用户正式 data/chat.db。自动测试不等于 Swing 多机人工验收。

验证结果：2026-09-20，JDK 17 下 scripts/maven.ps1（clean verify）117 项通过，0 失败、0 错误；包含新增 3 项正式群聊整合测试。该自动化运行未触碰正式数据库；随后用户已在 Eclipse 完成初始化与上述人工验收。
