-- V4: 用例删除、管理员操作日志、邮件通知与 SMTP 配置。

-- 软删除：历史执行任务仍通过 test_run.case_snapshot 或该行读取用例信息。
ALTER TABLE test_case
    ADD COLUMN deleted_at DATETIME(3) NULL AFTER updated_at,
    ADD KEY idx_case_project_deleted (project_id, deleted_at, updated_at);

CREATE TABLE audit_log (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    workspace_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NULL,
    username VARCHAR(80) NOT NULL,
    action VARCHAR(64) NOT NULL,
    target_type VARCHAR(32) NULL,
    target_id VARCHAR(64) NULL,
    summary VARCHAR(500) NOT NULL,
    ip VARCHAR(64) NULL,
    user_agent VARCHAR(300) NULL,
    created_at DATETIME(3) NOT NULL,
    KEY idx_audit_workspace_created (workspace_id, created_at),
    KEY idx_audit_workspace_user (workspace_id, user_id, created_at),
    CONSTRAINT fk_audit_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id),
    CONSTRAINT fk_audit_user FOREIGN KEY (user_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE user_notification_setting (
    workspace_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    notify_email VARCHAR(255) NULL,
    auto_send BOOLEAN NOT NULL DEFAULT FALSE,
    cc_admin BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (workspace_id, user_id),
    CONSTRAINT fk_notify_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id),
    CONSTRAINT fk_notify_user FOREIGN KEY (user_id) REFERENCES app_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE workspace_settings
    ADD COLUMN smtp_enabled BOOLEAN NOT NULL DEFAULT FALSE AFTER report_title,
    ADD COLUMN smtp_host VARCHAR(255) NOT NULL DEFAULT '' AFTER smtp_enabled,
    ADD COLUMN smtp_port SMALLINT UNSIGNED NOT NULL DEFAULT 587 AFTER smtp_host,
    ADD COLUMN smtp_username VARCHAR(255) NOT NULL DEFAULT '' AFTER smtp_port,
    ADD COLUMN smtp_password_cipher TEXT NULL AFTER smtp_username,
    ADD COLUMN smtp_from VARCHAR(255) NOT NULL DEFAULT '' AFTER smtp_password_cipher,
    ADD COLUMN smtp_encryption VARCHAR(16) NOT NULL DEFAULT 'STARTTLS' AFTER smtp_from,
    ADD COLUMN smtp_admin_email VARCHAR(255) NOT NULL DEFAULT '' AFTER smtp_encryption,
    ADD CONSTRAINT chk_smtp_encryption CHECK (smtp_encryption IN ('NONE', 'STARTTLS', 'SSL'));

ALTER TABLE test_run
    ADD COLUMN mail_status VARCHAR(24) NULL AFTER total_steps,
    ADD COLUMN mail_recipient VARCHAR(500) NULL AFTER mail_status,
    ADD COLUMN mail_error VARCHAR(500) NULL AFTER mail_recipient,
    ADD COLUMN mail_sent_at DATETIME(3) NULL AFTER mail_error;
