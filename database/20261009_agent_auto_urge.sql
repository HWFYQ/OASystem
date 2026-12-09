-- ============================================================
-- 第 4 期 · Agent 自动催办：权限点 + 角色授权（幂等，可重复执行）
--
-- 配套改动：
--   oa-cloud-api      新增 AiClient（Feign 调 AI 服务）
--   oa-cloud-ai       新增 POST /api/ai/internal/generate（一次性生成，不落会话）
--   oa-cloud-process  新增 ProcessAutoUrgeScheduler（定时扫描超时任务 → AI 生成催办语
--                     → 复用 urgeProcess 落库 → 站内信通知）
--                     新增 POST /api/process/admin/auto-urge/run（手动触发）
--                     application.yml 新增 spring.cloud.discovery.client.simple
--                     （本服务没开 Nacos，用它把 ai / mail 服务名映射到固定地址）
--
-- 开关在 oa-cloud-process 的 application.yml：
--   oa.process.urge.enabled        默认 false（不会一启动就给全公司发催办）
--   oa.process.urge.threshold-hours 默认 24
--   oa.process.urge.cooldown-hours  默认 24（同一审批人同一任务多久内不重复催）
--   oa.process.urge.notify          默认 true（站内信通知，失败只降级不影响催办落库）
--
-- 执行方式：
--   "C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe" -uroot -p123456 \
--     --default-character-set=utf8mb4 -D oasys -e "source d:/Java/Javacode/OASystem/database/20261009_agent_auto_urge.sql"
-- ============================================================

SET NAMES utf8mb4;

-- 1) 权限点（主键取 81，插入前 aoa_permission 最大为 80）
INSERT INTO `aoa_permission` (`permission_id`, `permission_code`, `permission_name`, `module`, `description`)
SELECT 81, 'process:urge:auto', 'Agent 自动催办', 'process',
       '手动触发一次 Agent 自动催办（忽略总开关，用于演示与应急处理）'
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM `aoa_permission` WHERE `permission_code` = 'process:urge:auto');

-- 2) 授权：仅管理员与部门经理（催办会打扰到人，不宜放开）
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
         JOIN `aoa_permission` p ON p.`permission_code` = 'process:urge:auto'
WHERE r.`role_id` IN (1, 2)
  AND NOT EXISTS (SELECT 1
                  FROM `aoa_role_permission` rp
                  WHERE rp.`role_id` = r.`role_id`
                    AND rp.`permission_id` = p.`permission_id`);

-- 验证
SELECT p.permission_id, p.permission_code, p.permission_name, p.module
FROM `aoa_permission` p
WHERE p.`permission_code` = 'process:urge:auto';

SELECT rp.role_id, r.role_name
FROM `aoa_role_permission` rp
         JOIN `aoa_permission` p ON p.`permission_id` = rp.`permission_id`
         JOIN `aoa_role_` r ON r.`role_id` = rp.`role_id`
WHERE p.`permission_code` = 'process:urge:auto'
ORDER BY rp.`role_id`;
