-- 会议室信息管理（MySQL 8.x，可重复执行）
-- 行政专员负责维护会议室档案；普通员工可查看并前往会议室预定流程。

CREATE TABLE IF NOT EXISTS `aoa_meeting_room` (
  `meeting_room_id` BIGINT NOT NULL AUTO_INCREMENT,
  `room_name`       VARCHAR(120) NOT NULL COMMENT '会议室名称',
  `room_code`       VARCHAR(60)  NOT NULL COMMENT '会议室编码',
  `capacity`        INT          NOT NULL DEFAULT 0 COMMENT '坐席数',
  `room_type`       VARCHAR(40)  NOT NULL DEFAULT 'MEETING' COMMENT '会议室类型',
  `location`        VARCHAR(160) DEFAULT NULL COMMENT '会议室位置',
  `manager_name`    VARCHAR(80)  DEFAULT NULL COMMENT '负责人姓名',
  `contact_phone`   VARCHAR(40)  DEFAULT NULL COMMENT '联系方式',
  `available_status` VARCHAR(20) NOT NULL DEFAULT 'NORMAL' COMMENT '可用状态：NORMAL/MAINTENANCE',
  `devices`         VARCHAR(500) DEFAULT NULL COMMENT '会议设备，逗号分隔',
  `allow_booking`  TINYINT      NOT NULL DEFAULT 1 COMMENT '是否允许预定：1=是，0=否',
  `need_approval`  TINYINT      NOT NULL DEFAULT 0 COMMENT '是否需要审批：1=是，0=否',
  `image_url`      VARCHAR(500) DEFAULT NULL COMMENT '会议室图片',
  `remark`         VARCHAR(500) DEFAULT NULL,
  `is_deleted`     TINYINT      NOT NULL DEFAULT 0,
  `create_by`      BIGINT       DEFAULT NULL,
  `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_by`      BIGINT       DEFAULT NULL,
  `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`meeting_room_id`),
  UNIQUE KEY `uk_meeting_room_code` (`room_code`),
  KEY `idx_meeting_room_status` (`available_status`, `allow_booking`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会议室信息';

-- 默认会议室数据
INSERT INTO `aoa_meeting_room`
  (`room_name`,`room_code`,`capacity`,`room_type`,`location`,`manager_name`,`contact_phone`,
   `available_status`,`devices`,`allow_booking`,`need_approval`,`image_url`,`remark`)
SELECT v.room_name, v.room_code, v.capacity, v.room_type, v.location, v.manager_name, v.contact_phone,
       v.available_status, v.devices, v.allow_booking, v.need_approval, v.image_url, v.remark
FROM (
  SELECT '研究所1702-会议室' AS room_name,'MR-0001' AS room_code,8 AS capacity,'培训室' AS room_type,'研究生1702' AS location,'OA审核专用...' AS manager_name,'18818260277' AS contact_phone,'MAINTENANCE' AS available_status,'遥控器,投影仪' AS devices,1 AS allow_booking,0 AS need_approval,NULL AS image_url,NULL AS remark
  UNION ALL SELECT '集团办公楼302-会议室','MR-0002',12,'多功能厅','集团办公楼302','芋道源码','18818260277','NORMAL','电视',1,0,NULL,NULL
  UNION ALL SELECT '集团办公楼-大会议','MR-0003',30,'多功能厅','集团办公楼-301','芋道源码','18818260277','NORMAL','电视,电脑,遥控器,投影',1,1,NULL,NULL
  UNION ALL SELECT '集团办公楼101-会议室','MR-0004',8,'内部会议室','集团办公楼101室','芋道源码','18818260277','NORMAL','电视,遥控器,电脑,投影',1,1,NULL,NULL
) v
WHERE NOT EXISTS (SELECT 1 FROM `aoa_meeting_room` WHERE `room_code` = v.room_code)
  AND NOT EXISTS (SELECT 1 FROM `aoa_meeting_room` WHERE `room_name` = v.room_name);

-- 会议室权限点
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
  ('meeting:room:read','查看会议室','meeting','查询会议室列表'),
  ('meeting:room:create','新增会议室','meeting','创建会议室档案'),
  ('meeting:room:update','编辑会议室','meeting','编辑会议室档案'),
  ('meeting:room:delete','删除会议室','meeting','删除会议室档案'),
  ('meeting:room:export','导出会议室','meeting','导出会议室清单')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`), `description`=VALUES(`description`);

-- 行政专员拥有全部会议室管理权限
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code = 'ADMIN_SPECIALIST' AND p.permission_code LIKE 'meeting:room:%';

-- 普通员工及其他业务角色仅可查看会议室（用于发起预定流程）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('EMPLOYEE','DEPT_MANAGER','COMPANY_LEADER','HR_SPECIALIST','FINANCE') AND p.permission_code = 'meeting:room:read';

-- 系统管理员默认也能查看（治理角色不进入业务流程，但便于测试）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN') AND p.permission_code = 'meeting:room:read';

-- 系统菜单：会议室信息列表
SET @meeting_room_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu` m);
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @meeting_room_menu_id,'会议室信息','OfficeBuilding','system/meeting-rooms',2,11,2,'MENU','true','meeting:room:read'
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='system/meeting-rooms');

SET @meeting_room_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='system/meeting-rooms' LIMIT 1);

-- 给所有业务角色追加会议室菜单（保证大家都能在侧边栏看到入口）
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @meeting_room_menu_id)
WHERE r.role_code IN ('EMPLOYEE','DEPT_MANAGER','COMPANY_LEADER','HR_SPECIALIST','FINANCE','ADMIN_SPECIALIST')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@meeting_room_menu_id AS JSON), '$');

-- 系统管理员也能看到菜单（便于测试）
UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @meeting_room_menu_id)
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@meeting_room_menu_id AS JSON), '$');
