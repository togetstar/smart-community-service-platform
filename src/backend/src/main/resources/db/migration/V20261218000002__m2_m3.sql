-- Board and shared account schema precede this migration.
CREATE TABLE post (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    board_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    idempotency_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_hash CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    title VARCHAR(120) NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('VISIBLE', 'HIDDEN', 'DELETED')),
    comments_enabled BOOLEAN NOT NULL,
    is_anonymous BOOLEAN NOT NULL,
    anonymous_alias VARCHAR(120),
    published_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    removed_by BIGINT,
    removed_at DATETIME(6),
    remove_reason TEXT,
    CONSTRAINT uk_post_submission UNIQUE (author_id, idempotency_key),
    FOREIGN KEY (board_id) REFERENCES board(id),
    FOREIGN KEY (author_id) REFERENCES user_account(id),
    FOREIGN KEY (removed_by) REFERENCES user_account(id),
    INDEX idx_post_board (board_id, status, published_at, id),
    INDEX idx_post_public (status, published_at, id),
    INDEX idx_post_author (author_id, published_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE post_like (
    post_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (post_id, user_id),
    FOREIGN KEY (post_id) REFERENCES post(id),
    FOREIGN KEY (user_id) REFERENCES user_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE comment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    post_id BIGINT NOT NULL,
    author_id BIGINT NOT NULL,
    body TEXT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('VISIBLE', 'HIDDEN', 'DELETED')),
    created_at DATETIME(6) NOT NULL,
    removed_by BIGINT,
    removed_at DATETIME(6),
    remove_reason TEXT,
    FOREIGN KEY (post_id) REFERENCES post(id),
    FOREIGN KEY (author_id) REFERENCES user_account(id),
    FOREIGN KEY (removed_by) REFERENCES user_account(id),
    INDEX idx_comment_post (post_id, status, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE favorite (
    post_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    PRIMARY KEY (post_id, user_id),
    FOREIGN KEY (post_id) REFERENCES post(id),
    FOREIGN KEY (user_id) REFERENCES user_account(id),
    INDEX idx_favorite_mine (user_id, created_at, post_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
