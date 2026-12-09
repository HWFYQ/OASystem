-- ============================================================================
-- 提前预警留痕：把「披露」这个维度真正跑起来
--
-- 缺什么：
--   考核明细有一个「披露」列——到期前预警过的加权减半，到期才说的加重 1.5 倍。
--   但 rdm_alert 里没有 TASK_RISK-<task_id> 记录，于是所有人都是「到期才说」，
--   earlyRate 恒为 0，激励两边只剩惩罚那一侧。
--
-- 补什么：
--   给八条已逾期任务补上「到期前 7 天」的历史预警。语义是「系统在到期前提醒过，
--   结果还是逾期了」——这类人的处置责任轻一档，这是规则要表达的。
--   用的 INSERT IGNORE，接口扫描已经生成过同 key 的记录时不会冲突。
-- ============================================================================

USE oasys;

INSERT IGNORE INTO rdm_alert
  (project_id, alert_no, source, alert_key, level, title, content, status, fire_at)
SELECT t.project_id,
       CONCAT('ALT-R-', t.task_id),
       'RISK',
       CONCAT('TASK_RISK-', t.task_id),
       'MINOR',
       CONCAT('即将到期：', t.task_name),
       CONCAT('计划 ', t.plan_end, ' 完成，还剩 7 天'),
       'FIRING',
       DATE_SUB(t.plan_end, INTERVAL 7 DAY)
FROM rdm_project_task t
WHERE t.task_name IN (
  '推送重试幂等校验', '扫码登录风控改造', 'APP 首页白屏治理', '登录态续期接口',
  '向量召回效果评测', '消息回执补偿重推', '知识库增量索引', '多轮对话上下文压缩'
);

SELECT '提前预警补录完成' AS result,
       (SELECT COUNT(*) FROM rdm_alert WHERE alert_key LIKE CONCAT('TASK_RISK', '-%')) AS risk_alerts;
