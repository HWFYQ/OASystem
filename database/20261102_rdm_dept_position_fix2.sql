-- 研发部组内职位治理（合并版，2026-11-02）
-- 要点：组织树/通讯录展示的是 aoa_employee（账号同步建档）的 dept_id/position_id，
--      所以 aoa_user 与 aoa_employee 必须一起改，只改一张表界面不会变。
-- 内容：1) 撤销组长职位，每组保留 1 名项目经理，其余为工程师/助理；
--      2) 研发部直属 4 人分入对应小组；
--      3) aoa_employee 与 aoa_user 按用户名全量同步研发部范围；
--      4) 给新增的 9 名组员补建 aoa_employee 档案（否则组织树不显示）。
-- 可重复执行。
USE oasys;

-- ==================== 职位变量 ====================
SET @pos_pm   = (SELECT position_id FROM aoa_position WHERE name='项目经理' ORDER BY position_id LIMIT 1);
SET @pos_pa   = (SELECT position_id FROM aoa_position WHERE name='产品助理' AND dept_id=19);
SET @pos_fe   = (SELECT position_id FROM aoa_position WHERE name='前端工程师' AND dept_id=20);
SET @pos_be   = (SELECT position_id FROM aoa_position WHERE name='后端工程师' AND dept_id=21);
SET @pos_qa   = (SELECT position_id FROM aoa_position WHERE name='测试工程师' ORDER BY position_id LIMIT 1);
SET @pos_ops  = (SELECT position_id FROM aoa_position WHERE name='运维工程师' AND dept_id=23);
SET @pos_arch = (SELECT position_id FROM aoa_position WHERE name='技术架构师' LIMIT 1);

-- ==================== 1. aoa_user：每组一名项目经理，其余归工程师/助理 ====================
-- 项目经理：产品组 张宏、前端组 杨浩、后端组 李伟、测试组 马晓东、运维组 郭建
UPDATE aoa_user SET position_id=@pos_pm WHERE user_id IN (66,74,67,72,71);
-- 组员
UPDATE aoa_user SET position_id=@pos_pa  WHERE user_id IN (68,77,87,88);
UPDATE aoa_user SET position_id=@pos_fe  WHERE user_id IN (82,83,89,90);
UPDATE aoa_user SET position_id=@pos_be  WHERE user_id IN (73,75,91,92);
UPDATE aoa_user SET position_id=@pos_qa  WHERE user_id IN (76,79,84,93,94);
UPDATE aoa_user SET position_id=@pos_ops WHERE user_id IN (78,85,95);

-- ==================== 2. 研发部直属 4 人分入小组（aoa_user） ====================
-- 周琳(产品经理)→产品组；陈昊(研发工程师)→后端组；杨光(技术架构师)→后端组；刘洋(测试工程师)→测试组
UPDATE aoa_user SET dept_id=19 WHERE user_id=48;
UPDATE aoa_user SET dept_id=21 WHERE user_id IN (18,49);
UPDATE aoa_user SET dept_id=22 WHERE user_id=19;

-- ==================== 3. 删除不再使用的组长职位 ====================
DELETE FROM aoa_position
WHERE name IN ('前端组长','后端组长','测试组长','运维组长')
  AND dept_id IN (20,21,22,23);

-- ==================== 4. aoa_employee 与 aoa_user 同步（研发部范围） ====================
UPDATE aoa_employee e
JOIN aoa_user u ON u.user_name = e.username
SET e.dept_id = u.dept_id, e.position_id = u.position_id
WHERE u.dept_id IN (2,19,20,21,22,23);

-- ==================== 5. 给 9 名新组员补建 aoa_employee 档案 ====================
INSERT INTO aoa_employee (username, employee_no, real_name, gender, mobile, company_email, source,
                          dept_id, position_id, hire_date, employment_type, employment_status,
                          employment_start, status, submitted_by, submit_time)
SELECT u.user_name, u.employee_no, u.user_realname, u.user_sex, u.user_mobile,
       CONCAT(u.user_name, '@oa.com'), 'ACCOUNT_SYNC',
       u.dept_id, u.position_id, CURDATE(), 'REGULAR', 'ACTIVE',
       CURDATE(), 'APPROVED', 1, NOW()
FROM aoa_user u
WHERE u.user_id IN (87,88,89,90,91,92,93,94,95)
  AND NOT EXISTS (SELECT 1 FROM aoa_employee e WHERE e.username = u.user_name);
