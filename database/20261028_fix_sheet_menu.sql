/*
 * 修复：智能表格 5 个菜单（111~115）谁登录都看不到
 *
 * 根因：菜单已插入 aoa_sys_menu，但没有写进任何角色的 menu_ids。
 *       UserServiceImpl.getUserMenus 只按角色的 menu_ids JSON 展开菜单，
 *       菜单表里的 perm_code 在这条链路上不参与过滤——所以配了权限码也没用。
 *
 * 幂等：用 INSTR 判断是否已包含，重复执行不会重复追加（重复 id 会让菜单渲染两次）。
 */

/* 系统管理员(1)：5 项全给。
   必须同时补父菜单 73，否则 111~115 的 parent_id 不在集合里，
   buildMenuTree 会把它们当成 5 个一级菜单平铺到侧边栏顶上。 */
UPDATE aoa_role_
SET menu_ids = CONCAT(LEFT(menu_ids, CHAR_LENGTH(menu_ids) - 1), ', 73, 111, 112, 113, 114, 115]')
WHERE role_id = 1 AND INSTR(menu_ids, '111') = 0;

/* 研发中心总监(14)：唯一持有 sheet:rule:manage 的研发角色，5 项全给（父菜单 73 已有）。 */
UPDATE aoa_role_
SET menu_ids = CONCAT(LEFT(menu_ids, CHAR_LENGTH(menu_ids) - 1), ', 111, 112, 113, 114, 115]')
WHERE role_id = 14 AND INSTR(menu_ids, '111') = 0;

/* 研发项目经理(15) / 产品需求主管(16)：没有 sheet:rule:manage，
   不给 112(运行日志)、113(计划体检)，否则点进去就是 403。 */
UPDATE aoa_role_
SET menu_ids = CONCAT(LEFT(menu_ids, CHAR_LENGTH(menu_ids) - 1), ', 111, 114, 115]')
WHERE role_id IN (15, 16) AND INSTR(menu_ids, '111') = 0;

/* 行政(8)：P4 自建表的典型用户（资产登记表、会议室登记这类）。
   它本来就没有「研发项目管理」，也不该有，所以 114/115 会作为一级菜单出现——正是想要的。 */
UPDATE aoa_role_
SET menu_ids = CONCAT(LEFT(menu_ids, CHAR_LENGTH(menu_ids) - 1), ', 114, 115]')
WHERE role_id = 8 AND INSTR(menu_ids, '114') = 0;

/* 运维(18) / 质量测试(19)：研发部角色，只有 view:read，给任务视图即可。 */
UPDATE aoa_role_
SET menu_ids = CONCAT(LEFT(menu_ids, CHAR_LENGTH(menu_ids) - 1), ', 111]')
WHERE role_id IN (18, 19) AND INSTR(menu_ids, '111') = 0;

/* 校验：应看到 1 行 111、1 行 114 等，且 role 1 含 73 */
SELECT role_id, role_name,
       INSTR(menu_ids, '73')  > 0 AS has_parent_73,
       INSTR(menu_ids, '111') > 0 AS has_task_view,
       INSTR(menu_ids, '112') > 0 AS has_automation,
       INSTR(menu_ids, '113') > 0 AS has_review,
       INSTR(menu_ids, '114') > 0 AS has_manage,
       INSTR(menu_ids, '115') > 0 AS has_form
FROM aoa_role_
WHERE role_id IN (1, 8, 14, 15, 16, 18, 19)
ORDER BY role_id;
