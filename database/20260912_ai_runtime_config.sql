-- AI runtime configuration for existing databases.
-- API Key is intentionally not seeded; administrators configure it from the AI configuration page.
INSERT INTO `aoa_system_setting`
(`setting_key`, `setting_value`, `setting_group`, `setting_name`, `remark`) VALUES
('ai.enable',              'true',                     'AI', '启用AI助手',    '关闭后后端拒绝AI请求'),
('ai.provider',            'DEEPSEEK',                 'AI', 'AI服务商',      'DEEPSEEK / OPENAI_COMPATIBLE'),
('ai.baseUrl',             'https://api.deepseek.com', 'AI', '接口地址',      '兼容Chat Completions的服务根地址'),
('ai.model',               'deepseek-chat',            'AI', '模型名称',      '实际请求使用的模型标识'),
('ai.temperature',         '0.3',                      'AI', '随机性',        '范围0-2'),
('ai.maxTokens',           '2048',                     'AI', '最大输出Token', '范围128-8192'),
('ai.timeoutSeconds',      '60',                       'AI', '请求超时',      '范围5-120秒'),
('ai.historyMessageCount', '12',                       'AI', '上下文消息数',  '范围2-40条'),
('ai.maskSensitive',       'true',                     'AI', '敏感信息脱敏',  '发送前遮蔽手机号与身份证号'),
('ai.systemPrompt',        '',                         'AI', '补充提示词',    '追加到内置安全提示词之后')
ON DUPLICATE KEY UPDATE
  `setting_group` = VALUES(`setting_group`),
  `setting_name` = VALUES(`setting_name`),
  `remark` = VALUES(`remark`);
