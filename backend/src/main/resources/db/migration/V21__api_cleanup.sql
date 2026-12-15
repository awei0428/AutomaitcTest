-- V21: API 用例可选清理请求（测试数据清理）。

ALTER TABLE api_case
    ADD COLUMN cleanup JSON NULL AFTER variables;

ALTER TABLE api_run
    ADD COLUMN cleanup_result JSON NULL AFTER assertion_results;
