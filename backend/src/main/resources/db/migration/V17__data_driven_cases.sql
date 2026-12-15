-- V17: 数据驱动用例与运行分组。

ALTER TABLE test_case
    ADD COLUMN data_sets JSON NULL AFTER test_data;

ALTER TABLE test_run
    ADD COLUMN run_group CHAR(36) NULL AFTER resolved_inputs,
    ADD COLUMN data_set_name VARCHAR(120) NULL AFTER run_group;
