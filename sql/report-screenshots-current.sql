-- 2026-11-11：对应用户已拍好的私聊、群号 1、文件传输测试.txt 截图。
-- 全部为只读查询；在 Navicat 中一次只选一段运行。
-- 必须连接服务器控制台 SQLite initialized 后显示的那个数据库。

-- 0. 先核对 file 列路径。
PRAGMA database_list;

-- 图 4-6：群号 1 的真实群信息及全部现有成员。
-- 不预设有三人，以实际查询结果为准；角色 OWNER=群主、ADMIN=管理员、MEMBER=成员。
SELECT g.id AS "群号", g.name AS "群名", g.owner_username AS "群主账号",
       gm.username AS "成员账号", u.nickname AS "成员昵称", gm.role AS "角色"
FROM chat_group g
JOIN group_member gm ON gm.group_id=g.id
JOIN user u ON u.username=gm.username
WHERE g.id=1
ORDER BY CASE gm.role WHEN 'OWNER' THEN 0 ELSE 1 END, gm.username;

-- 图 4-7(a)：查询截图中已有的文字，不需要再发送带“截图”标记的新消息。
-- 消息 ID 仅为展示缩短，关联使用完整 ID。一个群消息对应多名接收者是正常的。
-- 客户端的“我”、备注和昵称并不是数据库账号，故同时展示账号与用户昵称。
SELECT substr(m.message_id,1,8) AS "消息ID前8位",
       CASE m.type WHEN 'PRIVATE_CHAT' THEN '私聊' WHEN 'GROUP_CHAT' THEN '群聊' ELSE m.type END AS "类型",
       m.sender AS "发送账号", u.nickname AS "发送者昵称",
       COALESCE(m.receiver,'群 '||m.group_id) AS "目标", m.content AS "正文",
       strftime('%m-%d %H:%M',m.sent_at/1000,'unixepoch','localtime') AS "发送时间",
       d.recipient_username AS "接收账号", d.state AS "接收确认状态"
FROM message m
JOIN user u ON u.username=m.sender
LEFT JOIN message_delivery d ON d.message_id=m.message_id
WHERE date(m.sent_at/1000,'unixepoch','localtime')='2026-11-11'
  AND ((m.type='PRIVATE_CHAT' AND m.content IN ('下午好呀','可以的明天店里正常营业'))
    OR (m.type='GROUP_CHAT' AND m.group_id=1
        AND m.content IN ('明天可以订购吗','可以的明天店里正常营业','您需要订购什么？','您需要订购什么?')))
ORDER BY m.sent_at,m.message_id,d.recipient_username;

-- 图 4-7(b)：截图中的 48 字节服务器附件及其关联消息。
-- READY=服务器已经保存并发布；ACKNOWLEDGED=客户端接收确认。
-- 二者均不表示用户已读或文件已下载，下载完成由图 5-10(b) 的客户端状态展示。
SELECT a.file_name AS "文件名", a.file_size AS "字节数", a.state AS "附件状态",
       a.owner_username AS "上传账号", COALESCE(a.peer_username,'群 '||a.group_id) AS "目标",
       substr(a.message_id,1,8) AS "消息ID前8位",
       CASE WHEN m.message_id IS NOT NULL THEN '已关联' ELSE '未关联' END AS "关联消息",
       strftime('%m-%d %H:%M',m.sent_at/1000,'unixepoch','localtime') AS "消息时间",
       COUNT(d.sequence) AS "接收行数"
FROM attachment a
LEFT JOIN message m ON m.message_id=a.message_id
LEFT JOIN message_delivery d ON d.message_id=m.message_id
WHERE a.file_name='文件传输测试.txt' AND a.file_size=48
  AND date(m.sent_at/1000,'unixepoch','localtime')='2026-11-11'
GROUP BY a.attachment_id,a.file_name,a.file_size,a.state,a.owner_username,a.peer_username,a.group_id,a.message_id,m.message_id,m.sent_at
ORDER BY m.sent_at DESC LIMIT 6;
