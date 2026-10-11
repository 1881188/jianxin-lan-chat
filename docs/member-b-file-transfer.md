# 成员 B：文件传输持久化交接

分支：`feat/file-transfer-persistence`，基线：A 的 `codex/file-transfer-server`。

本文保留 2026-09-21 的阶段交接。A 已在 `1198be2` 完成正式接线，当前统一
版本为 `codex/heartbeat-integration`；下面的适配器说明不再是待办。
2026-10-11 的核对、数据库设计和展示步骤见 [B 收尾交接](member-b-final-handoff.md)。

## 已完成

- `FileTransferService.create`：将认证后的 `FILE_REQUEST` 消息和 `file_record`
  放在同一个 SQLite 事务中创建；重复 messageId 或 transferId 时整体回滚。
- `FileTransferService.transition`：按照 A 的 `FileTransferStatus` 执行
  expected → next 条件更新，状态冲突返回 `false`，非法状态跳转直接拒绝。
- `findTransfer`：供联调和数据库展示读取单个文件记录。
- `failIncompleteTransfers`：服务器启动时把遗留的 REQUESTED、TRANSFERRING、
  VERIFYING 统一标为 FAILED，不伪装恢复中断传输。
- JDBC 和内存仓储保持同一语义；SQLite 连接沿用项目现有 5 秒 busy timeout。
- `storage_path` 保存逻辑相对提示
  `data/files/<transferId>/<fileName>`，不保存 C 电脑的绝对路径，
  也不表示服务器持有文件字节。

## A 的正式接线

`FileTransferService` 的 `create`、`transition` 方法签名与 A 的
`FileTransferStore` 一致。A 只需用小适配器委托这两个方法；启动文件协调器前调用
`failIncompleteTransfers()`，然后注册并在服务器关闭时关闭协调器。

```java
FileTransferService files = new FileTransferService(messageRepository);
files.failIncompleteTransfers();

FileTransferStore store = new FileTransferStore() {
    public void create(FileMessage request) throws Exception { files.create(request); }
    public boolean transition(String id, FileTransferStatus expected,
                              FileTransferStatus next) throws Exception {
        return files.transition(id, expected, next);
    }
};
```

## C 与数据库展示口径

- C 继续只通过 Socket 收发文件，不能访问 SQLite。
- 文件字节和 `.part` 临时文件均由 C 管理，不写入数据库。
- Navicat 可展示 `message` 中的 FILE_REQUEST 和 `file_record` 的最终状态；
  COMPLETED 只代表接收端确认保存且数据库状态更新成功。
- 拒绝、取消、校验失败或断线最终应看到 REJECTED 或 FAILED。
