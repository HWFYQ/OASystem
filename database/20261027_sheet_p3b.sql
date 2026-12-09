-- ============================================================================
-- 智能表格 P3b：AI 插件（AI 字段执行器 + 自然语言生成公式 + 额度/缓存/降级）
-- 口径：
--   1) AI 生成的内容是「表格层的派生数据」，落在 sheet_ai_value，
--      绝不写进业务表 —— 业务表只能由 Adapter 写（铁律不变）；
--   2) 额度用完一律降级：AI 字段停用、公式生成关闭、体检回落规则版，
--      降级不报错、不阻断业务，只给管理员留待办；
--   3) 缓存按「输入内容哈希」命中：引用的字段没变就不重复花钱；
--   4) 模型配置复用 oa-cloud-ai 的 ai.* （ai.enable / ai.apiKey / ai.model），
--      这里只加表格自己需要的额度与开关。
-- 幂等：可重复执行
-- ============================================================================

-- ------------------------------------------------ 1) AI 字段值（派生数据）
CREATE TABLE IF NOT EXISTS sheet_ai_value (
  value_id    BIGINT NOT NULL AUTO_INCREMENT,
  table_code  VARCHAR(40) NOT NULL,
  record_id   BIGINT NOT NULL COMMENT '业务表主键值（sheet_table.config.pk）',
  field_key   VARCHAR(64) NOT NULL,
  value       TEXT NULL,
  input_hash  CHAR(64) NULL COMMENT '输入内容哈希：引用字段没变就不重算',
  cache_key   CHAR(64) NULL,
  model       VARCHAR(60) NULL,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (value_id),
  UNIQUE KEY uk_ai_value (table_code, record_id, field_key),
  KEY idx_ai_value_lookup (table_code, field_key, record_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 字段生成值（表格层派生，不进业务表）';

-- ------------------------------------------------ 2) AI 结果缓存（内容哈希）
CREATE TABLE IF NOT EXISTS sheet_ai_cache (
  cache_key     CHAR(64) NOT NULL,
  table_code    VARCHAR(40) NOT NULL,
  field_key     VARCHAR(64) NOT NULL,
  result        TEXT NOT NULL,
  model         VARCHAR(60) NULL,
  hit_count     INT NOT NULL DEFAULT 0,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  last_hit_time DATETIME NULL,
  PRIMARY KEY (cache_key),
  KEY idx_ai_cache_field (table_code, field_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 调用缓存（输入哈希 → 结果）';

-- ------------------------------------------------ 3) 月度用量（额度账本）
CREATE TABLE IF NOT EXISTS sheet_ai_usage (
  usage_id   BIGINT NOT NULL AUTO_INCREMENT,
  month      CHAR(7) NOT NULL COMMENT 'YYYY-MM',
  user_id    BIGINT NOT NULL,
  usage_type VARCHAR(20) NOT NULL COMMENT 'FIELD=AI字段 FORMULA=生成公式',
  calls      INT NOT NULL DEFAULT 0 COMMENT '真实模型调用次数（缓存命中不计）',
  cache_hits INT NOT NULL DEFAULT 0,
  chars      INT NOT NULL DEFAULT 0 COMMENT '累计输入+输出字符数，用于估算可读性开销',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (usage_id),
  UNIQUE KEY uk_ai_usage (month, user_id, usage_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='表格 AI 月度用量';

-- ------------------------------------------------ 4) 额度配置
INSERT INTO `aoa_system_setting` (`setting_key`,`setting_value`,`setting_group`,`setting_name`,`remark`)
VALUES
  ('ai.monthlyQuota', '500', 'AI', '表格 AI 月度总调用上限', '所有用户合计；用完自动降级为规则版'),
  ('ai.monthlyQuotaPerUser', '200', 'AI', '表格 AI 单用户月度上限', '防止一个人把团队额度用光'),
  ('ai.cacheEnabled', 'true', 'AI', 'AI 字段结果缓存', '输入内容哈希不变则复用结果，不再调用模型'),
  ('ai.fieldMaxRows', '100', 'AI', 'AI 字段单次执行行数上限', '一次最多跑多少行，防止误操作把额度打光')
ON DUPLICATE KEY UPDATE `setting_name`=VALUES(`setting_name`), `remark`=VALUES(`remark`);

-- ------------------------------------------------ 5) 演示 AI 字段：智能摘要 + 风险分级
-- 注意：source_column 故意留空 —— AI 字段没有物理列，值从 sheet_ai_value 取
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config,
   sort, is_primary, is_writable)
SELECT table_id, 'ai_summary', '智能摘要', '六、AI 辅助', 6, 'AI', NULL,
       JSON_OBJECT(
         'resultType', 'TEXT',
         'prompt', '用一句话（40 字以内）概括这个任务当前的状态与风险，直接给结论，不要客套话，不要重复任务名。',
         'inputFields', JSON_ARRAY('task_name', 'project_name', 'status', 'progress', 'plan_end', 'owner_id'),
         'maxInputChars', 1200),
       47, 0, 0
FROM sheet_table WHERE table_code = 'TASK';

INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config,
   sort, is_primary, is_writable)
SELECT table_id, 'ai_risk', '风险分级', '六、AI 辅助', 6, 'AI', NULL,
       JSON_OBJECT(
         'resultType', 'SELECT',
         'prompt', '判断这个任务的交付风险等级。只输出一个词，不要解释：进度落后或已逾期输出 HIGH，接近计划完成日但进度不足输出 MEDIUM，其余输出 LOW。',
         'inputFields', JSON_ARRAY('task_name', 'status', 'progress', 'plan_start', 'plan_end'),
         'maxInputChars', 1000,
         'options', JSON_ARRAY(
            JSON_OBJECT('value', 'HIGH', 'label', '高风险', 'colorToken', 'danger'),
            JSON_OBJECT('value', 'MEDIUM', 'label', '中风险', 'colorToken', 'warning'),
            JSON_OBJECT('value', 'LOW', 'label', '低风险', 'colorToken', 'success'))),
       48, 0, 0
FROM sheet_table WHERE table_code = 'TASK';

-- 新字段要进视图列白名单（沿用"全字段可见 + 显式隐藏"的重建方式）
UPDATE sheet_view v JOIN sheet_table t ON t.table_id = v.table_id
SET v.config = JSON_SET(v.config, '$.columns',
      (SELECT JSON_ARRAYAGG(JSON_OBJECT('key', x.field_key, 'visible', x.vis))
       FROM (SELECT f.field_key AS field_key,
                    CASE WHEN f.field_key IN ('parent_id', 'project_id') THEN 0 ELSE 1 END AS vis
             FROM sheet_field f WHERE f.table_id = t.table_id AND f.is_deleted = 0
             ORDER BY f.sort) x))
WHERE t.table_code = 'TASK' AND v.view_type = 'GRID';

-- ------------------------------------------------ 6) 权限：使用 AI
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`)
VALUES ('sheet:ai:use', '使用表格 AI', 'sheet', '执行 AI 字段、自然语言生成公式（受月度额度限制）')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`),
                        `description`=VALUES(`description`);

INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.`role_id` IN (14, 15, 16)
  AND p.`permission_code` = 'sheet:ai:use';

INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.`role_code` IN ('SYS_ADMIN', 'ADMIN_SPECIALIST')
  AND p.`permission_code` = 'sheet:ai:use';
