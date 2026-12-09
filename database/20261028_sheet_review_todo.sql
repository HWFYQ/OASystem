-- =============================================================
-- 计划体检 AI 建议 → 研发待办（幂等映射 + 权限）
-- 2026-10-28
-- =============================================================

-- ------------------------------------------------ 1) 转换映射表
-- 唯一键 (report_id, item_type, item_index) 就是幂等键：
-- 同一条 AI 建议无论点多少次"转待办"，都只会生成一个 aoa_task。
CREATE TABLE IF NOT EXISTS `sheet_review_todo` (
  `todo_id`     BIGINT       NOT NULL AUTO_INCREMENT,
  `report_id`   BIGINT       NOT NULL COMMENT '来源体检报告 report_id',
  `item_type`   VARCHAR(16)  NOT NULL COMMENT 'ACTION=建议动作 RISK=隐藏风险',
  `item_index`  INT          NOT NULL COMMENT '在该类型数组中的下标',
  `task_id`     BIGINT       NOT NULL COMMENT '生成的研发待办 aoa_task.task_id',
  `title`       VARCHAR(255) NOT NULL COMMENT '冗余标题，便于反查',
  `assignee_id` BIGINT       DEFAULT NULL COMMENT '负责人',
  `due_date`    DATE         DEFAULT NULL COMMENT '到期日',
  `create_by`   BIGINT       DEFAULT NULL,
  `create_time` DATETIME     DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`todo_id`),
  UNIQUE KEY `uk_review_item` (`report_id`, `item_type`, `item_index`),
  KEY `idx_todo_task` (`task_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='体检建议转待办的映射（幂等键 + 反查）';

-- ------------------------------------------------ 2) 权限：把体检建议转待办
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`)
VALUES ('sheet:review:todo', '体检建议转待办', 'sheet', '把计划体检的 AI 建议/风险一键转成研发待办')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`),
                        `description`=VALUES(`description`);

-- ------------------------------------------------ 3) 挂角色（与既有写类权限同一集合）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.`role_id` IN (14, 15, 16)
  AND p.`permission_code` = 'sheet:review:todo';

INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.`role_code` IN ('SYS_ADMIN', 'ADMIN_SPECIALIST')
  AND p.`permission_code` = 'sheet:review:todo';
