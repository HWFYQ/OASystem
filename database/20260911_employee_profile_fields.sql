-- 员工档案字段升级：已执行过员工信息相关历史脚本的数据库执行一次。
-- 保留导师、员工生效日期和账号有效期字段，兼容历史数据及登录校验；新页面和模板不再使用导师。
USE `oasys`;

ALTER TABLE `aoa_employee`
  ADD COLUMN `birth_date` DATE DEFAULT NULL AFTER `gender`,
  ADD COLUMN `home_address` VARCHAR(255) DEFAULT NULL AFTER `company_email`,
  ADD COLUMN `id_card` VARCHAR(255) DEFAULT NULL AFTER `home_address`;

UPDATE `aoa_employee` e
INNER JOIN `aoa_user` u ON (u.user_name = e.username OR (e.employee_no IS NOT NULL AND u.employee_no = e.employee_no))
SET e.birth_date = COALESCE(e.birth_date, u.user_birth),
    e.home_address = COALESCE(e.home_address, u.user_address),
    e.id_card = COALESCE(e.id_card, u.user_idcard),
    e.employment_start = COALESCE(e.employment_start, e.hire_date);
