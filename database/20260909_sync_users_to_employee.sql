-- 已执行过 20260909_employee_registration_approval.sql 的数据库，再执行本脚本一次。
USE `oasys`;

ALTER TABLE `aoa_employee`
  MODIFY COLUMN `mobile` VARCHAR(20) DEFAULT NULL,
  MODIFY COLUMN `company_email` VARCHAR(255) DEFAULT NULL COMMENT '公司邮箱',
  ADD COLUMN `personal_mail` VARCHAR(255) DEFAULT NULL COMMENT '个人邮箱' AFTER `company_email`,
  MODIFY COLUMN `source` VARCHAR(20) NOT NULL DEFAULT 'HR_IMPORT'
    COMMENT 'HR_IMPORT/SELF_REGISTER/ACCOUNT_SYNC' AFTER `personal_mail`,
  MODIFY COLUMN `dept_id` BIGINT DEFAULT NULL,
  MODIFY COLUMN `position_id` BIGINT DEFAULT NULL,
  MODIFY COLUMN `hire_date` DATE DEFAULT NULL;

INSERT INTO `aoa_employee`
(`username`,`employee_no`,`real_name`,`gender`,`mobile`,`company_email`,`personal_mail`,`source`,`dept_id`,`position_id`,`hire_date`,
 `status`,`submitted_by`,`submit_time`,`reviewed_by`,`review_time`,`review_remark`)
SELECT u.user_name, u.employee_no, COALESCE(u.user_realname,u.user_name), u.user_sex, u.user_mobile, u.company_email, u.personal_mail,
       'ACCOUNT_SYNC', u.dept_id, u.position_id, DATE(u.user_jointime), 'APPROVED', u.user_id,
       COALESCE(u.user_jointime,NOW()), 1, NOW(), '现有账号同步'
FROM `aoa_user` u
WHERE u.role_id <> 1 AND u.user_isoffice = 1
  AND NOT EXISTS (
    SELECT 1 FROM `aoa_employee` e WHERE e.username = u.user_name
  );
