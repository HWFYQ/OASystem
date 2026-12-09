-- 部门职位补充与财务审批职位配置。
-- 已执行过基础初始化脚本的数据库执行一次；脚本可重复执行，不会重复创建职位。
USE `oasys`;

-- 将部门总监职位统一调整为部门经理，保留原 position_id，避免已有用户的职位关联失效。
UPDATE `aoa_position`
SET `name` = REPLACE(`name`, '总监', '经理'),
    `describe` = REPLACE(`describe`, '总监', '经理')
WHERE `name` LIKE '%总监%';

-- 每个现有部门补充 3 个职位。以部门名称+职位名称判断，保证重复执行幂等。
INSERT INTO `aoa_position` (`name`, `level`, `describe`, `dept_id`, `create_time`)
SELECT v.`name`, v.`level`, v.`describe`, d.`dept_id`, NOW()
FROM (
  SELECT '总经办' AS dept_name, '行政经理' AS name, 3 AS level, '负责行政管理与综合协调' AS `describe`
  UNION ALL SELECT '总经办', '总经理助理', 4, '协助总经理处理日常事务'
  UNION ALL SELECT '总经办', '战略规划经理', 4, '负责公司战略规划与经营分析'
  UNION ALL SELECT '研发部', '技术架构师', 4, '负责技术架构设计与技术治理'
  UNION ALL SELECT '研发部', '测试工程师', 6, '负责软件测试与质量保障'
  UNION ALL SELECT '研发部', '产品经理', 4, '负责产品规划与需求管理'
  UNION ALL SELECT '财务部', '出纳', 5, '负责资金收付与日常出纳'
  UNION ALL SELECT '财务部', '财务分析师', 5, '负责经营数据分析与财务报告'
  UNION ALL SELECT '财务部', '会计专员', 5, '负责费用审核与财务审批'
  UNION ALL SELECT '市场部', '市场专员', 6, '负责市场推广与活动执行'
  UNION ALL SELECT '市场部', '销售专员', 6, '负责客户开发与销售跟进'
  UNION ALL SELECT '市场部', '客户经理', 5, '负责客户关系维护与业务拓展'
  UNION ALL SELECT '人事部', '招聘专员', 5, '负责招聘配置与员工入职'
  UNION ALL SELECT '人事部', '薪酬绩效专员', 5, '负责薪酬核算与绩效管理'
  UNION ALL SELECT '人事部', '培训专员', 5, '负责员工培训与人才发展'
  UNION ALL SELECT '销售部', '销售经理', 3, '负责销售团队管理与业绩达成'
  UNION ALL SELECT '销售部', '销售专员', 6, '负责客户开发与销售跟进'
  UNION ALL SELECT '销售部', '客户经理', 5, '负责客户关系维护与业务拓展'
  UNION ALL SELECT '业务部', '业务经理', 3, '负责业务团队管理与业务规划'
  UNION ALL SELECT '业务部', '业务专员', 6, '负责业务执行与客户跟进'
  UNION ALL SELECT '业务部', '业务助理', 6, '协助业务资料管理与日常协调'
) v
INNER JOIN `aoa_dept` d ON d.`dept_name` = v.dept_name
WHERE NOT EXISTS (
  SELECT 1 FROM `aoa_position` p
  WHERE p.`dept_id` = d.`dept_id` AND p.`name` = v.`name`
);

-- 会计专员、会计和财务经理均具备报销流程的财务审批能力。
INSERT INTO `aoa_user_role`
  (`user_id`, `role_id`, `valid_from`, `valid_until`, `is_active`, `source`, `created_by`)
SELECT u.`user_id`, r.`role_id`, CURRENT_DATE, NULL, 1, 'POSITION_CONFIG', 1
FROM `aoa_user` u
INNER JOIN `aoa_dept` d ON d.`dept_id` = u.`dept_id`
INNER JOIN `aoa_position` p ON p.`position_id` = u.`position_id`
INNER JOIN `aoa_role_` r ON r.`role_id` = 6 OR r.`role_code` = 'FINANCE'
WHERE d.`dept_name` = '财务部'
  AND p.`name` IN ('会计', '会计专员', '财务经理', '财务审批人')
  AND u.`user_isoffice` = 1
  AND (u.`account_status` IS NULL OR u.`account_status` = 'ACTIVE')
ON DUPLICATE KEY UPDATE
  `is_active` = 1,
  `valid_until` = NULL,
  `source` = 'POSITION_CONFIG';
