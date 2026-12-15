-- V23: 测试向导（MCP 生成的有序测试用例向导）。

CREATE TABLE test_guide (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    project_id BIGINT UNSIGNED NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(500) NULL,
    source VARCHAR(16) NOT NULL DEFAULT 'MCP',
    status VARCHAR(16) NOT NULL DEFAULT 'ACTIVE',
    created_at DATETIME(3) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    KEY idx_guide_project (project_id, status, updated_at),
    CONSTRAINT fk_guide_project FOREIGN KEY (project_id) REFERENCES test_project(id) ON DELETE CASCADE,
    CONSTRAINT chk_guide_source CHECK (source IN ('MCP', 'MANUAL', 'AI')),
    CONSTRAINT chk_guide_status CHECK (status IN ('ACTIVE', 'ARCHIVED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE test_guide_node (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    guide_id BIGINT UNSIGNED NOT NULL,
    seq INT UNSIGNED NOT NULL,
    case_id BIGINT UNSIGNED NOT NULL,
    instruction VARCHAR(1000) NULL,
    expected VARCHAR(1000) NULL,
    created_at DATETIME(3) NOT NULL,
    UNIQUE KEY uk_guide_seq (guide_id, seq),
    CONSTRAINT fk_guide_node_guide FOREIGN KEY (guide_id) REFERENCES test_guide(id) ON DELETE CASCADE,
    CONSTRAINT fk_guide_node_case FOREIGN KEY (case_id) REFERENCES test_case(id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
