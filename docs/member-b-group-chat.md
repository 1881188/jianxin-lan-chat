# 成员 B 群聊数据库与业务交接

> 整合更新：codex/group-chat-integration 已接入 B 的 JDBC 群成员及 C 的群聊界面；下文保留原交接记录。当前运行步骤与限制见 [正式群聊整合说明](group-chat-integration.md)。

分支 `feat/group-service` 基于阶段 1 验收分支，仅补充成员 B 的群组持久化和业务入口，
不修改成员 A 的群聊处理器或成员 C 的客户端。

## 已对齐的接口

- `JdbcGroupRepository` 完整实现现有 `GroupRepository`，A 的
  `GroupMessageHandler` 可以直接注入，不需要修改方法签名。
- `findById` 对不存在群返回 `Optional.empty()`；`findMembers` 返回空列表；
  `isMember` 返回 `false`。真正的 JDBC 故障才抛 `DatabaseOperationException`。
- 创建群和写入群主 `OWNER` 成员关系使用同一事务；重复添加成员是幂等操作，
  不会把已有群主降级。
- `GroupService.requireMemberUsernames` 同时检查群存在、发送者成员资格并返回成员快照。
  A 后续可用它替换 Handler 中对 Repository 的多次直接调用。
- `MessageService.saveGroup` 只保存消息，`delivered` 保持 `false`。单个字段无法表示
  多名成员各自的送达状态。

## 固定测试群初始化

固定群不写入 `sql/init.sql`，也不通过 Navicat 手工创建。在测试账号已经注册后调用：

```java
var groupRepository = new JdbcGroupRepository(databaseManager);
var groupService = new GroupService(groupRepository, userRepository);
var group = groupService.ensureFixedGroup(
        "阶段二测试群", "alice_test", List.of("bob_test", "carol_test"));
System.out.println("测试群 ID: " + group.id());
```

该方法重复调用会返回同一个“群名 + 群主”的群，并补齐缺少的成员。调用方必须使用返回的
真实 ID，不能假定群 ID 永远为 1。测试群成员不存在时初始化失败，不会自动创建用户。

## A 与 C 后续动作

A 将本分支合入群聊集成分支后，使用同一个 `DatabaseManager` 创建
`JdbcGroupRepository`，注册 `GROUP_CHAT` 处理器并决定启动时是否执行固定群初始化。
C 使用 A 输出的实际群 ID 调用 `sendGroup`；本轮仍不增加创建群、加入群和群列表网络协议。
