-- ============================================================================
-- OA System 角色治理与权限边界重构
-- ----------------------------------------------------------------------------
-- 目标：
--   1. 角色标准化：系统管理员 / 部门经理 / 公司领导 / 人事专员 / 普通员工
--      （保留实习生、财务审批人两个专用角色）
--   2. 系统管理员只做平台治理，不参与任何业务流程
--   3. 请假审批链：普通员工 → 部门经理(MANAGER) → 人事专员(HR) → 公司领导(LEADER)
--      - 修正 role_code：HR_DIRECTOR -> HR_SPECIALIST
--      - 新增 role_code：COMPANY_LEADER
--   4. 考勤打卡设置归属系统管理员（菜单迁至系统管理下）
--   5. 新增系统参数表 aoa_system_setting（个性化配置）
-- 特性：幂等，可重复执行
-- ============================================================================

USE `oasys`;

-- ----------------------------------------------------------------------------
-- 1. 角色标准化
-- ----------------------------------------------------------------------------
UPDATE `aoa_role_` SET `role_name` = '系统管理员', `role_code` = 'SYS_ADMIN',
       `role_describe` = '平台治理：用户/角色/菜单/部门/参数/审计/AI与考勤配置，不参与业务流程',
       `data_scope` = 'ALL'
WHERE `role_id` = 1;

UPDATE `aoa_role_` SET `role_name` = '部门经理', `role_code` = 'DEPT_MANAGER',
       `role_describe` = '本部门业务管理与一级审批',
       `data_scope` = 'DEPT_TREE'
WHERE `role_id` = 2;

UPDATE `aoa_role_` SET `role_name` = '普通员工', `role_code` = 'EMPLOYEE',
       `role_describe` = '个人日常办公',
       `data_scope` = 'SELF'
WHERE `role_id` = 3;

UPDATE `aoa_role_` SET `role_name` = '人事专员', `role_code` = 'HR_SPECIALIST',
       `role_describe` = '员工档案、注册审核、人事类流程审批',
       `data_scope` = 'ALL'
WHERE `role_id` = 4;

UPDATE `aoa_role_` SET `role_name` = '实习生', `role_code` = 'INTERN',
       `role_describe` = '限期限权的实习人员',
       `data_scope` = 'SELF'
WHERE `role_id` = 5;

UPDATE `aoa_role_` SET `role_name` = '财务审批人', `role_code` = 'FINANCE',
       `role_describe` = '费用与报销流程审批',
       `data_scope` = 'ALL'
WHERE `role_id` = 6;

-- 新增：公司领导（流程终审）
INSERT INTO `aoa_role_` (`role_id`,`role_name`,`role_code`,`role_value`,`create_time`,`role_describe`,`data_scope`,`menu_ids`)
VALUES (7,'公司领导','COMPANY_LEADER',7,NOW(),'公司级业务审批与经营决策，流程终审','ALL',NULL)
ON DUPLICATE KEY UPDATE
  `role_name` = VALUES(`role_name`),
  `role_code` = VALUES(`role_code`),
  `role_describe` = VALUES(`role_describe`),
  `data_scope` = VALUES(`data_scope`);

-- ----------------------------------------------------------------------------
-- 2. 平台治理菜单（新增）
-- ----------------------------------------------------------------------------
INSERT INTO `aoa_sys_menu` (menu_id,menu_name,menu_icon,menu_url,parent_id,sort_id,menu_grade,menu_type,is_show,perm_code) VALUES
(38,'平台工作台','Monitor',      '/system/home',                0, 0, 1, 'C','true','system:home'),
(44,'人员管理',  'UserFilled',   '/system/personnel',           2, 1, 2, 'M','true','system:personnel'),
(39,'考勤设置',  'Timer',        '/system/attendance-setting',  2, 7, 2, 'C','true','system:attendance:setting'),
(40,'系统设置',  'Tools',        '/system/setting',             2, 8, 2, 'C','true','system:setting'),
(41,'审计日志',  'Document',     '/system/audit',               2, 9, 2, 'C','true','system:audit'),
(42,'AI配置',    'MagicStick',   '/system/ai-setting',          2,10, 2, 'C','true','system:ai'),
(43,'权限测试管理','Key',        '/system/permission-test',     2,11, 2, 'C','true','system:permission:test')
ON DUPLICATE KEY UPDATE
  `menu_name` = VALUES(`menu_name`),
  `menu_icon` = VALUES(`menu_icon`),
  `menu_url`  = VALUES(`menu_url`),
  `parent_id` = VALUES(`parent_id`),
  `sort_id`   = VALUES(`sort_id`),
  `perm_code` = VALUES(`perm_code`);

UPDATE `aoa_sys_menu`
SET `parent_id` = 44,
    `menu_grade` = 3,
    `sort_id` = CASE `menu_id` WHEN 11 THEN 1 WHEN 35 THEN 2 WHEN 36 THEN 3 END
WHERE `menu_id` IN (11,35,36);

-- ----------------------------------------------------------------------------
-- 3. 菜单授权：按角色边界重新划分
--    系统管理员：仅平台治理（无任何业务菜单）
--    其余角色：仅业务菜单（人事专员额外保留注册审批/员工信息）
-- ----------------------------------------------------------------------------
-- 3.1 系统管理员
UPDATE `aoa_role_` SET `menu_ids` = '[38,2,44,11,35,36,12,13,14,39,40,41,42,43]' WHERE `role_id` = 1;

-- 3.2 部门经理（全业务，无平台治理）
UPDATE `aoa_role_` SET `menu_ids` = '[1,3,15,16,17,4,18,19,33,34,5,20,21,6,7,22,23,8,24,25,26,27,9,29,30,10,31,32,37]' WHERE `role_id` = 2;

-- 3.3 普通员工（保留现有功能页面）
UPDATE `aoa_role_` SET `menu_ids` = '[1,3,15,16,17,4,18,19,33,34,5,20,21,6,7,22,23,8,24,25,26,27,9,29,30,10,31,32,37]' WHERE `role_id` = 3;

-- 3.4 人事专员（业务 + 注册审批 + 员工信息）
UPDATE `aoa_role_` SET `menu_ids` = '[1,3,15,16,17,4,18,19,33,34,5,20,21,6,7,22,23,8,24,25,26,27,9,29,30,10,31,32,37,2,44,35,36]' WHERE `role_id` = 4;

-- 3.5 实习生（受限）
UPDATE `aoa_role_` SET `menu_ids` = '[1,3,15,16,17,4,18,33,5,21,6,7,22,23,8,24,9,29,10,31,37]' WHERE `role_id` = 5;

-- 3.6 财务审批人（仅流程相关）
UPDATE `aoa_role_` SET `menu_ids` = '[1,4,18,33,34,37]' WHERE `role_id` = 6;

-- 3.7 公司领导（全业务，重点在流程审批）
UPDATE `aoa_role_` SET `menu_ids` = '[1,3,15,16,17,4,18,19,33,34,5,20,21,6,7,22,23,8,24,25,26,27,9,29,30,10,31,32,37]' WHERE `role_id` = 7;

-- ----------------------------------------------------------------------------
-- 4. 操作权限点补充
-- ----------------------------------------------------------------------------
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
('system:home:read',        '平台工作台',   'system',     '查看平台治理概览'),
('system:permission:test',  '权限测试管理', 'system',     '查看并核验当前用户与角色的实际权限结果'),
('system:setting:manage',   '系统参数配置', 'system',     '维护系统参数与界面个性化'),
('system:audit:read',       '审计日志',     'system',     '查看登录与操作审计日志'),
('system:attendance:setting','考勤规则设置','attendance', '维护上下班时间等考勤规则'),
('system:ai:manage',        'AI能力配置',   'ai',         '配置模型、提示词与知识范围'),
('process:withdraw',        '撤回流程',     'process',    '撤回本人发起且未完成的流程')
ON DUPLICATE KEY UPDATE
  `permission_name` = VALUES(`permission_name`),
  `module`          = VALUES(`module`),
  `description`     = VALUES(`description`);

-- ----------------------------------------------------------------------------
-- 5. 角色操作权限：清空后按新边界重建
-- ----------------------------------------------------------------------------
DELETE FROM `aoa_role_permission` WHERE `role_id` IN (1,2,3,4,5,6,7);

-- 5.1 系统管理员：仅平台治理，不含任何业务权限
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 1, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN (
  'system:home:read','system:user:read','system:user:write','system:role:manage',
  'system:dept:manage','system:employee:read','system:employee:review',
  'system:permission:test','system:setting:manage','system:audit:read','system:attendance:setting','system:ai:manage');

-- 5.2 部门经理
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 2, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN (
  'process:create','process:review','process:read:dept','process:withdraw',
  'task:create','task:update:self','notice:publish','file:share',
  'ai:chat','ai:summarize','ai:draft','ai:knowledge:department');

-- 5.3 普通员工
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 3, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN (
  'process:create','process:withdraw','task:create','task:update:self',
  'file:share','ai:chat','ai:summarize','ai:draft');

-- 5.4 人事专员
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 4, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN (
  'system:employee:read','system:employee:import','system:employee:review','system:user:read',
  'process:create','process:review','process:read:dept','process:withdraw',
  'task:create','task:update:self','notice:publish','file:share',
  'ai:chat','ai:summarize','ai:draft','ai:knowledge:department');

-- 5.5 实习生
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 5, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('process:create','process:withdraw','task:update:self','ai:chat','ai:summarize');

-- 5.6 财务审批人
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 6, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('process:create','process:review','process:read:dept','process:withdraw','ai:chat','ai:summarize','ai:draft');

-- 5.7 公司领导
INSERT INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT 7, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN (
  'process:create','process:review','process:read:dept','process:withdraw',
  'task:create','task:update:self','notice:publish','file:share',
  'ai:chat','ai:summarize','ai:draft','ai:knowledge:department');

-- ----------------------------------------------------------------------------
-- 5.8 公司领导账号（保障流程终审节点有受理人）
-- ----------------------------------------------------------------------------
INSERT INTO `aoa_user`
  (`user_name`,`password`,`user_realname`,`user_sex`,`role_id`,`dept_id`,`position_id`,`father_id`,
   `user_mobile`,`company_email`,`personal_mail`,`user_jointime`,`user_isoffice`,`employment_type`,`account_status`,
   `registration_status`,`self_registered`)
SELECT 'boss','123456','陈总','男',7,1,2,NULL,'13800000008','boss@company.com',NULL,
       NOW(),1,'REGULAR','ACTIVE',1,0
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_user` WHERE `user_name` = 'boss');

INSERT INTO `aoa_user_role` (`user_id`,`role_id`,`valid_from`,`is_active`,`source`)
SELECT u.`user_id`, 7, CURDATE(), 1, 'MANUAL' FROM `aoa_user` u
WHERE u.`user_name` = 'boss'
ON DUPLICATE KEY UPDATE `is_active` = 1;

-- ----------------------------------------------------------------------------
-- 6. 系统参数表（个性化配置）
-- ----------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `aoa_system_setting` (
  `setting_key`   VARCHAR(80)  NOT NULL COMMENT '参数键',
  `setting_value` TEXT         DEFAULT NULL COMMENT '参数值',
  `setting_group` VARCHAR(50)  NOT NULL DEFAULT 'COMMON' COMMENT '分组:COMMON/UI/LOGIN/AI/SECURITY',
  `setting_name`  VARCHAR(100) DEFAULT NULL COMMENT '参数名称',
  `remark`        VARCHAR(255) DEFAULT NULL,
  `update_by`     BIGINT       DEFAULT NULL,
  `update_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`setting_key`),
  KEY `idx_system_setting_group` (`setting_group`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统参数与界面个性化配置';

INSERT INTO `aoa_system_setting` (`setting_key`,`setting_value`,`setting_group`,`setting_name`,`remark`) VALUES
('system.name',            'OA 协同办公平台', 'COMMON', '系统名称',     '登录页与顶栏展示的系统名'),
('system.copyright',       'OA System',        'COMMON', '版权信息',     '页脚版权文案'),
('ui.preset',              'classic',          'UI',     '界面方案',     'classic / midnight / efficient'),
('ui.theme',               'light',            'UI',     '默认主题',     'light / dark'),
('ui.primaryColor',        '#2878f0',          'UI',     '品牌主色',     '十六进制颜色'),
('ui.density',             'comfortable',      'UI',     '界面密度',     'comfortable / compact'),
('ui.sidebar.width',       '210',              'UI',     '侧边栏宽度',   '单位 px'),
('login.enableRegister',   'true',             'LOGIN',  '开放自助注册', 'true/false，关闭后仅人事导入'),
('login.captcha',          'true',             'LOGIN',  '启用图形验证码', 'true/false'),
('security.sessionTimeout','60',               'SECURITY','会话超时(分钟)','空闲自动登出'),
('ai.enable',              'true',             'AI',     '启用AI助手',   '关闭后后端拒绝AI请求'),
('ai.provider',            'DEEPSEEK',         'AI',     'AI服务商',     'DEEPSEEK / OPENAI_COMPATIBLE'),
('ai.baseUrl',             'https://api.deepseek.com','AI','接口地址',   '兼容Chat Completions的服务根地址'),
('ai.model',               'deepseek-chat',    'AI',     '模型名称',     '实际请求使用的模型标识'),
('ai.temperature',         '0.3',              'AI',     '随机性',       '范围0-2'),
('ai.maxTokens',           '2048',             'AI',     '最大输出Token','范围128-8192'),
('ai.timeoutSeconds',      '60',               'AI',     '请求超时',     '范围5-120秒'),
('ai.historyMessageCount', '12',               'AI',     '上下文消息数', '范围2-40条'),
('ai.maskSensitive',       'true',             'AI',     '敏感信息脱敏', '发送前遮蔽手机号与身份证号'),
('ai.systemPrompt',        '',                 'AI',     '补充提示词',   '追加到内置安全提示词之后')
ON DUPLICATE KEY UPDATE
  `setting_group` = VALUES(`setting_group`),
  `setting_name`  = VALUES(`setting_name`),
  `remark`        = VALUES(`remark`);

-- ----------------------------------------------------------------------------
-- 7. 校验输出
-- ----------------------------------------------------------------------------
SELECT r.`role_id`, r.`role_name`, r.`role_code`, r.`data_scope`,
       JSON_LENGTH(r.`menu_ids`) AS menu_cnt,
       (SELECT COUNT(*) FROM `aoa_role_permission` rp WHERE rp.`role_id` = r.`role_id`) AS perm_cnt
FROM `aoa_role_` r ORDER BY r.`role_id`;

-- 提示：请为「公司领导」角色分配至少一名用户，否则请假流程会卡在 LEADER 节点
SELECT '请为角色 COMPANY_LEADER 分配用户' AS reminder
WHERE NOT EXISTS (
  SELECT 1 FROM `aoa_user_role` ur
  JOIN `aoa_role_` r ON r.`role_id` = ur.`role_id`
  WHERE r.`role_code` = 'COMPANY_LEADER' AND ur.`is_active` = 1
);
