-- =============================================================
-- 计划体检 P3 收口：降级原因落库
-- 2026-10-28
-- =============================================================
-- 背景：
--   之前 AI 不可用时，接口会返回 aiReason 说明原因，但这个原因只活在
--   那一次 HTTP 响应里。事后翻历史报告，只看到 mode=RULE，看不出
--   "当时是没配 Key、额度用完，还是模型超时"——出问题时这是最想知道的。
--
-- 口径：
--   ai_reason 只在"这次本该有 AI 但没有"时写；AI 成功时置 NULL，
--   保持 mode='AI' + ai_reason IS NULL 这两个字段互相不矛盾。
-- =============================================================

SET @exists = (SELECT COUNT(*) FROM information_schema.columns
                WHERE table_schema = DATABASE() AND table_name = 'sheet_plan_review'
                  AND column_name = 'ai_reason');
SET @ddl = IF(@exists = 0,
    'ALTER TABLE `sheet_plan_review` ADD COLUMN `ai_reason` VARCHAR(255) NULL COMMENT ''本次没有 AI 结论的原因（未启用/额度不足/失败），有 AI 时为 NULL'' AFTER `metrics`',
    'DO 0');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 已有报告：mode=AI 的必然有 AI 结论，reason 留 NULL；
-- mode=RULE 的历史报告无法反推当时原因，不回填（不猜）。
SELECT mode, COUNT(*) AS cnt, SUM(ai_reason IS NOT NULL) AS with_reason
FROM sheet_plan_review GROUP BY mode;
