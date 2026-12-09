-- ============================================================
-- AI 工具箱第 2 期补齐（2026-10-09）
--
-- 补上路线图里未做的 4 项 AI 业务能力 + 语音转写：
--   1) AI 智能填单      ai:form:fill
--   2) 合规预审        ai:form:precheck
--   3) 审批摘要        ai:process:summary
--   4) 风险预警        ai:process:risk
--   5) 语音转写 ASR     ai:speech:transcribe
--
-- 前 4 项复用已配好的文本对话模型，不额外配模型；
-- 语音转写走独立的 /audio/transcriptions 端点，需在「AI配置」里单独填。
--
-- 全部语句幂等，可重复执行
-- ============================================================

-- ---------- 1. 权限点 ----------
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('ai:form:fill',        'AI智能填单',   'ai',      '用自然语言描述自动生成流程表单'),
  ('ai:form:precheck',    'AI合规预审',   'ai',      '提交前用AI检查表单是否合规'),
  ('ai:process:summary',  'AI审批摘要',   'ai',      '为审批人生成流程内容摘要'),
  ('ai:process:risk',     'AI风险预警',   'ai',      '结合申请人历史识别流程风险'),
  ('ai:speech:transcribe','AI语音转写',   'ai',      '上传音频转写为文字');

-- ---------- 2. 给角色授权 ----------
-- 读型 AI 能力（填单 / 预审 / 摘要 / 风险 / 语音）：全员可用，属于办公辅助
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p
  ON p.`permission_code` IN ('ai:form:fill', 'ai:form:precheck', 'ai:process:summary',
                             'ai:process:risk', 'ai:speech:transcribe')
WHERE r.`role_id` IN (1, 2, 3, 4, 5, 6, 7, 8);

-- ---------- 3. 语音转写配置项（默认关闭，需在页面填模型与 Key 后启用）----------
INSERT IGNORE INTO `aoa_system_setting`
  (`setting_key`, `setting_value`, `setting_group`, `setting_name`, `remark`)
VALUES
  ('ai.speech.enabled',  'false',                                  'AI', '启用AI语音转写',   '关闭时调用会提示未启用'),
  ('ai.speech.baseUrl',  'https://open.bigmodel.cn/api/paas/v4',   'AI', '语音模型接口地址', 'OpenAI 兼容的 /audio/transcriptions 根地址'),
  ('ai.speech.model',    'glm-asr',                                'AI', '语音模型名称',     '实际请求使用的语音模型标识'),
  ('ai.speech.apiKey',   '',                                       'AI', '语音模型API Key',  '留空时回退使用主对话模型的 Key');

-- ============================================================
-- 执行方式：
--   mysql -uroot -p oasys < database/20261009_ai_v2.sql
-- ============================================================
