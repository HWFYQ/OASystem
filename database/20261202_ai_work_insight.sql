-- ============================================================
-- AI 工作洞察能力（2026-12-02）
--
-- 本期新增：
--   1) 周报月报自动汇总   ai:summary:weekly  + 菜单「工作周报」
--   2) 待办批量预审       复用 process:review（只给有审批权的人看自己的待办）
--   3) 会议共同空闲排期   复用 meeting:assistant
--   4) 审批结论回灌知识库 后台定时任务，新增开关 ai.decision.ingestEnabled
--   5) 流程效率 AI 解读   复用 process:analysis:bottleneck
--   6) 全站搜索 / 异常扫描 复用 ai:chat（菜单入口见 20261203_ai_search_anomaly.sql）
--
-- 全部语句幂等，可重复执行
-- ============================================================

-- ---------- 1. 权限点 ----------
INSERT IGNORE INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
  ('ai:summary:weekly', 'AI工作周报', 'ai', '按真实考勤任务流程数据自动汇总周报月报');

-- ---------- 2. 角色授权：办公辅助类，全部角色可用 ----------
-- 不限定 role_id：本项目角色除 1-8 外还有 13-21 等业务角色，
-- 只授权给前 8 个会出现"同样是员工但有人打不开周报"的问题
INSERT IGNORE INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT r.`role_id`, p.`permission_id`
FROM `aoa_role_` r
JOIN `aoa_permission` p ON p.`permission_code` = 'ai:summary:weekly';

-- ---------- 3. 菜单入口 ----------
-- 排在「AI审批助手」（sort_id=15）之后；不调整既有菜单排序，避免打乱他人已配置的顺序
DELETE FROM `aoa_sys_menu` WHERE `menu_url` = '/ai/weekly';
INSERT INTO `aoa_sys_menu` (`menu_name`, `menu_url`, `parent_id`, `sort_id`, `menu_grade`, `menu_type`, `is_show`, `perm_code`, `menu_icon`)
VALUES ('工作周报', '/ai/weekly', 64, 6, 1, 'C', 'true', 'ai:summary:weekly', 'Document');

UPDATE `aoa_sys_menu` SET `is_show` = 'true' WHERE `menu_url` = '/ai/weekly';

-- ---------- 4. 审批案例回灌开关 ----------
INSERT IGNORE INTO `aoa_system_setting`
  (`setting_key`, `setting_value`, `setting_group`, `setting_name`, `remark`)
VALUES
  ('ai.decision.ingestEnabled', 'true', 'AI', '审批结论回灌知识库',
   '开启后每10分钟把已办结流程整理成案例写入知识库，关闭则只保留手动触发');

-- ============================================================
-- 执行方式：
--   mysql -uroot -p oasys < database/20261202_ai_work_insight.sql
-- ============================================================

-- 校验
SELECT p.permission_code, p.permission_name, p.module
FROM aoa_permission p WHERE p.permission_code = 'ai:summary:weekly';

SELECT menu_id, menu_name, menu_url, sort_id, perm_code
FROM aoa_sys_menu WHERE menu_url = '/ai/weekly';
