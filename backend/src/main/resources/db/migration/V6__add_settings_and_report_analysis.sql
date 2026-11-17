CREATE TABLE app_settings (
    id TINYINT UNSIGNED NOT NULL PRIMARY KEY,
    ai_base_url VARCHAR(500) NOT NULL DEFAULT '',
    ai_model VARCHAR(150) NOT NULL DEFAULT '',
    ai_key_cipher TEXT NULL,
    vision_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    max_cases TINYINT UNSIGNED NOT NULL DEFAULT 1,
    auto_ai_report BOOLEAN NOT NULL DEFAULT TRUE,
    report_title VARCHAR(150) NOT NULL DEFAULT 'Web 自动化测试报告',
    updated_at DATETIME(3) NOT NULL,
    CONSTRAINT chk_settings_id CHECK (id = 1),
    CONSTRAINT chk_settings_max_cases CHECK (max_cases BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

INSERT INTO app_settings(id, updated_at) VALUES (1, UTC_TIMESTAMP(3));

ALTER TABLE test_report
    ADD COLUMN ai_analysis TEXT NULL,
    ADD COLUMN analysis_status VARCHAR(20) NOT NULL DEFAULT 'NOT_CONFIGURED';
