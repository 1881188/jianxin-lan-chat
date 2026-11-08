# B：新版界面、自动恢复与数据库验收对接

日期：2026-11-08。代码基线：A 的 `codex/extended-features` / `b195ab5`，已包含 B `d743f44` 和 C `fefd4b4`。另已复核随后 A 的 `608526b` 双机验收记录，该提交只更新文档，生产代码未变。
B 本轮分支：`feat/recovery-persistence-review`。不合并、不修改 A/C 分支或生产代码。

## 对齐最新交接

- A 已整合新版纸城导航、好友与群窗口、历史重绘及自动恢复生命周期；B 上次的历史分类和事务回归已被纳入。
- A 最新群未读提示采用圆点。message_delivery.sequence 是全局序号，跨账号、私聊和群共享；latestSequence - readSequence 不能当作某个会话的未读条数。
- 本轮 A/C 未新增数据库接口或表结构。继续使用十二表、原 DeliveryStore 与独立私聊/群阅读位置；不用清空数据库、重新注册或另写恢复令牌表。
- A 已修正 EOF/SocketException 的平台差异断言。最新 `b195ab5` 的 [Linux 构建已通过](https://github.com/YDZ-R/java-chat-system/actions/runs/42429552320)，此前 B 报告中的红灯属于旧基线。
- A 在 `608526b` 已记录用户与队友双机现场通过：免密码恢复、私聊草稿保留、私聊及群聊各补收一次。本项无需重复；现场没有追加确认取消重连、文件中断或好友窗口重新打开，不扩大验收范围。

## B 本轮交付

新增 [sql/check-recovery.sql](../sql/check-recovery.sql)：按接收账号和唯一正文标记，只读查询本次私聊、群聊的 message_id、逐人 sequence、PENDING/ACKNOWLEDGED、acknowledged_at、旧 delivered 标志及独立 read_sequence/is_read。

脚本不更新 ACK、阅读位置或任何业务数据；未填写参数时不返回记录。它不负责触发补收或手工修复数据，不替代客户端去重验收。

新增 JdbcRecoveryAuditTest 两项临时 SQLite 回归，执行交付的真实 SQL，并在连接上启用 query_only：

1. 私聊/群聊重复 ACK、重开库后仍只有原接收记录，ACK 不等于阅读；阅读后再来的消息仍 PENDING/未读。过滤掉相同标记的其他接收账号和不同标记的消息，私聊 delivered=1 与群聊 delivered=0 分别保留原含义。
2. 在目标群两条消息之间穿插其他账号/其他群的投递，确认全局序号有间隔时，实际只有一条目标消息未读，不能用序号差计算条数。

代码提交 `4fe79e1` 的 [GitHub Java 17 完整构建已通过](https://github.com/YDZ-R/java-chat-system/actions/runs/42430850723)：535 项中 533 项通过、2 项跳过，0 失败、0 错误，JAR 构建成功。新增 JdbcRecoveryAuditTest 两项、原 JdbcLatestPersistenceTest 四项及 ProductionReconnectTest 七项均通过。跳过的是 FriendsWindowTest 的两项真实窗口检查，测试要求非 headless 环境，Linux 无显示服务时按原有条件跳过；不将其计为通过。

本机 SQLite 内存库的只读 SQL 检查通过，确认未填参数时无结果、填入目标账号/标记后 ACK 与未读可同时存在。本机 Maven 编译仍遇到 Windows 沙箱的路径解析 AccessDeniedException；该失败不是测试断言结果，不记录为“本地全部通过”。本次交付不将远程无显示环境或本地编译受阻冒充真实多人界面验收。

## 数据库补充核对方式

以 [A 的最新现场记录](https://github.com/YDZ-R/java-chat-system/blob/608526b84786684e7d3b92076ba043dfdc022620/docs/integration-20261108.md) 为准，双机恢复已确认通过，不要求为 B 再断一次网。以下步骤供补查既有测试记录、后续排查或答辩演示使用；若当时未保存数据库前后截图，不能事后声称已有截图。Eclipse 可以继续使用，不要求安装 IDEA。B 不操作或覆盖队友电脑的数据库。

如果需要另做数据库前后对照，可按以下顺序；仅查询既有标记时直接执行第 3/4 步的 SQL 即可，不改写业务状态：

1. 先确认接收账号、发送账号、双方群号。准备本次独有的正文标记，例如 B-RECOVERY-20261108-一次性编号；私聊、群聊各发一条带同一标记和不同后缀的消息。
2. 接收方保留窗口和草稿，只断开自己的网络。等实际出现自动重连提示后，发送方再发这两条消息；不要重启服务器或主动退出。为单独观察 ACK 与已读，接收方可停留在其他会话，不打开本次私聊/目标群。
3. B 在 Navicat 打开正式服务器日志打印的同一个 SQLite 文件。打开 check-recovery.sql，仅修改 VALUES 行的接收账号和唯一标记，不修改下方保护条件；先查询并记录两条目标接收行及 UUID/sequence，尚未补收应为 PENDING。
4. 接收方恢复网络，确认无需密码、草稿保留、私聊和群聊各显示一次、好友与群窗口仍可打开。B 结束旧查询后重新执行 SQL，目标行应转 ACKNOWLEDGED，UUID/sequence 保持不变；群消息的 delivered 不要求变成 1。
5. 没打开对应会话时，不应仅因 ACK 就把新消息当已读；打开并阅读后，重新查询该会话的 read_sequence/is_read。客户端若已实际展示并上报阅读，可以合法同时看到 ACK 和已读，不能机械要求 read_sequence 永远为 0。
6. 运行 [一致性检查](../sql/check-consistency.sql)，应无异常行。数据库只证明服务端记录和接收状态，客户端是否重复显示、窗口与草稿是否保留，需要另外核对界面，不能从“一条数据库记录”推导全部通过。

查询无记录时，先核对账号、唯一标记、同一数据库路径和是否已退群/解散；退群会清理该人的群投递行，不能把这种情况误报为补收丢失。仅看历史库中的旧消息也不能证明本轮发生过断网恢复。

## 三人接续

- A：可纳入 B 的只读检查脚本、测试和本文；无接口变更、无迁移。沿用已整合的恢复认证和补收入口。
- C：沿用新版窗口与原 UUID 去重/应用 ACK；不要把 ACK 当阅读回执，也不要把全局 sequence 差作为未读数量。
- B：已提供只读查询与自动数据库证据，未打开实际 chat.db 或生成真实 Navicat 截图。双机恢复结果引用 A 的现场反馈；可选取消重连、文件中断及好友窗口重新打开仍不在该次人工确认范围，不把自动检查代称为这些项目已现场通过。

## A 整合记录（2026-11-08）

A 已审查并在统一分支 codex/extended-features 纳入 B 的 dc9a48a（含 4fe79e1、7b1a0a8），合并提交 0d52f52。仅增加只读核对脚本、测试和材料，无生产代码/协议/表结构变化，B/C 原分支未修改。

A 本地 JDK 17 Maven 定向执行 JdbcRecoveryAuditTest、JdbcLatestPersistenceTest、JdbcStickerHistoryTest：10 项通过，0 失败、0 错误、0 跳过。测试使用临时 SQLite，没有读取或修改正式 chat.db，也没有生成现场 Navicat 截图。本轮没有重跑完整 Windows 回归；B 代码提交的远程完整构建成功状态已另行核实。

sql/README 已更新十二表与只读脚本索引；[交付清单](final-delivery-checklist.md) 和 [合交报告框架](course-report-outline.md) 已接入本材料。无需重新断网、清库、注册或重启当前客户端；接下来继续报告正文和 UI 定稿工作。
