CREATE TABLE errand_task (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    publisher_id BIGINT NOT NULL,
    acceptor_id BIGINT,
    summary VARCHAR(120) NOT NULL,
    content TEXT NOT NULL,
    reward_cents INT NOT NULL CHECK (reward_cents > 0),
    private_handover TEXT,
    request_key VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    payload_hash CHAR(64) NOT NULL,
    status VARCHAR(24) NOT NULL CHECK (status IN ('OPEN','ACCEPTED','AWAITING_CONFIRMATION','COMPLETED','CANCELLED','EXPIRED')),
    version BIGINT NOT NULL DEFAULT 1,
    deadline_at DATETIME(6) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    accepted_at DATETIME(6),
    submitted_at DATETIME(6),
    completed_at DATETIME(6),
    expired_at DATETIME(6),
    cancelled_at DATETIME(6),
    UNIQUE (publisher_id, request_key),
    CHECK (acceptor_id IS NULL OR publisher_id <> acceptor_id),
    CHECK (status='CANCELLED' OR (status IN ('OPEN','EXPIRED')) = (acceptor_id IS NULL)),
    FOREIGN KEY (publisher_id) REFERENCES user_account(id),
    FOREIGN KEY (acceptor_id) REFERENCES user_account(id),
    INDEX idx_errand_open(status, deadline_at),
    INDEX idx_errand_list(status, created_at, id),
    INDEX idx_errand_publish(publisher_id, created_at, id),
    INDEX idx_errand_accept(acceptor_id, created_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE cancellation_request (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL,
    requester_id BIGINT NOT NULL,
    reason TEXT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED','WITHDRAWN','TIMED_OUT','CLOSED')),
    created_at DATETIME(6) NOT NULL,
    expires_at DATETIME(6) NOT NULL,
    responded_at DATETIME(6),
    closed_at DATETIME(6),
    closed_by BIGINT,
    close_reason VARCHAR(80),
    CHECK (expires_at > created_at),
    FOREIGN KEY (task_id) REFERENCES errand_task(id),
    FOREIGN KEY (requester_id) REFERENCES user_account(id),
    FOREIGN KEY (closed_by) REFERENCES user_account(id),
    INDEX idx_cancel_task(task_id,status),
    INDEX idx_cancel_due(status,expires_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE task_dispute (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    task_id BIGINT NOT NULL,
    submitter_id BIGINT NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING','RESOLVED')),
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (task_id) REFERENCES errand_task(id),
    FOREIGN KEY (submitter_id) REFERENCES user_account(id),
    INDEX idx_dispute_task(task_id,status),
    INDEX idx_dispute_status(status,created_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE dispute_message (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dispute_id BIGINT NOT NULL,
    sender_id BIGINT NOT NULL,
    content TEXT NOT NULL,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (dispute_id) REFERENCES task_dispute(id),
    FOREIGN KEY (sender_id) REFERENCES user_account(id),
    INDEX idx_dispute_msg(dispute_id,created_at,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE dispute_handling_record (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    dispute_id BIGINT NOT NULL UNIQUE,
    operator_id BIGINT NOT NULL,
    opinion TEXT NOT NULL,
    reason TEXT NOT NULL,
    confirmation_ref VARCHAR(128),
    before_status VARCHAR(24) NOT NULL,
    after_status VARCHAR(24) NOT NULL,
    handled_at DATETIME(6) NOT NULL,
    FOREIGN KEY (dispute_id) REFERENCES task_dispute(id),
    FOREIGN KEY (operator_id) REFERENCES user_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- Temporary M1/M4 integration until the owning modules supply their adapters.
-- No administrative grants or publisher confirmations are seeded.
CREATE TABLE errand_permission (
    user_id BIGINT NOT NULL,
    permission_code VARCHAR(64) NOT NULL,
    PRIMARY KEY (user_id,permission_code),
    FOREIGN KEY (user_id) REFERENCES user_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE errand_confirmation (
    reference_id VARCHAR(128) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
    dispute_id BIGINT NOT NULL,
    publisher_id BIGINT NOT NULL,
    task_version BIGINT NOT NULL,
    FOREIGN KEY (dispute_id) REFERENCES task_dispute(id),
    FOREIGN KEY (publisher_id) REFERENCES user_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE errand_audit (
    handling_id BIGINT PRIMARY KEY,
    operator_id BIGINT NOT NULL,
    action_code VARCHAR(40) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    reason TEXT NOT NULL,
    task_id BIGINT NOT NULL,
    before_status VARCHAR(24) NOT NULL,
    after_status VARCHAR(24) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    FOREIGN KEY (handling_id) REFERENCES dispute_handling_record(id),
    FOREIGN KEY (operator_id) REFERENCES user_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
