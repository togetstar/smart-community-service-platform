-- Shared integration prerequisites from M1 / M4 / M6 reviewed ER designs.
-- First-run schema; formal owning module migrations must extend these tables, never recreate them.
-- No accounts, sessions, permissions or notifications are seeded here.
CREATE TABLE user_account (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(254) NOT NULL UNIQUE,
    verified_at DATETIME(6) NOT NULL,
    rules_confirmed_at DATETIME(6) NOT NULL,
    opened_at DATETIME(6) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    password_created_at DATETIME(6) NOT NULL,
    nickname VARCHAR(120) NOT NULL,
    avatar_url VARCHAR(2048),
    bio TEXT NOT NULL,
    profile_updated_at DATETIME(6) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE auth_session (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    token_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL UNIQUE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE','LOGGED_OUT','EXPIRED')),
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    invalidated_at DATETIME(6),
    FOREIGN KEY (user_id) REFERENCES user_account(id),
    INDEX idx_auth_session_user (user_id,status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE user_restriction (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    type VARCHAR(16) NOT NULL CHECK (type IN ('POST','COMMENT')),
    reason VARCHAR(500) NOT NULL,
    start_at DATETIME(6) NOT NULL,
    end_at DATETIME(6),
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE','REVOKED','EXPIRED')),
    created_by BIGINT NOT NULL,
    revoked_at DATETIME(6),
    revoked_by BIGINT,
    active_type VARCHAR(16) GENERATED ALWAYS AS (CASE WHEN status='ACTIVE' THEN type ELSE NULL END) STORED,
    UNIQUE (user_id, active_type),
    CHECK (end_at IS NULL OR end_at > start_at),
    CHECK ((status='REVOKED' AND revoked_at IS NOT NULL AND revoked_by IS NOT NULL) OR
           (status<>'REVOKED' AND revoked_at IS NULL AND revoked_by IS NULL)),
    FOREIGN KEY (user_id) REFERENCES user_account(id),
    FOREIGN KEY (created_by) REFERENCES user_account(id),
    FOREIGN KEY (revoked_by) REFERENCES user_account(id),
    INDEX idx_restriction_user (user_id,status),
    INDEX idx_restriction_end (status,end_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE notification (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    user_id BIGINT NOT NULL,
    type VARCHAR(32) NOT NULL,
    event_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(120) NOT NULL,
    summary VARCHAR(500) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    read_at DATETIME(6),
    FOREIGN KEY (user_id) REFERENCES user_account(id),
    UNIQUE (user_id,type,event_id),
    INDEX idx_notification_user (user_id,created_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
