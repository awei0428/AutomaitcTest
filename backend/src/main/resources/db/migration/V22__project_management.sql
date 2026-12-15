-- V22: 项目隐藏与软删除。

ALTER TABLE test_project
    ADD COLUMN hidden TINYINT(1) NOT NULL DEFAULT 0 AFTER status,
    ADD COLUMN deleted_at DATETIME(3) NULL AFTER hidden;
