-- V13: 用例覆盖元数据与跨页用例（跨页信息保存在 steps/element_map 的 flowPages 中）。

ALTER TABLE test_case
    ADD COLUMN case_type VARCHAR(32) NULL AFTER source,
    ADD COLUMN technique VARCHAR(40) NULL AFTER case_type,
    ADD COLUMN priority VARCHAR(8) NULL AFTER technique,
    ADD COLUMN coverage_tags JSON NULL AFTER priority;
