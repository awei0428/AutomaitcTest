ALTER TABLE test_step_result
    ADD COLUMN page_url VARCHAR(2048) NULL,
    ADD COLUMN expected_summary VARCHAR(1000) NULL,
    ADD COLUMN actual_summary VARCHAR(1000) NULL,
    ADD COLUMN failure_stage VARCHAR(32) NULL;
