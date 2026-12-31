CREATE TABLE email_verification_challenge (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    email VARCHAR(254) NOT NULL,
    code_digest CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING_DELIVERY','ACTIVE','CONSUMED','REVOKED')),
    failed_attempts INT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    consumed_at DATETIME(6),
    active_email VARCHAR(254) GENERATED ALWAYS AS (CASE WHEN status='ACTIVE' THEN email END) STORED,
    UNIQUE KEY uq_active_email (active_email),
    INDEX idx_challenge_email (email,created_at,id),
    INDEX idx_challenge_expiry (expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
