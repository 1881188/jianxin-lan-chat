PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS user (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL UNIQUE,
    password_hash TEXT NOT NULL,
    password_salt TEXT NOT NULL,
    nickname TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    CHECK (length(trim(username)) > 0),
    CHECK (length(trim(password_hash)) > 0),
    CHECK (length(trim(password_salt)) > 0),
    CHECK (length(trim(nickname)) > 0)
);

CREATE TABLE IF NOT EXISTS chat_group (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    owner_username TEXT NOT NULL,
    created_at INTEGER NOT NULL,
    FOREIGN KEY (owner_username) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    CHECK (length(trim(name)) > 0)
);

CREATE TABLE IF NOT EXISTS group_member (
    group_id INTEGER NOT NULL,
    username TEXT NOT NULL,
    role TEXT NOT NULL,
    joined_at INTEGER NOT NULL,
    PRIMARY KEY (group_id, username),
    FOREIGN KEY (group_id) REFERENCES chat_group(id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    FOREIGN KEY (username) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK (role IN ('OWNER', 'ADMIN', 'MEMBER'))
);

CREATE TABLE IF NOT EXISTS message (
    message_id TEXT PRIMARY KEY,
    sender TEXT NOT NULL,
    receiver TEXT,
    group_id INTEGER,
    type TEXT NOT NULL,
    content TEXT NOT NULL,
    sent_at INTEGER NOT NULL,
    delivered INTEGER NOT NULL DEFAULT 0,
    FOREIGN KEY (sender) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    FOREIGN KEY (receiver) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE RESTRICT,
    FOREIGN KEY (group_id) REFERENCES chat_group(id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK ((receiver IS NOT NULL AND group_id IS NULL)
        OR (receiver IS NULL AND group_id IS NOT NULL)),
    CHECK (length(trim(message_id)) > 0),
    CHECK (length(trim(type)) > 0),
    CHECK (delivered IN (0, 1))
);

CREATE TABLE IF NOT EXISTS file_record (
    transfer_id TEXT PRIMARY KEY,
    message_id TEXT NOT NULL UNIQUE,
    file_name TEXT NOT NULL,
    file_size INTEGER NOT NULL,
    file_hash TEXT NOT NULL,
    storage_path TEXT NOT NULL,
    status TEXT NOT NULL,
    FOREIGN KEY (message_id) REFERENCES message(message_id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK (length(trim(transfer_id)) > 0),
    CHECK (length(trim(file_name)) > 0),
    CHECK (file_size >= 0),
    CHECK (length(file_hash) = 64),
    CHECK (file_hash = lower(file_hash)),
    CHECK (file_hash NOT GLOB '*[^0-9a-f]*'),
    CHECK (length(trim(storage_path)) > 0),
    CHECK (length(trim(status)) > 0)
);

CREATE INDEX IF NOT EXISTS idx_group_member_username
    ON group_member(username, group_id);

CREATE INDEX IF NOT EXISTS idx_message_private_history
    ON message(sender, receiver, sent_at DESC);

CREATE INDEX IF NOT EXISTS idx_message_group_history
    ON message(group_id, sent_at DESC);

CREATE INDEX IF NOT EXISTS idx_message_unread
    ON message(receiver, delivered, sent_at)
    WHERE receiver IS NOT NULL AND delivered = 0;

-- Stage two is additive: existing messages are not backfilled into delivery queues.
CREATE TABLE IF NOT EXISTS message_delivery (
    sequence INTEGER PRIMARY KEY AUTOINCREMENT CHECK (sequence > 0),
    message_id TEXT NOT NULL,
    recipient_username TEXT NOT NULL,
    state TEXT NOT NULL DEFAULT 'PENDING',
    acknowledged_at INTEGER,
    UNIQUE (message_id, recipient_username),
    FOREIGN KEY (message_id) REFERENCES message(message_id)
        ON UPDATE CASCADE ON DELETE CASCADE,
    FOREIGN KEY (recipient_username) REFERENCES user(username)
        ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK (state IN ('PENDING', 'ACKNOWLEDGED')),
    CHECK ((state = 'PENDING' AND acknowledged_at IS NULL)
        OR (state = 'ACKNOWLEDGED' AND acknowledged_at IS NOT NULL AND acknowledged_at >= 0))
);

CREATE INDEX IF NOT EXISTS idx_delivery_pending
    ON message_delivery(recipient_username, state, sequence);

-- Independent of transport acknowledgement. Existing data and delivery queues are retained.
CREATE TABLE IF NOT EXISTS private_contact (
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    peer_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    read_sequence INTEGER NOT NULL DEFAULT 0 CHECK (read_sequence >= 0),
    PRIMARY KEY (owner_username, peer_username),
    CHECK (owner_username <> peer_username)
);

CREATE TABLE IF NOT EXISTS contact_note (
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    peer_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    remark TEXT NOT NULL CHECK (length(trim(remark)) BETWEEN 1 AND 40),
    PRIMARY KEY (owner_username,peer_username),
    CHECK (owner_username<>peer_username)
);

CREATE TABLE IF NOT EXISTS friendship (
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    peer_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    PRIMARY KEY (owner_username,peer_username),
    CHECK (owner_username<>peer_username)
);
CREATE TABLE IF NOT EXISTS friend_request (
    request_id TEXT PRIMARY KEY,
    sender TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    receiver TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    state TEXT NOT NULL CHECK (state IN ('PENDING','ACCEPTED','REJECTED')),
    created_at INTEGER NOT NULL,
    UNIQUE (sender,receiver),
    CHECK (sender<>receiver)
);
CREATE INDEX IF NOT EXISTS idx_friend_request_receiver ON friend_request(receiver,state);

CREATE TABLE IF NOT EXISTS group_read_state (
    group_id INTEGER NOT NULL,
    username TEXT NOT NULL,
    read_sequence INTEGER NOT NULL DEFAULT 0 CHECK (read_sequence >= 0),
    PRIMARY KEY (group_id, username),
    FOREIGN KEY (group_id,username) REFERENCES group_member(group_id,username)
        ON UPDATE CASCADE ON DELETE CASCADE
);

-- One stored blob per attachment. READY and the conversation message commit together.
CREATE TABLE IF NOT EXISTS attachment (
    attachment_id TEXT PRIMARY KEY,
    owner_username TEXT NOT NULL REFERENCES user(username) ON UPDATE CASCADE ON DELETE RESTRICT,
    peer_username TEXT REFERENCES user(username) ON UPDATE CASCADE ON DELETE CASCADE,
    group_id INTEGER REFERENCES chat_group(id) ON UPDATE CASCADE ON DELETE CASCADE,
    file_name TEXT NOT NULL,
    file_size INTEGER NOT NULL CHECK (file_size >= 0 AND file_size <= 10485760),
    file_hash TEXT NOT NULL CHECK (length(file_hash)=64),
    state TEXT NOT NULL CHECK (state IN ('STAGING','READY')),
    message_id TEXT UNIQUE REFERENCES message(message_id) ON UPDATE CASCADE ON DELETE CASCADE,
    CHECK ((peer_username IS NOT NULL AND group_id IS NULL AND peer_username<>owner_username)
        OR (peer_username IS NULL AND group_id IS NOT NULL)),
    CHECK ((state='STAGING' AND message_id IS NULL) OR (state='READY' AND message_id IS NOT NULL))
);
