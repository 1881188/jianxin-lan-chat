-- Read-only audit. A healthy database returns no rows, even during a transfer.
-- Run against the same SQLite file printed by ServerMain, not a copied database.
SELECT 'FOREIGN_KEY' AS issue, "table" AS source, CAST(rowid AS TEXT) AS record_id
FROM pragma_foreign_key_check
UNION ALL
SELECT 'FILE_REQUEST_WITHOUT_RECORD', 'message', m.message_id
FROM message m LEFT JOIN file_record f ON f.message_id = m.message_id
WHERE m.type = 'FILE_REQUEST' AND f.transfer_id IS NULL
UNION ALL
SELECT 'FILE_METADATA_MISMATCH', 'file_record', f.transfer_id
FROM file_record f LEFT JOIN message m ON m.message_id = f.message_id
WHERE m.message_id IS NULL OR m.type <> 'FILE_REQUEST'
   OR m.receiver IS NULL OR m.group_id IS NOT NULL OR m.content <> f.file_name
UNION ALL
SELECT 'INVALID_FILE_STATUS', 'file_record', transfer_id
FROM file_record
WHERE status NOT IN ('REQUESTED', 'TRANSFERRING', 'VERIFYING', 'COMPLETED', 'REJECTED', 'FAILED')
UNION ALL
SELECT 'INVALID_FILE_SIZE_OR_PATH', 'file_record', transfer_id
FROM file_record
WHERE file_size < 0 OR file_size > 10485760
   OR storage_path <> 'data/files/' || transfer_id || '/' || file_name
UNION ALL
SELECT 'INVALID_MESSAGE_TYPE_OR_TARGET', 'message', message_id
FROM message
WHERE type NOT IN ('PRIVATE_CHAT', 'GROUP_CHAT', 'FILE_REQUEST')
   OR (type = 'GROUP_CHAT' AND (group_id IS NULL OR receiver IS NOT NULL))
   OR (type IN ('PRIVATE_CHAT', 'FILE_REQUEST') AND (receiver IS NULL OR group_id IS NOT NULL))
UNION ALL
SELECT 'INVALID_DELIVERY_TARGET', 'message_delivery', CAST(d.sequence AS TEXT)
FROM message_delivery d LEFT JOIN message m ON m.message_id = d.message_id
WHERE m.message_id IS NULL OR m.type NOT IN ('PRIVATE_CHAT', 'GROUP_CHAT')
   OR (m.type = 'PRIVATE_CHAT' AND m.receiver <> d.recipient_username)
   OR (m.type = 'GROUP_CHAT' AND m.sender = d.recipient_username)
UNION ALL
SELECT 'REVOKED_GROUP_DELIVERY', 'message_delivery', CAST(d.sequence AS TEXT)
FROM message_delivery d JOIN message m ON m.message_id = d.message_id
WHERE m.type = 'GROUP_CHAT' AND NOT EXISTS
    (SELECT 1 FROM group_member gm WHERE gm.group_id = m.group_id AND gm.username = d.recipient_username)
UNION ALL
SELECT 'DELIVERY_FLAG_MISMATCH', 'message_delivery', CAST(d.sequence AS TEXT)
FROM message_delivery d JOIN message m ON m.message_id = d.message_id
WHERE (m.type = 'PRIVATE_CHAT' AND
    ((d.state = 'ACKNOWLEDGED' AND m.delivered <> 1) OR (d.state = 'PENDING' AND m.delivered <> 0)))
   OR (m.type = 'GROUP_CHAT' AND m.delivered <> 0);
