-- 考勤定位"未校验"核验流程（MySQL 8.x，可重复执行）
-- 规则：员工打卡时定位未校验（无定位/精度不足）自动生成核验单；
--       人事专员负责核验，系统管理员仅可查看；核验未通过的打卡计缺卡并通知本人走补卡。

-- 1. 核验单表：一次打卡一条（上班/下班分开判定）
CREATE TABLE IF NOT EXISTS `aoa_attendance_verify` (
  `verify_id`       bigint      NOT NULL AUTO_INCREMENT COMMENT '主键',
  `attends_id`      bigint      NOT NULL COMMENT '打卡记录ID',
  `user_id`         bigint      NOT NULL COMMENT '被核验员工',
  `attend_date`     date        NOT NULL COMMENT '考勤日期',
  `punch_type`      varchar(8)  NOT NULL COMMENT '打卡类型：AM=上班 PM=下班',
  `punch_time`      varchar(32) DEFAULT NULL COMMENT '原始打卡时间（沿用 am_time/pm_time 的 yyyy-MM-dd HH:mm:ss，判缺卡后保留证据）',
  `reason`          varchar(200) DEFAULT NULL COMMENT '未校验原因',
  `distance_meters` int         DEFAULT NULL COMMENT '距公司中心距离(米)',
  `accuracy`        int         DEFAULT NULL COMMENT '定位精度(米)',
  `status`          varchar(16) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING=待核验 PASSED=核验通过 REJECTED=核验未通过',
  `hr_user_id`      bigint      DEFAULT NULL COMMENT '核验人（人事专员）',
  `hr_user_name`    varchar(64) DEFAULT NULL COMMENT '核验人姓名',
  `hr_time`         datetime    DEFAULT NULL COMMENT '核验时间',
  `hr_opinion`      varchar(500) DEFAULT NULL COMMENT '核验意见',
  `handled_at`      datetime    DEFAULT NULL COMMENT '处理完成时间',
  `create_time`     datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `update_time`     datetime    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`verify_id`),
  UNIQUE KEY `uk_attends_punch` (`attends_id`, `punch_type`),
  KEY `idx_status` (`status`),
  KEY `idx_user_date` (`user_id`, `attend_date`),
  KEY `idx_create_time` (`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='考勤定位未校验核验单';

-- 兼容早期已建的表：punch_time 原为 varchar(8)，存不下 yyyy-MM-dd HH:mm:ss（可重复执行）
ALTER TABLE `aoa_attendance_verify`
  MODIFY COLUMN `punch_time` varchar(32) DEFAULT NULL COMMENT '原始打卡时间（沿用 am_time/pm_time 的 yyyy-MM-dd HH:mm:ss，判缺卡后保留证据）';

-- 2. 权限点：查看与核验分开
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
  ('attendance:verify:read','查看定位核验单','attendance','查看打卡定位未校验的核验单及核验结果'),
  ('attendance:verify:handle','核验定位未校验打卡','attendance','人事专员对未校验打卡作出通过/不通过判定')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`), `description`=VALUES(`description`);

-- 3. 人事专员：可看可核验
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code = 'HR_SPECIALIST' AND p.permission_code IN ('attendance:verify:read','attendance:verify:handle');

-- 4. 系统管理员：只能看，不做业务操作
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN') AND p.permission_code = 'attendance:verify:read';

-- 5. 菜单：定位核验（挂在考勤日程 parent_id=3 下）
SET @verify_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu`);

INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @verify_menu_id,'定位核验','Stamp','attendance/verify',3,6,2,'C','true','attendance:verify:read'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='attendance/verify');

SET @verify_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='attendance/verify' LIMIT 1);

-- 6. 人事专员与系统管理员都能看到这个菜单（管理员打开后按钮按权限隐藏）
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @verify_menu_id)
WHERE r.role_code IN ('HR_SPECIALIST','SYS_ADMIN','SYSTEM_ADMIN')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@verify_menu_id AS JSON), '$');
