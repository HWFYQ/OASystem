-- ============================================================
-- AI 模型全量切换到智谱 GLM（去除 DeepSeek 依赖）
-- 日期：2026-10-08
--
-- 实测结论（本次切换前逐一调用智谱接口验证）：
--   glm-4-flash     纯文本对话 OK，Function Calling OK  → OA 工具箱可用
--   glm-4v-flash    视觉模型 OK，非推理型，正文不会被挤空 → 选为图像识别模型
--   glm-4.6v-flash  视觉模型存在，但当前智谱侧限流（1305 访问量过大），暂不启用
--   glm-5.3-flash   推理型模型，正文被 reasoning_content 挤空，content 为空 → 弃用
--   embedding-3     OK，2048 维 → 保持不变
--
-- 三槽位分工（切换后全走智谱，共用同一个 API Key）：
--   文本对话/审批助手/智能体 → glm-4-flash
--   图像识别 OCR             → glm-4v-flash
--   知识库向量化             → embedding-3（不变）
-- ============================================================

-- 1. 文本对话 / AI 审批助手 / AI 智能体（OA 工具箱 Function Calling）
INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by)
VALUES ('ai.provider', 'OPENAI_COMPATIBLE', 'AI', 'AI 服务商', 'OPENAI_COMPATIBLE 或 DEEPSEEK', 1)
ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), setting_name = VALUES(setting_name),
                        remark = VALUES(remark), update_by = VALUES(update_by);

INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by)
VALUES ('ai.baseUrl', 'https://open.bigmodel.cn/api/paas/v4', 'AI', '接口地址', '兼容 Chat Completions 的服务根地址', 1)
ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), setting_name = VALUES(setting_name),
                        remark = VALUES(remark), update_by = VALUES(update_by);

INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by)
VALUES ('ai.model', 'glm-4-flash', 'AI', '模型名称', '实际请求使用的模型标识', 1)
ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), setting_name = VALUES(setting_name),
                        remark = VALUES(remark), update_by = VALUES(update_by);

-- 换成智谱 Key（与视觉模型、向量化共用同一把 Key）
INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by)
VALUES ('ai.apiKey', 'c7bee76f36e745abb2b5892a4d4135dc.RNZ09r6XirRmBKkf', 'AI', 'API Key', '服务端调用凭证，接口仅返回脱敏状态', 1)
ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), setting_name = VALUES(setting_name),
                        remark = VALUES(remark), update_by = VALUES(update_by);

-- 2. AI 图像识别：glm-5.3-flash → glm-4v-flash
--    （glm-5.3-flash 为推理型模型，思考过程会占满 max_tokens 导致正文为空）
--    baseUrl / apiKey 原本已是智谱，无需改动
INSERT INTO aoa_system_setting(setting_key, setting_value, setting_group, setting_name, remark, update_by)
VALUES ('ai.vision.model', 'glm-4v-flash', 'AI', '视觉模型名称', '', 1)
ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value), setting_name = VALUES(setting_name),
                        remark = VALUES(remark), update_by = VALUES(update_by);

-- 3. 审计：记录本次模型切换
INSERT INTO aoa_audit(audit_type, user_id, user_name, title, model, url, status, extra, create_time)
SELECT 'OPERATION', user_id, user_name, '修改AI配置', 'ai', '/api/ai/admin/config', 1,
       '{"provider":"OPENAI_COMPATIBLE","model":"glm-4-flash","visionModel":"glm-4v-flash","reason":"DeepSeek 切换为智谱 GLM"}',
       NOW()
FROM aoa_user WHERE user_id = 1;

-- 校验
SELECT setting_key, setting_value
FROM aoa_system_setting
WHERE setting_group = 'AI'
  AND setting_key IN ('ai.provider','ai.baseUrl','ai.model','ai.apiKey',
                      'ai.vision.baseUrl','ai.vision.model',
                      'ai.rag.embeddingBaseUrl','ai.rag.embeddingModel')
ORDER BY setting_key;
