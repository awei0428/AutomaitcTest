CREATE TABLE workspace (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    created_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO workspace(id, name, created_at) VALUES (1, '默认工作空间', UTC_TIMESTAMP(3));

CREATE TABLE workspace_settings (
    workspace_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    ai_base_url VARCHAR(500) NOT NULL DEFAULT '',
    ai_model VARCHAR(150) NOT NULL DEFAULT '',
    ai_key_cipher TEXT NULL,
    vision_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    max_cases TINYINT UNSIGNED NOT NULL DEFAULT 1,
    auto_ai_report BOOLEAN NOT NULL DEFAULT TRUE,
    report_title VARCHAR(150) NOT NULL DEFAULT 'Web 自动化测试报告',
    updated_at DATETIME(3) NOT NULL,
    CONSTRAINT fk_settings_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO workspace_settings(workspace_id,ai_base_url,ai_model,ai_key_cipher,
    vision_enabled,max_cases,auto_ai_report,report_title,updated_at)
SELECT 1,ai_base_url,ai_model,ai_key_cipher,vision_enabled,max_cases,
    auto_ai_report,report_title,updated_at FROM app_settings WHERE id=1;

CREATE TABLE app_user (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    username VARCHAR(80) NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_user_username (username),
    CONSTRAINT chk_user_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE workspace_member (
    workspace_id BIGINT UNSIGNED NOT NULL,
    user_id BIGINT UNSIGNED NOT NULL,
    role VARCHAR(16) NOT NULL,
    PRIMARY KEY (workspace_id, user_id),
    KEY idx_member_user (user_id),
    CONSTRAINT fk_member_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id),
    CONSTRAINT fk_member_user FOREIGN KEY (user_id) REFERENCES app_user(id),
    CONSTRAINT chk_member_role CHECK (role IN ('ADMIN', 'USER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE auth_session (
    token_hash CHAR(64) NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    workspace_id BIGINT UNSIGNED NOT NULL,
    expires_at DATETIME(3) NOT NULL,
    KEY idx_session_expiry (expires_at),
    KEY idx_session_user (user_id),
    CONSTRAINT fk_session_user FOREIGN KEY (user_id) REFERENCES app_user(id),
    CONSTRAINT fk_session_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mcp_access_token (
    token_hash CHAR(64) NOT NULL PRIMARY KEY,
    user_id BIGINT UNSIGNED NOT NULL,
    workspace_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_mcp_user_workspace (user_id, workspace_id),
    CONSTRAINT fk_mcp_user FOREIGN KEY (user_id) REFERENCES app_user(id),
    CONSTRAINT fk_mcp_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

ALTER TABLE test_project ADD COLUMN workspace_id BIGINT UNSIGNED NOT NULL DEFAULT 1;
ALTER TABLE test_project ADD KEY idx_project_workspace_status (workspace_id, status, updated_at);
ALTER TABLE test_project ADD CONSTRAINT fk_project_workspace FOREIGN KEY (workspace_id) REFERENCES workspace(id);

CREATE TABLE page_snapshot (
    project_id BIGINT UNSIGNED NOT NULL,
    page_path VARCHAR(512) NOT NULL,
    snapshot JSON NOT NULL,
    total_elements INT UNSIGNED NOT NULL,
    truncated BOOLEAN NOT NULL,
    scanned_at DATETIME(3) NOT NULL,
    PRIMARY KEY (project_id, page_path),
    CONSTRAINT fk_snapshot_project FOREIGN KEY (project_id) REFERENCES test_project(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO page_snapshot(project_id, page_path, snapshot, total_elements, truncated, scanned_at)
SELECT id, dom_page_path, dom_snapshot,
    COALESCE(CAST(JSON_UNQUOTE(JSON_EXTRACT(dom_snapshot, '$.totalElements')) AS UNSIGNED), 0),
    COALESCE(JSON_EXTRACT(dom_snapshot, '$.truncated') = true, false),
    dom_scanned_at FROM test_project
WHERE dom_snapshot IS NOT NULL AND dom_page_path IS NOT NULL;

CREATE TABLE target_allowlist (
    origin VARCHAR(512) NOT NULL PRIMARY KEY,
    created_at DATETIME(3) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
