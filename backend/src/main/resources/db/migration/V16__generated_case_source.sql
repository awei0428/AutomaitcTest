-- V16: 规则生成的用例来源。

ALTER TABLE test_case DROP CHECK chk_case_source;
ALTER TABLE test_case
    ADD CONSTRAINT chk_case_source CHECK (source IN ('AI', 'MANUAL', 'MCP', 'GENERATED'));
