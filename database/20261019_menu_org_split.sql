-- =====================================================================
-- 菜单职责拆分 + 商务部组织架构
-- 1) 研发项目管理(73) 只留研发过程类菜单
-- 2) 新增根菜单 100「项目经营管理」，经营/合同/成本类迁入
-- 3) 新增 101 研发看板
-- 4) 新建商务部 + 2 个岗位 + 2 个用户（经理/专员）+ 商务角色
-- 幂等性：对菜单/部门/角色按名称判断，用户按 user_name 判断
-- =====================================================================
USE oasys;

-- ---------- 1. 新根菜单：项目经营管理 ----------
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show)
SELECT '项目经营管理', 'Suitcase', '/pmop', NULL, 3, 1, 'menu', 'true'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_name='项目经营管理' AND parent_id IS NULL);
SET @pmop := (SELECT menu_id FROM aoa_sys_menu WHERE menu_name='项目经营管理' AND parent_id IS NULL LIMIT 1);

-- ---------- 2. 经营/合同/成本类菜单迁到 100 下 ----------
UPDATE aoa_sys_menu SET parent_id=@pmop WHERE menu_id IN (74,75,76,77,79,80,81,82,85,98); -- 项目台账/线索/投标/立项/目标成本/签证变更/计量结算/资金/经营看板/合同管理

-- ---------- 3. 研发项目管理下新增「研发看板」 ----------
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show)
SELECT '研发看板', 'DataBoard', '/rdm/dev-summary', 73, 1, 2, 'menu', 'true'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_url='/rdm/dev-summary');
SET @devboard := (SELECT menu_id FROM aoa_sys_menu WHERE menu_url='/rdm/dev-summary' LIMIT 1);

-- ---------- 4. 商务部 ----------
INSERT INTO aoa_dept (dept_name, parent_id, dept_create)
SELECT '商务部', NULL, NOW()
WHERE NOT EXISTS (SELECT 1 FROM aoa_dept WHERE dept_name='商务部');
SET @dept_biz := (SELECT dept_id FROM aoa_dept WHERE dept_name='商务部' LIMIT 1);

-- 岗位
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '商务部经理', 3, '项目经营管理：合同/成本/结算/资金', @dept_biz, NOW()
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='商务部经理' AND dept_id=@dept_biz);
INSERT INTO aoa_position (name, level, `describe`, dept_id, create_time)
SELECT '商务专员', 5, '合同与结算事务办理', @dept_biz, NOW()
WHERE NOT EXISTS (SELECT 1 FROM aoa_position WHERE name='商务专员' AND dept_id=@dept_biz);
SET @pos_mgr  := (SELECT position_id FROM aoa_position WHERE name='商务部经理' AND dept_id=@dept_biz LIMIT 1);
SET @pos_staff:= (SELECT position_id FROM aoa_position WHERE name='商务专员' AND dept_id=@dept_biz LIMIT 1);

-- ---------- 5. 商务角色（菜单：项目经营管理全部 + 流程与通知基础菜单） ----------
INSERT INTO aoa_role_ (role_name, menu_ids)
SELECT '商务经理', '[100,74,75,76,77,79,80,81,82,85,98,95,96,97,58,59,60,62,64,65,68,71,93]'
WHERE NOT EXISTS (SELECT 1 FROM aoa_role_ WHERE role_name='商务经理');
SET @role_mgr := (SELECT role_id FROM aoa_role_ WHERE role_name='商务经理' LIMIT 1);

INSERT INTO aoa_role_ (role_name, menu_ids)
SELECT '商务专员', '[100,74,75,76,77,79,80,81,82,85,98,95,96,97,58,59,60,62,64,65,68,71,93]'
WHERE NOT EXISTS (SELECT 1 FROM aoa_role_ WHERE role_name='商务专员');
SET @role_staff := (SELECT role_id FROM aoa_role_ WHERE role_name='商务专员' LIMIT 1);

-- ---------- 6. 商务部用户 ----------
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id,
                      user_mobile, user_jointime, registration_status, employment_type, account_status)
SELECT 'shangguoqiang', 'SW001', '123456', '沈国强', '男', @role_mgr, @dept_biz, @pos_mgr,
       '13800001001', NOW(), 1, 'REGULAR', 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='shangguoqiang');
INSERT INTO aoa_user (user_name, employee_no, password, user_realname, user_sex, role_id, dept_id, position_id,
                      user_mobile, user_jointime, registration_status, employment_type, account_status)
SELECT 'xuxiaolei', 'SW002', '123456', '徐晓蕾', '女', @role_staff, @dept_biz, @pos_staff,
       '13800001002', NOW(), 1, 'REGULAR', 'ACTIVE'
WHERE NOT EXISTS (SELECT 1 FROM aoa_user WHERE user_name='xuxiaolei');

-- ---------- 7. 部门负责人回填 ----------
UPDATE aoa_dept SET manager_id=(SELECT user_id FROM aoa_user WHERE user_name='shangguoqiang' LIMIT 1)
WHERE dept_id=@dept_biz;

-- ---------- 8. 经营开发角色(17)改为指向新分组，并去掉代码仓库 ----------
UPDATE aoa_role_ SET menu_ids='[100,74,75,76,77,79,80,81,82,85,98,95,96,97]'
WHERE role_id=17;

-- ---------- 9. 研发看板菜单授权：研发类角色补 101 ----------
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(CAST(menu_ids AS JSON), '$', @devboard)
WHERE role_id IN (14,15,16,19,18,20)
  AND menu_ids IS NOT NULL
  AND NOT JSON_CONTAINS(CAST(menu_ids AS JSON), CAST(@devboard AS CHAR));
