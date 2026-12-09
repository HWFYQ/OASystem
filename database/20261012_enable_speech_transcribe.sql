-- ============================================================
-- 启用 AI 语音转写（ASR）
-- 日期：2026-10-12
--
-- 背景：
--   流程页「语音输入」点不动。排查出两处独立问题：
--     1) 前端：录音依赖安全上下文（HTTPS / localhost）。用局域网 IP 走 http 访问时
--        navigator.mediaDevices 为 undefined，属于浏览器安全策略，已在代码侧改为准确提示。
--     2) 后端：ai.speech.enabled = false，即使录音成功也会被拦为「AI 语音转写未启用」。
--        本脚本处理第 2 项。
--
-- 说明：
--   apiKey 无需在此重复写入——AiSpeechService.config() 在 ai.speech.apiKey 为空时
--   会回退使用 ai.apiKey（已配置）。baseUrl / model 此前已填好（glm-asr）。
--   若后续要单独给语音换密钥，只需补 ai.speech.apiKey。
-- ============================================================

UPDATE `aoa_system_setting`
SET `setting_value` = 'true'
WHERE `setting_key` = 'ai.speech.enabled';

-- 校验：enabled 应为 true，baseUrl / model 应已填写
SELECT `setting_key`,
       CASE
         WHEN `setting_key` LIKE '%apiKey%' AND LENGTH(`setting_value`) > 8
           THEN CONCAT(LEFT(`setting_value`, 4), '****', RIGHT(`setting_value`, 4))
         ELSE `setting_value`
       END AS `setting_value`
FROM `aoa_system_setting`
WHERE `setting_key` LIKE 'ai.speech%'
ORDER BY `setting_key`;
