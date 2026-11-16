CREATE TABLE test_case (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
    project_id BIGINT UNSIGNED NOT NULL,
    title VARCHAR(150) NOT NULL,
    requirement_text TEXT NOT NULL,
    page_path VARCHAR(512) NOT NULL,
    element_map JSON NOT NULL,
    steps JSON NOT NULL,
    source VARCHAR(16) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
    version INT UNSIGNED NOT NULL DEFAULT 1,
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    PRIMARY KEY (id),
    KEY idx_case_project_status (project_id, status, updated_at),
    CONSTRAINT fk_case_project FOREIGN KEY (project_id) REFERENCES test_project(id) ON DELETE RESTRICT,
    CONSTRAINT chk_case_source CHECK (source IN ('AI', 'MANUAL')),
    CONSTRAINT chk_case_status CHECK (status IN ('DRAFT', 'READY', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
