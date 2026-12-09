-- 项目台账权限区分（2026-11-02）
--
-- 背景：原先所有带 rdm:project:write 的人（含研发项目经理）都能改本部门任意项目，
--       系统里没有任何"只能动自己负责的项目"的约束；研发中心总监的 data_scope 也只是 DEPT_TREE，
--       并没有"研发部经理管全部项目"这回事。
--
-- 口径（后端 RdmScope 执行）：
--   1. 看得见：data_scope（ALL / DEPT_TREE / SELF）+ 成员关系；
--   2. 能改：持有 rdm:project:manage（研发部经理）→ 全量；否则必须是项目负责人
--      （rdm_project.manager_user_id = 本人，或 rdm_project_member.role_code = 'PROJECT_MANAGER'）；
--   3. "我参与的"页签：成员表里有任何角色记录都算（含商务主管 COMMERCIAL），与"我负责的"不同。
--
-- 本脚本只做一件事：新增"全量管理项目"权限码，并授予研发部经理（研发中心总监 role_id=14）与系统管理员。

-- 1. 权限码（permission_code 上有唯一键，重复执行用 INSERT IGNORE 跳过）
INSERT IGNORE INTO aoa_permission (permission_code, permission_name, module, description)
VALUES ('rdm:project:manage', '全量管理项目', 'rdm',
        '研发部经理专用：可跨部门操作项目台账中的全部项目；无此权限时只能操作自己负责的项目');

-- 2. 授权：研发中心总监 14（研发部经理）+ 系统管理员 1
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code = 'rdm:project:manage'
WHERE r.role_id IN (1, 14);

-- 3. 验证
SELECT r.role_id, r.role_name, r.data_scope, p.permission_code, p.permission_name
FROM aoa_role_permission rp
JOIN aoa_role_ r ON r.role_id = rp.role_id
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE p.permission_code = 'rdm:project:manage'
ORDER BY r.role_id;
