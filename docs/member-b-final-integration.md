# B 收尾材料：A 整合与复核

日期：2026-11-02。统一分支：codex/heartbeat-integration。

## 纳入范围

B 提交 1f843e2 直接基于 A 的 265aba0。A 审阅测试、只读 SQL、ER/字段约束及交接说明后，以快进方式纳入统一联调分支。生产 Java 代码、公共协议、数据库表结构均未修改，无需重做业务接线。未改 main/develop 或队友分支。

- [B 原交接](member-b-final-handoff.md)：保留 B 的原始交付范围和证据边界。
- [数据库设计](database-design.md)：报告素材，不代替最终课程报告。
- [一致性核对 SQL](../sql/check-consistency.sql)：只查询，不修复、不修改业务数据。

## A 对本机已有数据库的只读复核

读取路径：E:/AgentworkE/aJava课程设计/data/chat.db，与此前 ServerMain 输出的路径一致。本次通过 Python SQLite 以 mode=ro、query_only 和只读事务执行 B 的一致性 SQL，没有创建或初始化数据库，没有运行启动清理，没有读取密码摘要/盐或输出私人聊天正文。

- 一致性查询返回 0 行：本 SQL 覆盖的外键、文件元数据/请求对应、状态、大小/逻辑路径及消息类型/目标检查未报告问题。
- 文件记录汇总：COMPLETED 6 条、FAILED 1 条、REJECTED 1 条。
- 0 字节和 10,485,760 字节文件各有 1 条 COMPLETED 记录，补充此前用户界面与接收大小反馈。

这是 A 对当前本机文件的只读结果，不等于 B 已在 Navicat 现场完成验收，不证明所有消息内容正确，也不代替重启和多机测试。历史 FAILED/REJECTED 是合法终态，不能仅因存在这些记录就判为故障。未将数据库、消息正文或文件内容上传 GitHub。

## 构建

整合后使用项目 JDK 17 / Maven 执行 verify：242 项测试通过，0 失败、0 错误、0 跳过，JAR 构建成功。包含 B 新增 5 项测试；测试使用临时库，不接触上述实际数据库。

## 接下来现场操作

1. A 在 Eclipse 运行唯一 ServerMain，确认本次 SQLite initialized 路径。不要为核对另启动第二个服务器。
2. 在 A 电脑的 Navicat 打开这个精确路径的 SQLite 文件。先执行 PRAGMA database_list，确认 main 的 file 路径一致。
3. 打开 sql/check-consistency.sql 到查询编辑器，执行查询；0 行只表示该 SQL 的检查项通过。不要运行任何 UPDATE/DELETE 修复。
4. 按 B 原交接核对刚发送的私聊/群表情原文、历史及文件终态，再由 A 在无活动传输时安排一次停止/重启复核。没有实际执行的步骤不能提前标记通过。

上次待确认的超限拒绝、传输中物理断网、边传边聊及多机历史分页继续保留，见 requirements-audit.md。B/C 无需因本轮新增协议接口；可以并行整理报告素材和最终截图。

## 2026-11-02 Navicat 现场核对（用户逐项确认）

- 用户在 Navicat 执行 PRAGMA database_list，确认 main 的路径与 E:/AgentworkE/aJava课程设计/data/chat.db 一致。
- 执行 B 的完整只读一致性查询，用户反馈返回 0 条记录。本 SQL 覆盖的检查项通过。
- 查询 file_record 中大小为 0 或 10485760 的记录，用户确认空文件测试.txt 的大小为 0、10MiB边界测试.bin 的大小为 10485760，且两条状态均为 COMPLETED。

以上是用户在 Navicat 实际操作后的确认，与 A 之前的 Python 只读复核分别记录。未取得截图或数据库导出，不上传私人数据。随后用户执行表情查询，确认同时有 PRIVATE_CHAT 和 GROUP_CHAT，content 为完整表情标记；执行历史终态查询，确认同时有 REJECTED 和 FAILED 记录。仅确认这些终态存在，未逐条将 FAILED 对应到某次取消或断网操作。重启复核见下节；不将只读查询扩大为全部多机端到端场景已通过。

## 2026-11-02 唯一服务端重启后复核（用户反馈）

用户按步骤停止旧服务端，再启动唯一 ServerMain；提供日志显示 SQLite initialized 仍为同一 data/chat.db，TCP 5050、UDP 5051 正常监听。随后在 Navicat 重新执行查询：

- 文件记录共 8 条，6 条 COMPLETED、1 条 REJECTED、1 条 FAILED；与此前只读汇总一致。用户贴出的结果含 0 字节及 10,485,760 字节文件，二者保持 COMPLETED。
- 用户重新查询表情，确认 PRIVATE_CHAT/GROUP_CHAT 的完整表情标记仍在，反馈正常。

本轮实际数据库路径、一致性 SQL、表情原文、文件终态及服务器重启后上述记录保留已逐项核对通过。B 的测试和数据库说明已纳入统一分支，无需等待新增数据库接口。未在本轮执行重启后 Socket 历史分页、精确消息 ID 全量对比、活动传输崩溃恢复或新的客户端多机验收，不把这些未执行项目写为通过。
