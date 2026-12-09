-- ============================================================
-- 主管职责（FUNCTIONAL 角色）显示名收敛：XX专员 → XX
-- 日期：2026-10-12
--
-- 背景：
--   用户管理列表的「主管职责」列显示的是 FUNCTIONAL 附加角色名，
--   原名为「人事专员 / 财务专员 / 行政专员」，与「职位名称」列里的
--   岗位名（人事专员、会计、培训专员……）重名，读起来分不清这一列
--   到底是"职责"还是"岗位"。收敛成「人事 / 财务 / 行政」，一眼可辨。
--
-- 说明：
--   1) 只改显示名。role_code 保持不变——后端授权、审批流审批人解析、
--      考勤旷工预警收件人全部按 role_code 判定，改名不影响任何权限。
--   2) 前端代码里出现的「人事专员」「行政专员」等字样均为注释与界面文案，
--      判断逻辑一律走 roleCode / permission 码，不依赖角色显示名。
--   3) 幂等，可重复执行。
-- ============================================================

UPDATE `aoa_role_` SET `role_name` = '人事' WHERE `role_code` = 'HR_SPECIALIST';
UPDATE `aoa_role_` SET `role_name` = '财务' WHERE `role_code` = 'FINANCE';
UPDATE `aoa_role_` SET `role_name` = '行政' WHERE `role_code` = 'ADMIN_SPECIALIST';

-- 结果校验
SELECT `role_id`, `role_code`, `role_name`, `role_type`, `role_describe`
FROM `aoa_role_` ORDER BY `role_id`;
