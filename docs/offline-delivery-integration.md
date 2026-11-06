# 离线投递正式接线与增量验收

更新日期：2026-11-06。统一分支：`codex/extended-features`。

当前：96d0d45 正式接线后的本机双客户端 Swing 私聊、群聊离线补收已由用户确认通过。下文保留开发验证和参考步骤，实际操作结果见文末。

## 整合来源与结果

- A 的公共协议、存储接口与处理器：`e22b6cf`。
- C 的客户端：`5830064`；A 的审查、旧服务器确认文案兼容修复与协议检查：`888c595`。
- B 的 SQLite 持久化：`feat/offline-delivery-persistence` / `9c9beee`，在本分支通过合并提交 `745a224` 纳入。

B 四方法的事务、固定水位分页、本人幂等确认、增量建表及退群清理已由 A 审查，未发现阻塞性接口问题。A 已在正式 ServerApplication 中构造同一个 JdbcDeliveryStore，注册 QueuedChatHandler 与 DeliveryRequestHandler，替换旧在线私聊/群聊发送路由，避免重复注册。历史、文件、心跳、群管理沿用原正式装配。B/C 原分支和 main/develop 未修改。

C 的模型接纳后 ACK 已在 5830064 / 888c595 整合，并非仍待 C 再开发。B 交接中“收到 C 分支后再整合”是其独立基线当时的状态，现阶段以本记录为准。

## 正式行为与状态含义

- 接收人已注册但不在线时，发送者仍可提交私聊；消息和接收行一起保存，返回 PENDING 保存回显。不存在的接收账号返回 INVALID_REQUEST，不创建消息。
- 群消息先校验真实身份，正文、发送时成员快照和除发送者外的逐人行在同一事务中提交。在线者实时收到 DELIVERY_PUSH，离线者留待登录补收；发送者收到原 GROUP_CHAT 保存回显。
- C 登录后先读取群列表，再分批同步；消息进入会话模型后才 ACK。确认事务完成，在线原私聊发送者才收到同 UUID 的 DELIVERED 更新，显示“接收端已确认 · 不代表已读”。不能将群的单个 delivered 字段解释为全员确认。
- 重复/丢确认可重扫和重确认；至少一次网络投递配合当前登录模型去重，不承诺客户端进程退出后仍有永久去重状态。发送者离线时不持久排队其状态通知。
- 只给本轮正式接线后发送的新消息建投递队列；旧历史保留且不会自动大批补发。退群在同一事务删除该人旧群投递行，重新加入不恢复；解散通过消息外键级联删除群记录及队列。
- 文件不离线排队、不自动续传；自动重连及恢复令牌仍未实现，异常断线后本轮仍需人工重新连接/登录。

精确字段、限额、错误和事务边界仍见 [阶段二契约](offline-delivery-contract.md)，B 数据库实现说明见 [B 交接](member-b-offline-delivery.md)。

## 验证与证据边界

第一轮 54 项定向通过：B 的 30 项持久化/并发/处理器测试，以及受接线影响的正式私聊、群聊、动态群、历史和文件测试。旧测试中“Socket 写出就 DELIVERED”“离线私聊一律拒绝”“接收者收到裸 PRIVATE_CHAT/GROUP_CHAT”的预期按新契约更新，保留原身份、落库、拒绝、回滚及不重复转发断言。

新增 ProductionOfflineDeliveryTest 的 4 项通过，全部使用正式 ServerApplication、随机端口 Socket、B 真实 SQLite、C ChatClient / DeliveryReceiver / DeliveryInbox，未替换登录、群管理或消息处理器：

1. 70 条离线私聊/群聊混合消息，C 三页补收、固定水位、接纳后确认，模型追加 70 次；旧历史不补发，另一个离线成员的群记录独立保持 PENDING。
2. 真实在线私聊由 PENDING 保存回显推进到相同 UUID 的 DELIVERED，接收模型已接纳，SQLite 为 ACKNOWLEDGED。
3. 未确认消息经过正式服务器关闭、重新构造 DatabaseManager 和正式服务器后，序号/消息身份保持；C 登录后完成补收和确认。
4. 通过正式群管理路由退群再加入不恢复旧群队列，私聊仍可补收；群主解散清理后续未确认群消息，私聊历史保留。

完整 JDK 17 / Maven verify：403 项通过，0 失败、0 错误、0 跳过，JAR 构建成功（前次 A/C 369 项 + B 新增 30 项 + 上述正式三方 4 项）。这些测试不打开 Swing 窗口，不访问用户实际 data/chat.db，也不操作正在使用的 5050/5051。自动检查不等于已完成三台电脑的 Swing 实机验收，详见 [开发记录](extended-features-status.md)。

## 增量验收参考步骤

只做新离线行为，不重复注册、文件、群管理按钮的全套测试。

1. A 在 Eclipse Console 下拉选择正在运行的 ServerMain，点红色 Terminate；如果已停止或电脑重启，不用再停。不要重复启动第二个服务器。
2. A 本机选中 java-chat-system 项目按 F5，保留已修好的 JDK 17 设置；旧 Eclipse 不盲目 Maven Update，以免恢复 JavaSE-16。将 ServerMain.java 右键 → Run As → Java Application。
3. Console 的 Handlers ready 应含 DELIVERY_SYNC_REQUEST、DELIVERY_ACK。实际数据库路径仍为原 data/chat.db；SchemaInitializer 自动增量建表，不要删除数据库。出现端口占用先确认旧 ServerMain，不能用重新建库解决。
4. 所有客户端统一更新 codex/extended-features、停止旧客户端并刷新，然后右键 ClientMain.java → Run As → Run Configurations，确认 Main class=com.team.chat.client.ClientMain、Program arguments=--real、运行库 JDK 17。点击该客户端配置的 Run，不点可能重复运行服务器的顶栏绿色按钮。
5. 第一项私聊：Alice 与 Bob 先登录同一服务器，让 Alice 列表认识 Bob；Bob 点退出登录。Alice 选保留的 Bob 会话发一条唯一测试文字，确认“服务器已保存，等待接收端确认”；Bob 重新登录，应自动收到一次，Alice 稍后显示“接收端已确认”。标签可悬停消息/时间查看。双方都需仍在 A 服务器可达的网络上。
6. 私聊通过后再做群聊：使用仍存在的测试群和真实成员账号，Bob 退出，Alice 在群发一条；Bob 登录后自动补收一次。不要使用已经解散的群 2，不需重新运行固定群初始化程序。

超过一页、确认重试、退群/解散和服务器重启已具备上述自动检查，若现场时间有限不机械重复全部边界；记录现场实际通过的项目，不将未做的 Swing 操作写为已通过。B 可配合只读核对 message_delivery；本次只需先完成第 1～3 步并反馈启动日志，再逐项引导客户端。

## 2026-11-06 本机双客户端实际反馈

用户通过 Eclipse 在同一台电脑运行正式 ServerMain 与两个真实客户端（使用原“客户端2”配置）；以下为用户实际操作反馈：

- 新服务器启动日志含 DELIVERY_SYNC_REQUEST、DELIVERY_ACK，实际数据库路径为 E:/AgentworkE/aJava课程设计/data/chat.db。
- alice_test 和 bob_test 均正常登录并看到彼此。
- Bob 退出登录后，Alice 发送测试私聊；Bob 重新登录后自动看到消息。用户随后确认该条仅显示一次，Alice 的提示为“接收端已确认 · 不代表已读”。离线期间的 PENDING 悬停提示未单独收到反馈，不补记为手工通过。
- Bob 再次退出，Alice 在仍存在的原测试群发送测试群消息；Bob 登录后打开同一群，用户反馈“看到了，一次”。未重建已经解散的群 2。

本轮记录为同机双客户端 Swing 实测；跨电脑离线补收尚未单独反馈。70 条分页、确认事务、重启及群队列清理沿用 2026-11-05 的 403 项完整构建记录，不因本次简单界面验收重复运行。此次仅更新文档，没有代码、数据库或测试变更。

下一阶段为自动重连：A 先发布恢复令牌、认证恢复与旧连接处理的精确契约；C 在协议交付后接重试状态和恢复会话；B 配合核对既有离线队列/历史一致性。当前没有新增 B 存储接口要求，令牌设计仍采用内存短期保存，尚未实现或验证自动重连。
