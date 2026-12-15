-- V14: 用例测试数据（AI/Agent 生成，运行时可自动填入，也可人工覆盖）。

ALTER TABLE test_case
    ADD COLUMN test_data JSON NULL AFTER coverage_tags;
