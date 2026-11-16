CREATE TABLE test_run (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT UNSIGNED NOT NULL,
    case_id BIGINT UNSIGNED NOT NULL,
    case_version INT UNSIGNED NOT NULL,
    status VARCHAR(16) NOT NULL,
    passed_count INT UNSIGNED NOT NULL DEFAULT 0,
    failed_count INT UNSIGNED NOT NULL DEFAULT 0,
    failure_reason VARCHAR(1000) NULL,
    started_at DATETIME(3) NULL,
    finished_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    KEY idx_run_project_created (project_id, created_at),
    KEY idx_run_case_created (case_id, created_at),
    CONSTRAINT fk_run_project FOREIGN KEY (project_id) REFERENCES test_project(id) ON DELETE RESTRICT,
    CONSTRAINT fk_run_case FOREIGN KEY (case_id) REFERENCES test_case(id) ON DELETE RESTRICT,
    CONSTRAINT chk_run_status CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE test_step_result (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    run_id BIGINT UNSIGNED NOT NULL,
    step_index INT UNSIGNED NOT NULL,
    action VARCHAR(32) NOT NULL,
    target_element_id VARCHAR(16) NULL,
    status VARCHAR(16) NOT NULL,
    duration_ms BIGINT UNSIGNED NOT NULL,
    message VARCHAR(1000) NOT NULL,
    screenshot_name VARCHAR(100) NULL,
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_step_run_index (run_id, step_index),
    CONSTRAINT fk_step_run FOREIGN KEY (run_id) REFERENCES test_run(id) ON DELETE RESTRICT,
    CONSTRAINT chk_step_status CHECK (status IN ('PASSED', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE test_report (
    run_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    summary VARCHAR(1000) NOT NULL,
    generated_at DATETIME(3) NOT NULL,
    CONSTRAINT fk_report_run FOREIGN KEY (run_id) REFERENCES test_run(id) ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
