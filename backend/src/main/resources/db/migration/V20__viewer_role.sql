-- V20: 只读成员角色。

ALTER TABLE workspace_member DROP CHECK chk_member_role;
ALTER TABLE workspace_member
    ADD CONSTRAINT chk_member_role CHECK (role IN ('ADMIN', 'USER', 'VIEWER'));
