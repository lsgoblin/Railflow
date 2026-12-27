CREATE TABLE IF NOT EXISTS agent_chat (
    owner_id BIGINT NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version BIGINT NOT NULL,
    title VARCHAR(80) NULL,
    updated_at BIGINT NOT NULL,
    memory LONGTEXT NOT NULL,
    PRIMARY KEY (owner_id, id),
    KEY ix_chat_recent (owner_id, updated_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS agent_message (
    owner_id BIGINT NOT NULL,
    chat_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    seq BIGINT NOT NULL,
    sent_at BIGINT NOT NULL,
    message TEXT NOT NULL,
    reply TEXT NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    evidence LONGTEXT NOT NULL,
    PRIMARY KEY (owner_id, chat_id, seq)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
