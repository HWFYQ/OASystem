-- ============================================================
-- 线索跟进记录 + 线索/投标双向关联修复
-- 背景：rdm_project_lead.follow_note 是单字段，每次跟进覆盖上一次，
--       线索页看不到任何历史；且种子数据只写了 bid.lead_id，
--       没回写 lead.bid_id，导致「已转投标」的线索查不到对应投标编号。
-- 执行：mysql -uroot -p oasys < 20261030_lead_follow.sql
-- ============================================================

CREATE TABLE IF NOT EXISTS `rdm_lead_follow` (
  `follow_id`    bigint       NOT NULL AUTO_INCREMENT COMMENT '主键',
  `lead_id`      bigint       NOT NULL COMMENT '线索ID',
  `action`       varchar(20)  NOT NULL DEFAULT 'NOTE' COMMENT 'NOTE 跟进 / STATUS 状态变更 / CONVERT 转投标',
  `content`      varchar(1000) DEFAULT NULL COMMENT '跟进内容',
  `status_from`  varchar(20)  DEFAULT NULL COMMENT '变更前状态',
  `status_to`    varchar(20)  DEFAULT NULL COMMENT '变更后状态',
  `create_by`    bigint       DEFAULT NULL COMMENT '记录人',
  `create_time`  datetime     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`follow_id`),
  KEY `idx_lf_lead` (`lead_id`, `create_time`),
  CONSTRAINT `fk_lf_lead` FOREIGN KEY (`lead_id`) REFERENCES `rdm_project_lead` (`lead_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='线索跟进记录';

-- 双向关联：以投标侧的 lead_id 为准回写线索侧
UPDATE `rdm_project_lead` l
  JOIN `rdm_project_bid` b ON b.`lead_id` = l.`lead_id`
SET l.`bid_id` = b.`bid_id`
WHERE l.`bid_id` IS NULL;

-- 演示用跟进记录（仅在表为空时写入，重复执行不会叠加）
INSERT INTO `rdm_lead_follow` (`lead_id`, `action`, `content`, `status_from`, `status_to`, `create_by`, `create_time`)
SELECT * FROM (
  SELECT 1 AS lead_id, 'NOTE' AS action, '客户公开招标，已提交资质与技术方案' AS content, NULL AS status_from, NULL AS status_to, 80 AS create_by, '2026-10-22 09:20:00' AS create_time
  UNION ALL SELECT 1, 'NOTE',    '与客户技术负责人对接，确认一期验收标准与交付节点', NULL, NULL, 80, '2026-10-24 14:05:00'
  UNION ALL SELECT 1, 'CONVERT', '转入投标台账，投标报价 288 万，保证金 2 万', 'FOLLOWING', 'CONVERTED', 80, '2026-10-26 10:30:00'
  UNION ALL SELECT 2, 'NOTE',    '老客户推荐，需求已现场调研，客户希望三个月内上线', NULL, NULL, 80, '2026-10-22 10:10:00'
  UNION ALL SELECT 2, 'CONVERT', '转入投标台账，投标报价 170 万', 'FOLLOWING', 'CONVERTED', 80, '2026-10-25 16:40:00'
  UNION ALL SELECT 3, 'NOTE',    '政企单位公开招标，技术标要求高，需准备等保三级材料', NULL, NULL, 80, '2026-10-23 11:15:00'
  UNION ALL SELECT 3, 'NOTE',    '完成技术方案初稿，等待产品部补充中台能力清单', NULL, NULL, 80, '2026-10-25 09:05:00'
  UNION ALL SELECT 3, 'CONVERT', '转入投标台账，投标报价 210 万', 'FOLLOWING', 'CONVERTED', 80, '2026-10-27 15:20:00'
  UNION ALL SELECT 4, 'NOTE',    '一期合作良好，二期需求沟通中，客户关注数据迁移方案', NULL, NULL, 80, '2026-10-24 13:30:00'
  UNION ALL SELECT 4, 'NOTE',    '客户内部预算待批，预计下月启动招标流程', NULL, NULL, 80, '2026-10-28 10:45:00'
) t
WHERE NOT EXISTS (SELECT 1 FROM `rdm_lead_follow` LIMIT 1);

-- 校验
SELECT l.lead_code, l.status, l.bid_id, b.bid_code, b.result,
       (SELECT COUNT(*) FROM rdm_lead_follow f WHERE f.lead_id = l.lead_id) AS follow_cnt
FROM rdm_project_lead l
LEFT JOIN rdm_project_bid b ON b.bid_id = l.bid_id
ORDER BY l.lead_id;
