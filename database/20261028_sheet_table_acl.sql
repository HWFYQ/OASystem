-- =============================================================
-- 智能表格 P4：表级权限（owner / 可见性 / 授权）
-- 2026-10-28
-- =============================================================
-- 背景：
--   P4 的自建表此前只要拥有 sheet:view:read 就能看到所有表的所有数据，
--   而 sheet:view:read 是个很宽的权限（研发三个角色都有）。也就是说
--   谁都能翻到别人的「薪资核定」「人员谈话记录」这类表——这是设计缺口。
--
-- 口径（后端 SheetAccessService 是唯一判定点，前端只渲染 level）：
--   visibility = ORG      组织内可见：有 sheet:view:read 即可读（默认值，保持既有 MAPPED 表行为不变）
--   visibility = PRIVATE  私有：只有 owner_id 本人 + 全局表管理员可读
--   visibility = ACL      按授权：sheet_table_acl 里命中 USER 或 ROLE 才能读
--   owner_id 本人对自建表恒有 MANAGE（改名/改可见性/授权/删除），不需要额外授权
--   全局表管理员 = 拥有 sheet:table:manage 权限码的角色
--
-- 注意：这里只做表级隔离，不做到行级。
--       行级（我的记录/同部门记录）需要业务语义，自建表没有统一口径，暂不做。
-- =============================================================

/* ---------- ① sheet_table：owner + 可见性 ---------- */
SET @exists = (SELECT COUNT(*) FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'sheet_table' AND column_name = 'owner_id');
SET @ddl = IF(@exists = 0,
    'ALTER TABLE `sheet_table` ADD COLUMN `owner_id` BIGINT NULL COMMENT ''表 owner：自建表为建表人，对其恒有管理权'' AFTER `create_by`',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @exists = (SELECT COUNT(*) FROM information_schema.columns
               WHERE table_schema = DATABASE() AND table_name = 'sheet_table' AND column_name = 'visibility');
SET @ddl = IF(@exists = 0,
    'ALTER TABLE `sheet_table` ADD COLUMN `visibility` VARCHAR(16) NOT NULL DEFAULT ''ORG'' COMMENT ''ORG 组织内可见 / PRIVATE 仅 owner / ACL 按授权'' AFTER `owner_id`',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 历史表：owner 回填建表人（没有 create_by 的保持 NULL，由管理员兜底）；
-- visibility 保持默认 ORG，绝不因为加了这一列就让现有表突然看不见
UPDATE sheet_table SET owner_id = create_by WHERE owner_id IS NULL AND create_by IS NOT NULL;

SET @exists = (SELECT COUNT(*) FROM information_schema.statistics
               WHERE table_schema = DATABASE() AND table_name = 'sheet_table' AND index_name = 'idx_visibility');
SET @ddl = IF(@exists = 0,
    'ALTER TABLE `sheet_table` ADD INDEX `idx_visibility` (`visibility`)',
    'DO 0');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

/* ---------- ② 表级授权表 ---------- */
CREATE TABLE IF NOT EXISTS `sheet_table_acl` (
  `acl_id`       BIGINT      NOT NULL AUTO_INCREMENT,
  `table_id`     BIGINT      NOT NULL COMMENT 'sheet_table.table_id',
  `subject_type` VARCHAR(8)  NOT NULL COMMENT 'USER 具体人 / ROLE 角色',
  `subject_id`   BIGINT      NOT NULL COMMENT 'aoa_user.user_id 或 aoa_role_.role_id',
  `can_read`     TINYINT     NOT NULL DEFAULT 1 COMMENT '1 可读',
  `can_write`    TINYINT     NOT NULL DEFAULT 0 COMMENT '1 可写（含表单提交与单元格编辑）',
  `create_by`    BIGINT      NULL,
  `create_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`acl_id`),
  UNIQUE KEY `uk_acl` (`table_id`, `subject_type`, `subject_id`),
  KEY `idx_subject` (`subject_type`, `subject_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '自建表表级授权：谁（人/角色）能读能写';

/* ---------- ③ 权限码：全局表管理员 ---------- */
-- 建表仍走 sheet:view:manage（研发三个角色已有），
-- 但"管别人的表"要额外一码：改可见性、授权、删除、看所有私有表
INSERT INTO aoa_permission(permission_code, permission_name, module, description)
SELECT 'sheet:table:manage', '管理自建表', 'sheet', '建表/改名/删除/改可见性/表级授权，并可查看所有私有表'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'sheet:table:manage');

-- 授予研发中心总监（14）；研发项目经理/产品需求主管只管自己建的表
INSERT INTO aoa_role_permission(role_id, permission_id)
SELECT 14, p.permission_id FROM aoa_permission p
WHERE p.permission_code = 'sheet:table:manage'
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = 14 AND rp.permission_id = p.permission_id);

/* ---------- ④ 验证 ---------- */
SELECT column_name, column_type, is_nullable, column_default, column_comment
FROM information_schema.columns
WHERE table_schema = DATABASE() AND table_name = 'sheet_table'
  AND column_name IN ('owner_id', 'visibility');

SELECT table_code, source_type, status, owner_id, visibility FROM sheet_table ORDER BY table_id;

SELECT COUNT(*) AS acl_table_ready FROM information_schema.tables
WHERE table_schema = DATABASE() AND table_name = 'sheet_table_acl';

SELECT p.permission_code, p.permission_name,
       (SELECT COUNT(*) FROM aoa_role_permission rp WHERE rp.permission_id = p.permission_id) AS role_cnt
FROM aoa_permission p WHERE p.permission_code = 'sheet:table:manage';
