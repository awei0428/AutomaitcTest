-- V15: 记录每次运行解析后的测试数据，供跨用例引用（如注册邮箱 → 登录用例）。

ALTER TABLE test_run
    ADD COLUMN resolved_inputs JSON NULL AFTER total_steps;
