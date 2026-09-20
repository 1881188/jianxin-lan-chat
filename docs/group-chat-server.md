# A：固定测试群消息处理器

> 整合更新：codex/group-chat-integration 已接入 B 的 JDBC 群成员及 C 的群聊界面；下文保留原交接记录。当前运行步骤与限制见 [正式群聊整合说明](group-chat-integration.md)。

分支：codex/group-chat-server；基于阶段 1 集成分支。固定测试群方案已获用户同意。此交付为 A 的处理器与公共 DTO 补齐，不是完整群聊功能上线。

## 已实现

- GroupMessage 增加完整字段构造方法和 withSender，保留原有构造、序列化字段及 serialVersionUID。替换 sender 时保留 messageId、timestamp、protocolVersion，防止发送者伪造并支持 C 去重。
- GroupMessageHandler 依赖 SessionManager、B 的 GroupRepository 和 MessageService。
- 未登录返回 NOT_AUTHENTICATED；正文空白或超过 4000 字符返回 INVALID_REQUEST。
- 群不存在或发送者非成员返回 GROUP_PERMISSION_DENIED，不保存、不转发。
- 读取成员集合并确认包含发送者，再调用 saveGroup；查询/保存失败返回脱敏 DATABASE_ERROR，不广播。
- 保存成功后回显给在线群成员，包括发送者。离线成员跳过；任一成员写出失败关闭其会话，继续向后续成员发送。
- 重复 ID 由现有数据库唯一约束拦截，不重复广播；错误回执没有请求 ID，因此暂不支持自动重试或逐条失败标记。
- 不更新单一 delivered 标志，回显仅表示已保存并返回该连接，不表示全员送达或已读。

## 与 B 对接

提供实现 GroupRepository 的 SQLite 仓储及固定群初始化结果（实际群 ID、群名、成员用户名），确认与消息仓储使用同一个数据库。固定成员集合应在本轮发送期间保持稳定；未来动态加退群需提供事务化成员校验/快照契约，当前处理器多次查询不承诺并发成员变更的原子性。

测试仅用 MemoryGroupRepository 作为成员数据替身，消息写入临时 SQLite。测试夹具中的建群 SQL 不是生产初始化入口，不应复制到真实数据库代替 B 的实现。

## 与 C 对接

发送 GroupMessage(sender, groupId, content)，真实身份由服务器覆盖。按 groupId 区分会话、按 messageId 去重。服务器回显包括发送者，第一版可在收到回显后显示自己的消息，避免额外的本地重复气泡。群消息没有 deliveryStatus，不能照搬私聊“已送达”标签；可表示已保存。成员权限错误用通用错误提示展示。

C 仍需实现真实 sendGroup 和群会话界面；当前 ChatClient 的该方法仍为未开放提示。

## 接入生产的最后步骤

B/C 交付并核对后，由 A 在 ServerApplication 中注入 B 的真实群仓储，注册 GROUP_CHAT 到 GroupMessageHandler，并更新 ServerMain 的能力日志。当前入口保持阶段 1 功能，未注册群聊；不能仅看到处理器源码就认为能在界面群聊。

随后用至少三个客户端验证群成员多方收发、非成员拒绝、消息入库、离线成员及断线恢复。此阶段不实现创建群/加群的网络协议，不自动修改既有测试账号或正式数据库。

## 自动化验证覆盖

GroupMessageHandlerTest 使用真实回环 Socket、现有序列化过滤器/路由、临时 SQLite 与内存成员仓储，覆盖三名在线成员和离线成员、伪造身份修正、ID/时间保持、非成员及不存在群、未登录、非法正文、SQL 写入失败、重复 ID、成员查询失败和单个连接写出失败。无外部服务依赖，不使用正式 data/chat.db。

验证结果：2026-09-20，JDK 17 下 scripts/maven.ps1（clean verify）共 103 项通过，0 失败、0 错误；其中新增群聊测试 7 项。尚未进行群聊 Swing 或跨电脑人工验收。
