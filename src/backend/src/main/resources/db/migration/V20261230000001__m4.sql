ALTER TABLE user_restriction ADD COLUMN created_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6);

CREATE TABLE `role` (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE
);
CREATE TABLE permission (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    code VARCHAR(64) NOT NULL UNIQUE
);
CREATE TABLE user_role (
    user_id BIGINT NOT NULL,
    role_id BIGINT NOT NULL,
    PRIMARY KEY(user_id,role_id),
    FOREIGN KEY(user_id) REFERENCES user_account(id),
    FOREIGN KEY(role_id) REFERENCES `role`(id)
);
CREATE TABLE role_permission (
    role_id BIGINT NOT NULL,
    permission_id BIGINT NOT NULL,
    PRIMARY KEY(role_id,permission_id),
    FOREIGN KEY(role_id) REFERENCES `role`(id),
    FOREIGN KEY(permission_id) REFERENCES permission(id)
);
INSERT INTO permission(code) VALUES ('report:handle'),('account:limit'),('board:manage'),('audit:read');

CREATE TABLE report (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    reporter_id BIGINT NOT NULL,
    target_type VARCHAR(16) NOT NULL,
    target_id BIGINT NOT NULL,
    reason VARCHAR(32) NOT NULL,
    detail VARCHAR(500),
    created_at DATETIME(6) NOT NULL,
    action VARCHAR(32),
    conclusion VARCHAR(500),
    operator_id BIGINT,
    processed_at DATETIME(6),
    pending_key INT GENERATED ALWAYS AS (CASE WHEN action IS NULL THEN 1 ELSE NULL END) STORED,
    UNIQUE(reporter_id,target_type,target_id,pending_key),
    FOREIGN KEY(reporter_id) REFERENCES user_account(id),
    FOREIGN KEY(operator_id) REFERENCES user_account(id)
);
CREATE INDEX report_owner ON report(reporter_id,created_at,id);
CREATE INDEX report_queue ON report(action,created_at,id);
CREATE INDEX report_target ON report(target_type,target_id);

CREATE TABLE admin_audit_log (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    operator_id BIGINT NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(32) NOT NULL,
    target_id BIGINT NOT NULL,
    reason VARCHAR(500) NOT NULL,
    created_at DATETIME(6) NOT NULL,
    extra_json JSON,
    FOREIGN KEY(operator_id) REFERENCES user_account(id)
);
CREATE INDEX audit_operator ON admin_audit_log(operator_id,created_at,id);
CREATE INDEX audit_target ON admin_audit_log(target_type,target_id,created_at,id);
CREATE INDEX audit_action ON admin_audit_log(action,created_at,id);
CREATE INDEX audit_time ON admin_audit_log(created_at,id);
