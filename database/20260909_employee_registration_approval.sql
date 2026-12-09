-- 在 Navicat 中选择 oasys 数据库后执行一次。
-- 已全量重新执行 oasys-mysql8.sql 的数据库不需要再执行本脚本。
USE `oasys`;

ALTER TABLE `aoa_user`
  ADD COLUMN `employee_no` VARCHAR(30) DEFAULT NULL AFTER `user_name`,
  ADD UNIQUE KEY `uk_user_employee_no` (`employee_no`),
  ADD COLUMN `registration_status` TINYINT NOT NULL DEFAULT 1 COMMENT '注册审核:0待审核 1通过 2驳回' AFTER `user_isoffice`,
  ADD COLUMN `self_registered` TINYINT NOT NULL DEFAULT 0 COMMENT '是否登录页自助注册' AFTER `registration_status`,
  ADD COLUMN `registration_review_by` BIGINT DEFAULT NULL AFTER `self_registered`,
  ADD COLUMN `registration_review_time` DATETIME DEFAULT NULL AFTER `registration_review_by`,
  ADD COLUMN `registration_review_remark` VARCHAR(255) DEFAULT NULL AFTER `registration_review_time`;

CREATE TABLE IF NOT EXISTS `aoa_employee` (
  `employee_id`    BIGINT       NOT NULL AUTO_INCREMENT,
  `username`       VARCHAR(50)  DEFAULT NULL COMMENT '登录用户名',
  `employee_no`    VARCHAR(30)  DEFAULT NULL COMMENT '员工工号',
  `real_name`      VARCHAR(50)  NOT NULL,
  `gender`         VARCHAR(10)  DEFAULT NULL,
  `birth_date`     DATE         DEFAULT NULL,
  `mobile`         VARCHAR(20)  DEFAULT NULL,
  `email`          VARCHAR(255) DEFAULT NULL,
  `home_address`   VARCHAR(255) DEFAULT NULL,
  `id_card`        VARCHAR(255) DEFAULT NULL,
  `source`         VARCHAR(20)  NOT NULL DEFAULT 'HR_IMPORT' COMMENT 'HR_IMPORT/SELF_REGISTER/ACCOUNT_SYNC',
  `dept_id`        BIGINT       DEFAULT NULL,
  `position_id`    BIGINT       DEFAULT NULL,
  `hire_date`      DATE         DEFAULT NULL,
  `status`         VARCHAR(20)  NOT NULL DEFAULT 'PENDING',
  `submitted_by`   BIGINT       NOT NULL,
  `submit_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `reviewed_by`    BIGINT       DEFAULT NULL,
  `review_time`    DATETIME     DEFAULT NULL,
  `review_remark`  VARCHAR(255) DEFAULT NULL,
  PRIMARY KEY (`employee_id`),
  UNIQUE KEY `uk_employee_username` (`username`),
  UNIQUE KEY `uk_employee_no` (`employee_no`),
  KEY `idx_employee_status` (`status`),
  KEY `idx_employee_dept` (`dept_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='员工信息：人事上传后暂存，管理员审核通过后进入正式列表';

INSERT INTO `aoa_role_` (`role_id`,`role_name`,`role_value`,`role_describe`,`menu_ids`,`create_time`)
VALUES (4,'人事总监',4,'员工信息上传与查看','[]',NOW())
ON DUPLICATE KEY UPDATE `role_name`=VALUES(`role_name`), `role_describe`=VALUES(`role_describe`);

INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`) VALUES
(35,'注册审批','UserFilled','/system/registration',2,5,2,'C','true','system:registration'),
(36,'员工信息','Postcard','/system/employee',2,6,2,'C','true','system:employee')
ON DUPLICATE KEY UPDATE `menu_name`=VALUES(`menu_name`), `menu_icon`=VALUES(`menu_icon`),
  `menu_url`=VALUES(`menu_url`), `parent_id`=VALUES(`parent_id`), `sort_id`=VALUES(`sort_id`),
  `is_show`=VALUES(`is_show`), `perm_code`=VALUES(`perm_code`);

UPDATE `aoa_role_`
SET `menu_ids`='[1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16,17,18,19,20,21,22,23,24,25,26,27,29,30,31,32,33,34,35,36]'
WHERE `role_id`=1;

UPDATE `aoa_role_`
SET `menu_ids`='[1,2,3,4,5,6,7,8,9,10,15,16,17,18,19,20,21,22,23,24,25,26,27,29,30,31,32,33,34,36]'
WHERE `role_id`=4;

-- 当前初始化数据中 songjia/宋佳 是人事总监。生产库可按实际账号调整此 WHERE 条件。
UPDATE `aoa_user` SET `role_id`=4 WHERE `user_name`='songjia' AND `position_id`=10;
