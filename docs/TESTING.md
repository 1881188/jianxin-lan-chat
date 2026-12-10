# 系统测试与交付验证

[项目首页](../README.md) · [界面导览](GALLERY.md) · [自动构建](https://github.com/1881188/jianxin-lan-chat/actions)

系统通过单元测试、真实 Socket 集成测试、客户端操作及 SQLite 查询验证主要流程。双机局域网测试覆盖跨电脑通信和断网恢复；2026 年 11 月 19 日的综合场景由队友在同一台 Windows 电脑运行服务端和多个客户端完成。

## 分项功能

| 内容 | 检查结果 |
|---|---|
| 注册和登录 | 新账号可注册登录，错误密码与重复账号得到提示 |
| 好友申请 | 离线用户上线后可处理申请，同意后双方建立好友关系 |
| 个人备注 | 新增、读取、修改、清空后的界面及数据库结果一致 |
| 群组操作 | 创建、加入、查看成员、退出、解散正常，普通成员的解散入口不可用 |
| 会话交互 | 表情及时间正常显示，打开会话更新未读提示，切换对话保留草稿 |
| 附件边界 | 10 MiB 加 1 字节的文件得到超限提示 |
| 历史查询 | 按关键词检索通知，点击结果定位到原会话并高亮 |

## 一次课程讨论

测试用户甲向离线的乙发送讨论通知。乙登录后补收并回复，查找原记录并下载资料，随后甲在群里向乙和丙发送同一条通知。

| 环节 | 界面结果 | 数据库或文件结果 |
|---|---|---|
| 离线发送 | 甲发送通知，乙处于离线状态 | 一条正文、一条待确认接收记录 |
| 登录补收 | 乙自动收到通知，原会话显示一次，可继续回复 | 原消息编号保持一致，接收状态由 PENDING 更新为 ACKNOWLEDGED |
| 历史定位 | 关键词查询返回原通知并定位高亮 | 查询结果对应此前接收的通知 |
| 附件下载 | 上传后显示已保存，乙下载后显示校验通过 | READY 附件关联消息，SHA-256 与源文件一致；打开文件核对内容与大小，均为 100 字节 |
| 群通知 | 乙和丙各收到一次群通知 | 一份正文，两条分别属于乙、丙的已确认接收记录 |

![登录补收与回复](assets/private-chat.jpg)

![讨论资料下载结果](assets/attachment.jpg)

## 连接恢复

| 环境 | 操作 | 结果 |
|---|---|---|
| 两台电脑的实际局域网 | 服务端保持运行，接收端关闭 Wi-Fi 后重新联网 | 自动恢复登录，草稿保留，断线期间私聊和群聊消息各显示一次 |
| 同机多客户端 | 暂停并恢复同一个服务端进程 | 客户端显示重试提示，随后自动恢复并继续收发消息 |

自动恢复依赖原服务端进程及有效恢复凭证。服务端重新启动后，通过密码登录恢复使用。[恢复界面](GALLERY.md#连接恢复)

## 自动化测试入口

```powershell
mvn --batch-mode --no-transfer-progress clean verify
```

2026 年 12 月 10 日，在 Windows x64、Eclipse Temurin 17.0.20.1+1 和 Maven 3.9.9 环境执行上述命令，547 项测试全部通过，失败、错误和跳过均为 0。统计来自 JUnit XML 结果，覆盖本次发布代码的完整测试套件。

测试位于 [src/test/java](../src/test/java)，[GitHub 工作流](../.github/workflows/build.yml) 使用 Java 17 执行 Maven 验证。

| 范围 | 代表测试 |
|---|---|
| 消息接收与确认 | [JdbcDeliveryStoreTest](../src/test/java/com/team/chat/repository/jdbc/JdbcDeliveryStoreTest.java)、[ProductionOfflineDeliveryTest](../src/test/java/com/team/chat/client/ui/ProductionOfflineDeliveryTest.java) |
| 会话附件 | [StoredAttachmentIntegrationTest](../src/test/java/com/team/chat/client/network/StoredAttachmentIntegrationTest.java) |
| 历史浏览 | [ConversationBrowseTest](../src/test/java/com/team/chat/client/ui/ConversationBrowseTest.java) |
| 消息与侧栏布局 | [ConversationRenderingTest](../src/test/java/com/team/chat/client/ui/ConversationRenderingTest.java)、[PrivateSidebarLayoutTest](../src/test/java/com/team/chat/client/ui/PrivateSidebarLayoutTest.java) |

## 便携包验证

交付 ZIP 与外部校验值一致，包内 209 项文件的 SHA-256 与清单一致。在含中文和空格的临时目录中，使用包内 Java 及依赖、独立数据库和端口检查启动入口，完成了真实 TCP 注册登录、12 张业务表初始化、10 张程序图片解码以及真实模式窗口构造和绘制。

验证入口为 [test-distribution.ps1](../scripts/test-distribution.ps1) 和 [DistributionSmoke.java](../scripts/distribution/DistributionSmoke.java)。交付包的 `VERSION.txt` 记录该次构建跳过全量测试；独立运行包检查和现场功能测试分别保留对应结果。
