-- 人事专员考勤打卡记录与统计管理（MySQL 8.x，可重复执行）

-- 1. 权限点
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
  ('attendance:record:read','查看打卡记录','attendance','人事专员查看员工打卡明细'),
  ('attendance:record:create','新增打卡记录','attendance','人事专员为员工补录打卡'),
  ('attendance:record:update','编辑打卡记录','attendance','人事专员修正员工打卡记录'),
  ('attendance:record:delete','删除打卡记录','attendance','人事专员删除员工打卡记录'),
  ('attendance:record:export','导出打卡记录','attendance','导出考勤打卡明细'),
  ('attendance:record:import','导入外部考勤数据','attendance','批量导入外部考勤数据'),
  ('attendance:statistics:read','查看打卡统计','attendance','查看员工考勤汇总统计'),
  ('attendance:statistics:export','导出打卡统计','attendance','导出员工考勤汇总'),
  ('attendance:statistics:detail:read','查看个人考勤明细','attendance','查看员工指定周期内每日考勤明细')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`), `description`=VALUES(`description`);

-- 2. 人事专员拥有全部考勤管理权限
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code = 'HR_SPECIALIST' AND p.permission_code LIKE 'attendance:%';

-- 3. 部门经理/公司领导可查看统计（用于管理参考）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('DEPT_MANAGER','COMPANY_LEADER') AND p.permission_code IN ('attendance:statistics:read','attendance:statistics:export','attendance:statistics:detail:read');

-- 4. 系统管理员可查看统计（便于测试）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN') AND p.permission_code LIKE 'attendance:statistics:%';

-- 5. 菜单：打卡记录、打卡统计（挂在考勤日程 parent_id=3 下）
SET @record_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu`);
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @record_menu_id,'打卡记录','Document','attendance/records',3,4,2,'C','true','attendance:record:read'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='attendance/records');

SET @record_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='attendance/records' LIMIT 1);

SET @stats_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu`);
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @stats_menu_id,'打卡统计','DataAnalysis','attendance/statistics',3,5,2,'C','true','attendance:statistics:read'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='attendance/statistics');

SET @stats_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='attendance/statistics' LIMIT 1);

-- 6. 给人事专员追加这两个菜单
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @record_menu_id)
WHERE r.role_code = 'HR_SPECIALIST'
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@record_menu_id AS JSON), '$');

UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @stats_menu_id)
WHERE r.role_code = 'HR_SPECIALIST'
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@stats_menu_id AS JSON), '$');

-- 7. 给部门经理/公司领导追加统计菜单
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @stats_menu_id)
WHERE r.role_code IN ('DEPT_MANAGER','COMPANY_LEADER')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@stats_menu_id AS JSON), '$');

-- 8. 给系统管理员追加两个菜单（便于测试）
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @record_menu_id)
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@record_menu_id AS JSON), '$');

UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @stats_menu_id)
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@stats_menu_id AS JSON), '$');
