-- 将登录用户名与真实工号拆分。适用于已执行员工信息相关旧脚本的数据库。
USE `oasys`;

ALTER TABLE `aoa_user`
  ADD COLUMN `employee_no` VARCHAR(30) DEFAULT NULL AFTER `user_name`,
  ADD UNIQUE KEY `uk_user_employee_no` (`employee_no`);

ALTER TABLE `aoa_employee`
  ADD COLUMN `username` VARCHAR(50) DEFAULT NULL COMMENT '登录用户名' AFTER `employee_id`,
  MODIFY COLUMN `employee_no` VARCHAR(30) DEFAULT NULL COMMENT '员工工号',
  ADD UNIQUE KEY `uk_employee_username` (`username`);

-- 旧版本把账号用户名写进了 employee_no；迁到 username 后不伪造历史工号。
UPDATE `aoa_employee` e
JOIN `aoa_user` u ON e.submitted_by = u.user_id
SET e.username = u.user_name,
    e.employee_no = u.employee_no
WHERE e.source IN ('ACCOUNT_SYNC', 'SELF_REGISTER');
