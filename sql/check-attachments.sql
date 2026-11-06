-- Read-only. New stored attachments use READY, legacy file_record keeps its original terminal states.
SELECT attachment_id,file_name,file_size,state,owner_username,peer_username,group_id,message_id
FROM attachment ORDER BY rowid DESC LIMIT 30;

-- Expect zero rows: READY must reference the canonical message in the matching conversation.
SELECT a.attachment_id
FROM attachment a LEFT JOIN message m ON m.message_id=a.message_id
WHERE a.state='READY' AND (
    m.message_id IS NULL OR a.attachment_id<>m.message_id OR a.owner_username<>m.sender
    OR (a.peer_username IS NOT NULL AND (m.type<>'PRIVATE_CHAT' OR m.receiver IS NULL OR m.receiver<>a.peer_username))
    OR (a.group_id IS NOT NULL AND (m.type<>'GROUP_CHAT' OR m.group_id IS NULL OR m.group_id<>a.group_id))
);

SELECT state,COUNT(*) AS attachment_count,SUM(file_size) AS bytes FROM attachment GROUP BY state;
PRAGMA foreign_key_check;
