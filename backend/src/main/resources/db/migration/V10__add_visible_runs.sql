ALTER TABLE test_run DROP CHECK chk_run_status;
ALTER TABLE test_run
    ADD COLUMN visible_browser BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN total_steps TINYINT UNSIGNED NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_run_status CHECK (status IN ('QUEUED', 'RUNNING', 'PASSED', 'FAILED', 'CANCELLED'));

UPDATE test_run SET total_steps = COALESCE(JSON_LENGTH(case_snapshot, '$.steps'), passed_count + failed_count);
