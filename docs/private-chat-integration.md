# 正式私聊联调

当前分支 feat/server-stage1-integration 已接入 A 的 PrivateMessageHandler、B 的 MessageService/JDBC 和 C 的真实客户端。原有测试账号保存在 data/chat.db 中，无需重新注册。

## 消息顺序与状态

1. 服务器从会话取得真实发送者，覆盖客户端 sender，并将输入状态归一为 PENDING。
2. 校验非空正文、长度不超过 4000 个 Java 字符、接收者不为空。未登录返回 NOT_AUTHENTICATED；接收者离线返回 USER_OFFLINE，不入库。
3. 调用 B 的 savePrivate，保存为 delivered=0；失败返回 DATABASE_ERROR，不转发。重复 messageId 受唯一约束拦截，不重复转发；当前不提供幂等成功回执或自动重试。
4. 向在线接收者写出消息；失败保留未投递记录，返回连接中断提示，暂不自动补发。
5. 写出成功后 markDelivered 更新数据库为 delivered=1；如果更新失败，提示消息已写出但状态保存失败，不伪造成功回执。
6. 全部成功后，以原 messageId、内容、时间向发送者回显 PRIVATE_CHAT/DELIVERED。C 的界面按 ID 去重并更新状态。写出不等于已读，也不等于客户端应用确认；尚未实现应用层接收确认。

接收者收到的是 PENDING 数据消息，发送者成功回显为 DELIVERED。ResultMessage 没有请求 ID，因此错误是通用提示，不能可靠定位多条并发待发消息中的某一条；当前不据此把某条气泡标成 FAILED。后续若需要精确失败回执，应共同审查协议扩展。

## Eclipse 本机操作

1. 关闭旧客户端、停止旧 ServerMain；选中项目按 F5 刷新，等待构建结束。
2. Run → Run Configurations → Java Application → ServerMain，确认 JRE 为 JDK 17，点击 Run。
3. 日志应含 PRIVATE_CHAT 和 Registration, login and persistent private chat are ready。
4. 分别运行“客户端1”和“客户端2”，真实模式下登录 alice_test、bob_test，不需再注册。
5. 小明窗口选左侧小红，在底部输入“你好，小红，这是第一条真实私聊”，点击发送；小红应收到一次，小明气泡应更新投递提示。
6. 小红回复一条，确认小明收到。保存两边截图作为手工验证记录。

## 数据库查看

Navicat 打开项目实际 data/chat.db，手动刷新 message 表。也可执行只读查询：

```sql
SELECT message_id, sender, receiver, content, sent_at, delivered
FROM message ORDER BY sent_at DESC LIMIT 20;
```

应看到对应两条记录，成功消息 delivered=1。不要手动插入记录代替 Java 功能。持久化历史查询界面尚未接入，重开客户端不会自动展示数据库旧消息。

## 验证结果

JDK 17 下 clean verify：96 项通过。新增 5 项正式组装测试覆盖 C 真实客户端双向私聊与 SQLite 内容、离线不入库、INSERT 失败不转发、UPDATE 失败不回显成功、真实发送者覆盖、空白/超长拒绝及重复 ID 不重复投递。

注册、正确登录、在线列表、退出更新、重复登录、错误密码、双向私聊 UI、Navicat 入库对照和重启持久化均已由用户手动验证。2026-09-20 手机热点下跨电脑登录、双向私聊、5 分钟持续聊天、UDP 自动发现、断线提示及服务器恢复后重新登录聊天通过。详见 [阶段 1 验收记录](stage1-acceptance.md)；不包含后续群聊、历史界面、文件传输或所有网络环境验收。
