-- V19: API 接口测试（请求用例、变量、断言、运行报告）。

CREATE TABLE api_case (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500) NULL,
    method VARCHAR(10) NOT NULL,
    path VARCHAR(1000) NOT NULL,
    headers JSON NULL,
    query_params JSON NULL,
    body MEDIUMTEXT NULL,
    assertions JSON NULL,
    variables JSON NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    KEY idx_api_case_project (project_id, status, updated_at),
    CONSTRAINT fk_api_case_project FOREIGN KEY (project_id) REFERENCES test_project(id) ON DELETE CASCADE,
    CONSTRAINT chk_api_case_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE api_run (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    api_case_id BIGINT UNSIGNED NOT NULL,
    project_id BIGINT UNSIGNED NOT NULL,
    status VARCHAR(16) NOT NULL,
    http_status INT NULL,
    duration_ms BIGINT NULL,
    request_snapshot JSON NULL,
    response_headers JSON NULL,
    response_body MEDIUMTEXT NULL,
    assertion_results JSON NULL,
    passed_count INT UNSIGNED NOT NULL DEFAULT 0,
    failed_count INT UNSIGNED NOT NULL DEFAULT 0,
    error VARCHAR(1000) NULL,
    created_at DATETIME(3) NOT NULL,
    started_at DATETIME(3) NULL,
    finished_at DATETIME(3) NULL,
    KEY idx_api_run (project_id, created_at),
    KEY idx_api_run_case (api_case_id, created_at),
    CONSTRAINT fk_api_run_case FOREIGN KEY (api_case_id) REFERENCES api_case(id) ON DELETE CASCADE,
    CONSTRAINT chk_api_run_status CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'FAILED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
