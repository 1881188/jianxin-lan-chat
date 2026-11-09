-- 课程报告修订稿：仅查询实际服务器正在使用的数据库。
-- 在 Navicat 中一次选中一段运行，不要修改记录或切换到临时测试库。

-- 第一步：核对 file 列与服务器 SQLite initialized 后面的路径一致。
PRAGMA database_list;

-- 查看现有群号，确定界面截图中的实际群。
SELECT id AS "群号", name AS "群名", owner_username AS "群主账号"
FROM chat_group ORDER BY id;

-- 图 4-6：把下面的 0 改成群聊界面显示的实际群号，再运行。
-- 同一行展示群、成员账号、昵称和角色，不选取密码摘要或盐。
SELECT g.id AS "群号", g.name AS "群名", g.owner_username AS "群主账号",
       gm.username AS "成员账号", u.nickname AS "成员昵称", gm.role AS "成员角色"
FROM chat_group g
JOIN group_member gm ON gm.group_id=g.id
JOIN user u ON u.username=gm.username
WHERE g.id=0
ORDER BY CASE gm.role WHEN 'OWNER' THEN 0 ELSE 1 END, gm.username;

-- 图 4-7(a)：先通过真实客户端发送这两条测试消息，再查询。
-- 同一消息可能对应多个接收者，不应把多条接收行误认为重复正文。
SELECT substr(m.message_id,1,8) AS "消息ID前8位", m.sender AS "发送者",
       COALESCE(m.receiver,'群 '||m.group_id) AS "目标", m.content AS "正文",
       d.recipient_username AS "接收账号", d.state AS "接收确认状态"
FROM message m
LEFT JOIN message_delivery d ON d.message_id=m.message_id
WHERE instr(m.content,'截图私聊-01')>0 OR instr(m.content,'截图群聊-01')>0
ORDER BY m.sent_at,m.message_id,d.recipient_username;

-- 图 4-7(b)：通过客户端上传“课程说明.txt”后查询。
-- READY 是服务器保存/发布状态，ACKNOWLEDGED 是客户端接收确认，均不是已读或已下载证明。
SELECT a.file_name AS "文件名", a.file_size AS "字节数", a.state AS "附件状态",
       a.owner_username AS "上传账号", COALESCE(a.peer_username,'群 '||a.group_id) AS "目标",
       substr(a.message_id,1,8) AS "消息ID前8位", COUNT(d.sequence) AS "接收行数"
FROM attachment a
LEFT JOIN message m ON m.message_id=a.message_id
LEFT JOIN message_delivery d ON d.message_id=m.message_id
WHERE a.file_name='课程说明.txt'
GROUP BY a.attachment_id,a.file_name,a.file_size,a.state,a.owner_username,a.peer_username,a.group_id,a.message_id
ORDER BY a.rowid DESC LIMIT 6;
