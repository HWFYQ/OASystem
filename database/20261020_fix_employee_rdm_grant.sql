-- ============================================================================
-- 修复：普通员工(EMPLOYEE, role_id=3)被误授予「研发过程管理」菜单与权限
--
-- 来源：20261017_rdm_migration.sql 第 8) 节授权语句把 role_id = 3（普通员工）
--       也列进了研发菜单/权限名单（应为 14/15/16/19 四个研发角色）。
-- 现象：人事/财务/行政/市场等非研发员工登录后，侧边栏出现
--       「需求管理 / 缺陷管理 / 迭代管理 / 版本发布」，且能直接调用 /api/rdm/**
--       读写接口（例：琪琪 人事部 user_id=7、成毅 user_id=9 ...）。
-- 处理：1) 从普通员工角色收回 4 个研发菜单
--       2) 从普通员工角色收回 8 个研发权限码（保留 rdm:project:read）
--       3) 研发岗普通成员补挂对应研发角色，避免收回后研发同事也看不到
-- 执行：mysql -uroot -p123456 -D oasys -e "source <本文件绝对路径>"
-- ============================================================================

-- ---------------------------------------------------------------- 0) 先备份
CREATE TABLE IF NOT EXISTS bak_role_menu_20261020 AS
SELECT role_id, role_code, role_name, menu_ids FROM aoa_role_;

CREATE TABLE IF NOT EXISTS bak_role_permission_20261020 AS
SELECT role_id, permission_id FROM aoa_role_permission;

-- ---------------------------------------------------------------- 1) 收回菜单
-- 88 需求管理 / 89 缺陷管理 / 90 迭代管理 / 91 版本发布
UPDATE aoa_role_ r
JOIN (
  SELECT r2.role_id, JSON_ARRAYAGG(jt.menu_id) AS new_ids
  FROM aoa_role_ r2
  JOIN JSON_TABLE(r2.menu_ids, '$[*]' COLUMNS(menu_id BIGINT PATH '$')) jt
  WHERE r2.role_id = 3
    AND jt.menu_id NOT IN (88, 89, 90, 91)
  GROUP BY r2.role_id
) x ON x.role_id = r.role_id
SET r.menu_ids = x.new_ids;

-- ---------------------------------------------------------------- 2) 收回权限码
-- 保留 rdm:project:read（普通员工在任务/流程里需要只读引用项目列表）
DELETE rp FROM aoa_role_permission rp
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE rp.role_id = 3
  AND p.permission_code IN ('rdm:requirement:read', 'rdm:requirement:write',
                            'rdm:bug:read',         'rdm:bug:write',
                            'rdm:iteration:read',   'rdm:iteration:write',
                            'rdm:release:read',     'rdm:release:write');

-- ---------------------------------------------------------------- 3) 研发岗补挂角色
-- 此前这些研发同事只有普通员工角色，靠越权的 EMPLOYEE 菜单才看到研发功能
-- 15 研发项目经理（开发）/ 16 产品需求主管 / 18 运维工程师 / 19 质量测试工程师
INSERT INTO aoa_user_role (user_id, role_id, is_active, source, created_by)
SELECT t.user_id, t.role_id, 1, 'MANUAL', 1
FROM (
  SELECT 2  AS user_id, 15 AS role_id UNION ALL  -- 张三   研发部
  SELECT 18 AS user_id, 15 AS role_id UNION ALL  -- 陈昊   研发部
  SELECT 19 AS user_id, 15 AS role_id UNION ALL  -- 刘洋   研发部
  SELECT 48 AS user_id, 15 AS role_id UNION ALL  -- 周琳   研发部
  SELECT 49 AS user_id, 15 AS role_id UNION ALL  -- 杨光   研发部
  SELECT 74 AS user_id, 15 AS role_id UNION ALL  -- 杨浩   前端组
  SELECT 75 AS user_id, 15 AS role_id UNION ALL  -- 陆强   后端组
  SELECT 77 AS user_id, 16 AS role_id UNION ALL  -- 苏娜   产品组
  SELECT 78 AS user_id, 18 AS role_id UNION ALL  -- 吴军   运维组
  SELECT 76 AS user_id, 19 AS role_id UNION ALL  -- 韩冰   测试组
  SELECT 79 AS user_id, 19 AS role_id            -- 田宇   测试组
) t
WHERE NOT EXISTS (
  SELECT 1 FROM aoa_user_role ur WHERE ur.user_id = t.user_id AND ur.role_id = t.role_id
);

-- ---------------------------------------------------------------- 4) 研发看板只读给领导/运维
-- 「研发看板」菜单(101)已授给 公司领导(7)/运维(18)，但两者没有 rdm:iteration:read，
-- 汇总与燃尽/速率接口会 403，这里补上只读权限
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT t.role_id, 130
FROM (SELECT 7 AS role_id UNION ALL SELECT 18) t
WHERE NOT EXISTS (
  SELECT 1 FROM aoa_role_permission rp WHERE rp.role_id = t.role_id AND rp.permission_id = 130
);

-- ---------------------------------------------------------------- 5) 清理悬空菜单ID
-- 20261017 迁移删除了菜单 83/84/86，但角色 menu_ids 里仍留着这些 ID
UPDATE aoa_role_ r
JOIN (
  SELECT r2.role_id, JSON_ARRAYAGG(jt.menu_id) AS new_ids, JSON_LENGTH(r2.menu_ids) AS old_len
  FROM aoa_role_ r2
  JOIN JSON_TABLE(r2.menu_ids, '$[*]' COLUMNS(menu_id BIGINT PATH '$')) jt
  JOIN aoa_sys_menu m ON m.menu_id = jt.menu_id
  GROUP BY r2.role_id, r2.menu_ids
) x ON x.role_id = r.role_id AND JSON_LENGTH(x.new_ids) <> x.old_len
SET r.menu_ids = x.new_ids;
