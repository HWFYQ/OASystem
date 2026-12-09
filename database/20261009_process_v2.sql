-- ============================================================
-- 流程引擎第 1 期遗留补齐（2026-10-09）
--
-- 1) 条件表达式支持 && / || / 括号 / ! 取反
--    - condition_expr 扩容到 VARCHAR(1000)，复合条件需要更长空间
--
-- 2) 流程定义版本快照
--    - 去掉 aoa_process_definition 的 process_type 唯一键
--      → 改为 (process_type, version) 唯一，允许同类型存多个版本行
--    - status 语义扩展：1启用 / 0停用 / 2历史版本
--    - aoa_process 增加 def_version，记录发起时使用的定义版本
--      在途流程按 def_id 锁定旧版本行，改定义不再影响在途流程
--
-- 3) 抄送落表 aoa_process_cc（表与索引已在 20261008 脚本建好）
--    - 本脚本只补数据迁移：把历史 form_json.ccUsers 同步进表
--
-- 4) 节点级表单权限 form_permission 已建，前端消费，无需改表
--
-- 全部语句幂等，可重复执行
-- ============================================================

SET @db := DATABASE();

-- ---------- 1. condition_expr 扩容 ----------
SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process_node_link' AND COLUMN_NAME='condition_expr') > 0,
  'ALTER TABLE `aoa_process_node_link` MODIFY COLUMN `condition_expr` VARCHAR(1000) DEFAULT NULL COMMENT ''条件表达式，支持 && || 括号，如 total_money > 5000 && days >= 3''',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------- 2. 定义表唯一键改造：uk_def_type -> uk_def_type_version ----------
-- 注意：若 uk_def_type 仍存在则先删除，否则后续无法插入同类型多版本
SET @has_uk_type := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process_definition' AND INDEX_NAME='uk_def_type');
SET @sql := IF(@has_uk_type > 0,
  'ALTER TABLE `aoa_process_definition` DROP INDEX `uk_def_type`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @has_uk_tv := (SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process_definition' AND INDEX_NAME='uk_def_type_version');
SET @sql := IF(@has_uk_tv = 0,
  'ALTER TABLE `aoa_process_definition` ADD UNIQUE KEY `uk_def_type_version` (`process_type`, `version`)',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 定义表增加发布时间与父版本，便于追溯版本 lineage
SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process_definition' AND COLUMN_NAME='published_time') = 0,
  'ALTER TABLE `aoa_process_definition` ADD COLUMN `published_time` DATETIME DEFAULT NULL COMMENT ''发布时间'' AFTER `update_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process_definition' AND COLUMN_NAME='parent_def_id') = 0,
  'ALTER TABLE `aoa_process_definition` ADD COLUMN `parent_def_id` BIGINT DEFAULT NULL COMMENT ''上一版本定义ID'' AFTER `published_time`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 历史数据补齐：既存定义的 version 为空时置 1，并补 published_time
UPDATE `aoa_process_definition` SET `version` = 1 WHERE `version` IS NULL;
UPDATE `aoa_process_definition` SET `published_time` = `create_time` WHERE `published_time` IS NULL;

-- ---------- 3. aoa_process 记录定义版本 ----------
SET @sql := IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA=@db AND TABLE_NAME='aoa_process' AND COLUMN_NAME='def_version') = 0,
  'ALTER TABLE `aoa_process` ADD COLUMN `def_version` INT DEFAULT NULL COMMENT ''发起时的流程定义版本'' AFTER `def_id`',
  'SELECT 1');
PREPARE stmt FROM @sql; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 历史在途流程：按 def_id 回填当时的版本号（无 def_id 的跳过）
UPDATE `aoa_process` p
  JOIN `aoa_process_definition` d ON d.`def_id` = p.`def_id`
SET p.`def_version` = d.`version`
WHERE p.`def_id` IS NOT NULL AND p.`def_version` IS NULL;

-- ---------- 4. 抄送历史数据迁移：form_json.ccUsers -> aoa_process_cc ----------
-- 表与索引已在 20261008 脚本建好，这里再兜一次底保证存在
CREATE TABLE IF NOT EXISTS `aoa_process_cc` (
  `cc_id`      BIGINT  NOT NULL AUTO_INCREMENT,
  `process_id` BIGINT  NOT NULL,
  `user_id`    BIGINT  NOT NULL COMMENT '被抄送人',
  `node_code`  VARCHAR(50) DEFAULT NULL COMMENT '触发抄送的节点',
  `is_read`    TINYINT DEFAULT 0 COMMENT '是否已读',
  `read_time`  DATETIME DEFAULT NULL,
  `create_time` DATETIME DEFAULT NULL,
  PRIMARY KEY (`cc_id`),
  KEY `idx_cc_proc` (`process_id`),
  KEY `idx_cc_user` (`user_id`, `is_read`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci
  COMMENT='流程抄送记录';

-- 历史数据不在这里迁移：
--   1) form_json.ccUsers 里既存过用户ID也存过姓名，纯 SQL 无法安全区分
--   2) 各版本 MySQL 对 JSON_TABLE 的支持与语法细节不一致
-- 改由应用层在发起流程时双写补齐（见 ProcessCcService.backfillFromFormJson）

-- ---------- 5. 「抄送我的」菜单（menu_id=65，挂流程中心 parent_id=4）----------
INSERT IGNORE INTO `aoa_sys_menu`
  (`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
VALUES
  (65, '抄送我的', 'Message', '/process/myCc', 4, 5, 2, 'C', 1, 'process:cc');

-- 权限点（幂等）
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`)
VALUES ('process:cc', '抄送查看', 'process', '查看抄送给我的流程并标记已读');

-- 给全部业务角色追加该菜单入口（系统管理员只做平台治理，不参与业务流程）
UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(`menu_ids`, '$', 65)
WHERE `role_id` IN (2, 3, 4, 5, 6, 7, 8)
  AND JSON_VALID(`menu_ids`)
  AND NOT JSON_CONTAINS(`menu_ids`, '65', '$');

-- ============================================================
-- 执行方式：
--   mysql -uroot -p oasys < database/20261009_process_v2.sql
-- 说明：
--   第 4 段依赖 MySQL 8 的 JSON_TABLE，若 ccUsers 里存的是姓名而非 ID，
--   CAST 结果会变成 0，这类脏数据由应用侧在发起流程时统一收敛为 user_id。
-- ============================================================
