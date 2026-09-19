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
