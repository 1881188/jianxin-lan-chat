-- Read-only Navicat/JDBC check: replace the two values with the receiving account
-- and the unique text marker sent during the agreed network-recovery check.
-- ACKNOWLEDGED means accepted by the client model, not read by the person.
-- A global delivery sequence gap is not an unread message count.
WITH params(recipient_username, marker) AS (
    VALUES ('REPLACE_WITH_RECIPIENT', 'REPLACE_WITH_UNIQUE_MARKER')
), receipts AS (
    SELECT d.sequence, d.message_id, d.recipient_username, d.state,
           d.acknowledged_at, m.type, m.sender, m.receiver, m.group_id,
           m.content, m.delivered,
           CASE WHEN m.type = 'PRIVATE_CHAT' THEN COALESCE(pc.read_sequence, 0)
                ELSE COALESCE(gr.read_sequence, 0) END AS read_sequence
    FROM params p
    JOIN message_delivery d ON d.recipient_username = p.recipient_username
    JOIN message m ON m.message_id = d.message_id
    LEFT JOIN private_contact pc
        ON m.type = 'PRIVATE_CHAT'
       AND pc.owner_username = d.recipient_username AND pc.peer_username = m.sender
    LEFT JOIN group_read_state gr
        ON m.type = 'GROUP_CHAT'
       AND gr.username = d.recipient_username AND gr.group_id = m.group_id
    WHERE p.recipient_username <> 'REPLACE_WITH_RECIPIENT'
      AND p.marker <> 'REPLACE_WITH_UNIQUE_MARKER' AND length(p.marker) > 0
      AND instr(m.content, p.marker) > 0
)
SELECT sequence, message_id, recipient_username, type, sender, receiver, group_id,
       content, state, acknowledged_at, delivered, read_sequence,
       CASE WHEN sequence <= read_sequence THEN 1 ELSE 0 END AS is_read
FROM receipts ORDER BY sequence;
