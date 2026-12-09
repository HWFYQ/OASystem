-- 第 4 期 · 会议助手 + 自动化规则（MySQL 8.x，可重复执行）
-- 会议助手：补齐权限点与侧边栏菜单（后端 aoa_meeting 表与 MeetingService 已就绪）
-- 自动化规则：可视化 IFTTT「当 X 满足时执行 Y」，把催办阈值等硬编码参数提到界面

-- ============ 1. 权限点 ============
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
  ('meeting:assistant','会议助手','meeting','会议预定、冲突检测与 AI 会议纪要'),
  ('automation:rule:read','查看自动化规则','automation','查看规则配置与执行日志'),
  ('automation:rule:create','新增自动化规则','automation','创建自动化规则'),
  ('automation:rule:update','编辑自动化规则','automation','编辑规则参数与启停'),
  ('automation:rule:delete','删除自动化规则','automation','删除自动化规则'),
  ('automation:rule:run','执行自动化规则','automation','立即执行一次规则')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`), `description`=VALUES(`description`);

-- 会议助手：全员可用（预定自己的会议、查看冲突、生成纪要）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('EMPLOYEE','DEPT_MANAGER','COMPANY_LEADER','HR_SPECIALIST','FINANCE','ADMIN_SPECIALIST','SYS_ADMIN','SYSTEM_ADMIN')
  AND p.permission_code = 'meeting:assistant';

-- 自动化规则：仅管理员与行政专员可配置
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN','ADMIN_SPECIALIST')
  AND p.permission_code LIKE 'automation:rule:%';

-- ============ 2. 自动化规则表 ============
CREATE TABLE IF NOT EXISTS `aoa_automation_rule` (
  `rule_id`        BIGINT NOT NULL AUTO_INCREMENT,
  `rule_name`      VARCHAR(120) NOT NULL COMMENT '规则名称',
  `trigger_type`   VARCHAR(40)  NOT NULL COMMENT '触发类型：PROCESS_OVERDUE/ATTENDANCE_ANOMALY/MEETING_UPCOMING/SUPPLY_LOW_STOCK',
  `trigger_config` JSON         DEFAULT NULL COMMENT '触发参数，如 {"hours":24,"cooldownHours":24,"limit":50}',
  `action_type`    VARCHAR(40)  NOT NULL COMMENT '动作类型：URGE/NOTIFY/WARN/LOG',
  `action_config`  JSON         DEFAULT NULL COMMENT '动作参数，如 {"notify":true,"title":"..."}',
  `enabled`        TINYINT      NOT NULL DEFAULT 0 COMMENT '是否启用：1=启用，0=停用',
  `remark`         VARCHAR(500) DEFAULT NULL COMMENT '规则说明',
  `last_run_time`  DATETIME     DEFAULT NULL COMMENT '最近执行时间',
  `last_run_result` VARCHAR(500) DEFAULT NULL COMMENT '最近执行结果摘要',
  `run_count`      INT          NOT NULL DEFAULT 0 COMMENT '累计执行次数',
  `hit_count`      INT          NOT NULL DEFAULT 0 COMMENT '累计命中次数',
  `is_deleted`     TINYINT      NOT NULL DEFAULT 0,
  `create_by`      BIGINT       DEFAULT NULL,
  `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`rule_id`),
  KEY `idx_rule_enabled` (`enabled`,`is_deleted`),
  KEY `idx_rule_trigger` (`trigger_type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='自动化规则（可视化 IFTTT）';

-- 规则执行日志：target_key 用于同一对象去重（冷却期内不重复打扰）
CREATE TABLE IF NOT EXISTS `aoa_automation_rule_log` (
  `log_id`      BIGINT NOT NULL AUTO_INCREMENT,
  `rule_id`     BIGINT NOT NULL,
  `target_key`  VARCHAR(120) DEFAULT NULL COMMENT '命中对象去重键，如 process:12:task:5',
  `target_desc` VARCHAR(255) DEFAULT NULL COMMENT '命中对象描述',
  `action_type` VARCHAR(40)  DEFAULT NULL,
  `status`      VARCHAR(20)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/SKIP/FAIL',
  `message`     VARCHAR(500) DEFAULT NULL,
  `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`log_id`),
  UNIQUE KEY `uk_rule_target` (`rule_id`,`target_key`),
  KEY `idx_rule_log_time` (`rule_id`,`create_time`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='自动化规则执行日志';

-- ============ 3. 默认规则（三条示例，只有流程催办默认停用，避免一启用就群发） ============
INSERT INTO `aoa_automation_rule`
  (`rule_name`,`trigger_type`,`trigger_config`,`action_type`,`action_config`,`enabled`,`remark`,`create_by`)
SELECT v.rule_name, v.trigger_type, v.trigger_config, v.action_type, v.action_config, v.enabled, v.remark, 1
FROM (
  SELECT '流程超时自动催办' AS rule_name, 'PROCESS_OVERDUE' AS trigger_type,
         '{"hours":24,"cooldownHours":24,"limit":50}' AS trigger_config,
         'URGE' AS action_type, '{"notify":true}' AS action_config,
         0 AS enabled, '审批任务等待超过阈值小时仍未处理时，自动写入催办记录并站内信提醒审批人（替代 application.yml 中硬编码的阈值）' AS remark
  UNION ALL SELECT '办公用品库存预警', 'SUPPLY_LOW_STOCK',
         '{"threshold":0,"limit":20}', 'NOTIFY', '{"notify":true,"title":"办公用品库存不足提醒"}',
         0, '库存低于安全库存时提醒行政专员补货'
  UNION ALL SELECT '会议开始前提醒', 'MEETING_UPCOMING',
         '{"minutesBefore":15,"limit":50}', 'NOTIFY', '{"notify":true,"title":"会议即将开始"}',
         0, '会议开始前 N 分钟提醒主持人与参会人'
) v
WHERE NOT EXISTS (SELECT 1 FROM `aoa_automation_rule` r WHERE r.rule_name = v.rule_name);

-- ============ 4. 系统菜单 ============
-- 4.1 会议助手
SET @next_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu`);
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @next_menu_id,'会议助手','Calendar','system/meetings',2,91,2,'MENU','true','meeting:assistant'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='system/meetings');

-- 4.2 自动化规则
SET @next_menu_id = (SELECT COALESCE(MAX(menu_id),0)+1 FROM `aoa_sys_menu`);
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT @next_menu_id,'自动化规则','MagicStick','system/automation-rules',2,92,2,'MENU','true','automation:rule:read'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_sys_menu` WHERE `menu_url`='system/automation-rules');

-- 4.3 菜单挂到角色（会议助手给业务角色；自动化规则只给管理员/行政）
SET @meeting_menu_id = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='system/meetings' LIMIT 1);
SET @rule_menu_id    = (SELECT menu_id FROM `aoa_sys_menu` WHERE `menu_url`='system/automation-rules' LIMIT 1);

UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @meeting_menu_id)
WHERE r.role_code IN ('EMPLOYEE','DEPT_MANAGER','COMPANY_LEADER','HR_SPECIALIST','FINANCE','ADMIN_SPECIALIST','SYS_ADMIN','SYSTEM_ADMIN')
  AND @meeting_menu_id IS NOT NULL
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@meeting_menu_id AS JSON), '$');

UPDATE `aoa_role_` r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids,JSON_ARRAY()), '$', @rule_menu_id)
WHERE r.role_code IN ('SYS_ADMIN','SYSTEM_ADMIN','ADMIN_SPECIALIST')
  AND @rule_menu_id IS NOT NULL
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids,JSON_ARRAY()), CAST(@rule_menu_id AS JSON), '$');
