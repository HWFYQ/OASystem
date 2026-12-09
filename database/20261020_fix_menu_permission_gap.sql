-- ============================================================================
-- 补齐「菜单已授权、权限码缺失」的历史遗留缺口（20261020)
-- 现象：侧边栏能看到菜单，但页面接口返回「权限不足」
--   财务(6)       缺 rdm:budget:read / rdm:change:read / rdm:cost:read
--   公司领导(7)   缺 rdm:lead:read / setup:read / budget:read / change:read
--                    settlement:read / fund:read
--   经营开发(17)  缺 rdm:budget:read / change:read / cost:read
--                    settlement:read / fund:read
--   系统管理员(1) 缺 ai:chat、meeting:assistant（AI 助手与会议助手接口会 403）
--   抄送我的(65)  所有含该菜单的角色都缺 process:cc（后端未强制，仅补齐一致性）
-- 另：研发部部门经理 李四(3)、熊涛(8) 未挂研发角色，看不到任何研发菜单，
--     这里补挂研发项目经理(15)
-- 执行：mysql -uroot -p123456 -D oasys -e "source <本文件绝对路径>"
-- ============================================================================

CREATE TABLE IF NOT EXISTS bak_role_permission_20261020b AS
SELECT role_id, permission_id FROM aoa_role_permission;

-- ---------------------------------------------------------------- 1) 经营/财务只读权限
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT t.role_id, p.permission_id
FROM (
  SELECT 6 AS role_id, 'rdm:budget:read'     AS pc UNION ALL
  SELECT 6, 'rdm:change:read'                UNION ALL
  SELECT 6, 'rdm:cost:read'                  UNION ALL
  SELECT 7, 'rdm:lead:read'                  UNION ALL
  SELECT 7, 'rdm:setup:read'                 UNION ALL
  SELECT 7, 'rdm:budget:read'                UNION ALL
  SELECT 7, 'rdm:change:read'                UNION ALL
  SELECT 7, 'rdm:settlement:read'            UNION ALL
  SELECT 7, 'rdm:fund:read'                  UNION ALL
  SELECT 17, 'rdm:budget:read'               UNION ALL
  SELECT 17, 'rdm:change:read'               UNION ALL
  SELECT 17, 'rdm:cost:read'                 UNION ALL
  SELECT 17, 'rdm:settlement:read'           UNION ALL
  SELECT 17, 'rdm:fund:read'
) t
JOIN aoa_permission p ON p.permission_code = t.pc
WHERE NOT EXISTS (
  SELECT 1 FROM aoa_role_permission rp
  WHERE rp.role_id = t.role_id AND rp.permission_id = p.permission_id
);

-- ---------------------------------------------------------------- 2) 研发部部门经理补挂研发角色
INSERT INTO aoa_user_role (user_id, role_id, is_active, source, created_by)
SELECT t.user_id, 15, 1, 'MANUAL', 1
FROM (SELECT 3 AS user_id UNION ALL SELECT 8) t   -- 李四、熊涛（研发部）
WHERE NOT EXISTS (
  SELECT 1 FROM aoa_user_role ur WHERE ur.user_id = t.user_id AND ur.role_id = 15
);

-- ---------------------------------------------------------------- 3) 系统管理员补齐会拦截的权限码
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT 1, p.permission_id
FROM aoa_permission p
WHERE p.permission_code IN ('ai:chat', 'meeting:assistant')
  AND NOT EXISTS (
    SELECT 1 FROM aoa_role_permission rp
    WHERE rp.role_id = 1 AND rp.permission_id = p.permission_id
  );

-- ---------------------------------------------------------------- 4) 抄送我的(菜单65)补齐 process:cc
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code = 'process:cc'
WHERE JSON_CONTAINS(r.menu_ids, '65', '$')
  AND NOT EXISTS (
    SELECT 1 FROM aoa_role_permission rp
    WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id
  );
