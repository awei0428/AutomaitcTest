-- V18: 测试场景（多用例共享浏览器会话、阶段编排、场景报告）。

CREATE TABLE test_scenario (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500) NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    KEY idx_scenario_project (project_id, status, updated_at),
    CONSTRAINT fk_scenario_project FOREIGN KEY (project_id) REFERENCES test_project(id) ON DELETE CASCADE,
    CONSTRAINT chk_scenario_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE scenario_stage (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scenario_id BIGINT UNSIGNED NOT NULL,
    stage_index INT UNSIGNED NOT NULL,
    stage_type VARCHAR(16) NOT NULL,
    case_id BIGINT UNSIGNED NULL,
    failure_policy VARCHAR(16) NOT NULL DEFAULT 'STOP',
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_scenario_stage (scenario_id, stage_index),
    CONSTRAINT fk_stage_scenario FOREIGN KEY (scenario_id) REFERENCES test_scenario(id) ON DELETE CASCADE,
    CONSTRAINT fk_stage_case FOREIGN KEY (case_id) REFERENCES test_case(id) ON DELETE SET NULL,
    CONSTRAINT chk_stage_type CHECK (stage_type IN ('CASE', 'RESET')),
    CONSTRAINT chk_stage_failure CHECK (failure_policy IN ('STOP', 'CONTINUE'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE scenario_run (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scenario_id BIGINT UNSIGNED NOT NULL,
    project_id BIGINT UNSIGNED NOT NULL,
    status VARCHAR(16) NOT NULL,
    passed_stages INT UNSIGNED NOT NULL DEFAULT 0,
    failed_stages INT UNSIGNED NOT NULL DEFAULT 0,
    error VARCHAR(1000) NULL,
    started_at DATETIME(3) NULL,
    finished_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL,
    KEY idx_scenario_run (scenario_id, created_at),
    CONSTRAINT fk_scenario_run FOREIGN KEY (scenario_id) REFERENCES test_scenario(id) ON DELETE CASCADE,
    CONSTRAINT chk_scenario_run_status CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'FAILED', 'CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE scenario_stage_result (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    scenario_run_id BIGINT UNSIGNED NOT NULL,
    stage_index INT UNSIGNED NOT NULL,
    stage_type VARCHAR(16) NOT NULL,
    case_id BIGINT UNSIGNED NULL,
    case_title VARCHAR(150) NULL,
    status VARCHAR(16) NOT NULL,
    message VARCHAR(1000) NULL,
    resolved_inputs JSON NULL,
    steps JSON NULL,
    started_at DATETIME(3) NOT NULL,
    finished_at DATETIME(3) NULL,
    UNIQUE KEY uk_stage_run_index (scenario_run_id, stage_index),
    CONSTRAINT fk_stage_result_run FOREIGN KEY (scenario_run_id) REFERENCES scenario_run(id) ON DELETE CASCADE,
    CONSTRAINT chk_stage_result_status CHECK (status IN ('PASSED', 'FAILED', 'SKIPPED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
