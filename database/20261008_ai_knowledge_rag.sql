-- ============================================================
-- AI 制度知识库（RAG）第 2 期
-- 1) 建知识库文档表 + 分块表
-- 2) 写入 RAG / Embedding 配置项
-- 3) 新增知识库权限点与菜单
-- 说明：建表用 IF NOT EXISTS，权限/菜单/配置用幂等写法，可重复执行
-- ============================================================

-- ============ 1. 知识库文档表 ============
CREATE TABLE IF NOT EXISTS `aoa_ai_knowledge_doc` (
  `doc_id`       BIGINT       NOT NULL AUTO_INCREMENT COMMENT '文档ID',
  `title`        VARCHAR(200) NOT NULL                COMMENT '文档标题',
  `category`     VARCHAR(50)  NOT NULL DEFAULT ''     COMMENT '分类：考勤/报销/请假/人事/通用',
  `content`      MEDIUMTEXT                           COMMENT '原文内容',
  `status`       TINYINT      NOT NULL DEFAULT 1      COMMENT '状态：1已入库 0待索引 2索引失败',
  `indexed`      TINYINT      NOT NULL DEFAULT 0      COMMENT '是否已向量化：1是 0否（走关键词检索）',
  `chunk_count`  INT          NOT NULL DEFAULT 0      COMMENT '分块数量',
  `char_count`   INT          NOT NULL DEFAULT 0      COMMENT '字符数',
  `remark`       VARCHAR(500)          DEFAULT ''     COMMENT '备注（索引失败原因等）',
  `create_by`    BIGINT                               COMMENT '创建人',
  `create_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`doc_id`),
  KEY `idx_category` (`category`),
  KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 知识库文档';

-- ============ 2. 知识库分块表 ============
CREATE TABLE IF NOT EXISTS `aoa_ai_knowledge_chunk` (
  `chunk_id`    BIGINT  NOT NULL AUTO_INCREMENT COMMENT '分块ID',
  `doc_id`      BIGINT  NOT NULL                COMMENT '所属文档',
  `seq`         INT     NOT NULL DEFAULT 0      COMMENT '分块序号',
  `content`     TEXT    NOT NULL                COMMENT '分块内容',
  `char_count`  INT     NOT NULL DEFAULT 0      COMMENT '字符数',
  `embedding`   MEDIUMTEXT                      COMMENT '向量（JSON 数组）；为空表示未向量化',
  `create_time` DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`chunk_id`),
  KEY `idx_doc` (`doc_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI 知识库分块';

-- ============ 3. RAG 配置项 ============
-- DeepSeek 不提供 Embedding 接口，向量化需单独配置 OpenAI 兼容的 embedding 服务。
-- 未配置 embedding 时自动降级为关键词检索，知识库问答仍可用（效果弱于向量检索）。
INSERT INTO `aoa_system_setting`
  (`setting_key`, `setting_value`, `setting_group`, `setting_name`, `remark`, `update_by`)
VALUES
  ('ai.rag.enabled',           'true',  'AI', '启用制度知识库',     '关闭后知识库问答不可用', 1),
  ('ai.rag.topK',              '4',     'AI', '检索返回条数',       '每次问答注入模型的知识片段数量', 1),
  ('ai.rag.chunkSize',         '500',   'AI', '分块大小',           '单个知识片段的字符数上限', 1),
  ('ai.rag.chunkOverlap',      '80',    'AI', '分块重叠',           '相邻片段重叠字符数，避免截断语义', 1),
  ('ai.rag.embeddingBaseUrl',  '',      'AI', 'Embedding 接口地址',  'OpenAI 兼容的 embedding 服务根地址，留空则降级关键词检索', 1),
  ('ai.rag.embeddingApiKey',   '',      'AI', 'Embedding API Key',  '与对话模型可不同；DeepSeek 无 embedding 接口', 1),
  ('ai.rag.embeddingModel',    '',      'AI', 'Embedding 模型',     '如 text-embedding-3-small / embedding-3', 1)
ON DUPLICATE KEY UPDATE
  `setting_group` = VALUES(`setting_group`),
  `setting_name`  = VALUES(`setting_name`),
  `remark`        = VALUES(`remark`);

-- ============ 4. 知识库权限点 ============
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('ai:knowledge:ask',    'AI知识库问答',   'ai', '基于公司制度知识库进行检索问答'),
  ('ai:knowledge:manage', 'AI知识库管理',   'ai', '上传、删除制度文档并重建索引');

-- 知识库问答授权给与 ai:chat 相同的角色（2~8）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` = 'ai:knowledge:ask'
WHERE r.`role_id` IN (SELECT ur.`role_id` FROM `aoa_role_permission` ur
                      JOIN `aoa_permission` up ON up.`permission_id` = ur.`permission_id`
                      WHERE up.`permission_code` = 'ai:chat');

-- 系统管理员（role_id=1）不在 ai:chat 的授权范围内，需单独补问答权限，
-- 否则管理员打开知识库页面会因缺少 ai:knowledge:ask 被拒绝。
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, p.`permission_id` FROM `aoa_permission` p
WHERE p.`permission_code` = 'ai:knowledge:ask';

-- 知识库管理授权给系统管理员（role_id=1）
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 1, p.`permission_id` FROM `aoa_permission` p
WHERE p.`permission_code` = 'ai:knowledge:manage';

-- ============ 5. 知识库菜单 ============
-- menu_id=58，挂在「AI智能助手」(menu_id=37) 下
INSERT IGNORE INTO `aoa_sys_menu`
  (`menu_id`, `menu_name`, `menu_icon`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`)
VALUES
  (58, 'AI知识库', 'Collection', '/ai/knowledge', 37, 2, 2, 'C', 'true', 'ai:knowledge:ask');

-- 授予系统管理员可见（幂等追加）
UPDATE `aoa_role_`
SET `menu_ids` = CONCAT(LEFT(`menu_ids`, LENGTH(`menu_ids`) - 1), ',58]')
WHERE `role_id` = 1
  AND `menu_ids` LIKE '[%]'
  AND `menu_ids` NOT LIKE '%58%';
