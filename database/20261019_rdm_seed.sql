-- =============================================================
-- 20261019_rdm_seed.sql  研发项目管理四个页面（目标成本/签证变更/计量结算/资金管理）
-- 补充真实业务演示数据（可重复执行，均带 NOT EXISTS 幂等保护）
-- 依赖: 20261016_pms_engineering_platform.sql + 20261017_rdm_migration.sql
-- 项目: 1 协同办公平台V3.0 / 2 移动办公APP / 3 AI能力中台
-- 合同: 1/4/5 总包 2 劳务分包 3 主材采购（rdm_contract，注意区别于 rdm_contract_doc）
-- =============================================================

-- ---------- 1) 计量报量 rdm_progress（此前为 0 条，计量结算页"计量"页签为空） ----------
INSERT INTO rdm_progress (project_id, contract_id, period, plan_value, actual_value, percent, description, status, create_by)
SELECT * FROM (
  SELECT 1 project_id, 1 contract_id, '2026-05' period, 1800000 plan_value, 1720000 actual_value, 15.20 percent,
         '基础土方与垫层完成，主体验收前准备' description, 'CONFIRMED' status, 67 create_by
  UNION ALL SELECT 1, 1, '2026-06', 2600000, 2540000, 37.80, '主体结构施工至 8 层', 'CONFIRMED', 67
  UNION ALL SELECT 1, 1, '2026-07', 3000000, 2890000, 62.50, '主体结构封顶，二次结构插入', 'CONFIRMED', 67
  UNION ALL SELECT 1, 1, '2026-08', 2800000, 2755000, 86.10, '砌体与机电预埋同步推进', 'APPROVING', 67
  UNION ALL SELECT 2, 4, '2026-08', 1500000, 1460000, 18.00, '桩基完成 60%，现场道路硬化', 'CONFIRMED', 67
  UNION ALL SELECT 2, 4, '2026-09', 2200000, 2180000, 44.50, '地下室结构完成 70%', 'CONFIRMED', 67
  UNION ALL SELECT 2, 4, '2026-10', 2600000, 2490000, 74.20, '主体施工至 5 层', 'APPROVING', 67
  UNION ALL SELECT 3, 5, '2026-06', 900000, 880000, 16.50, '路基清表与雨污水管道开挖', 'CONFIRMED', 67
  UNION ALL SELECT 3, 5, '2026-07', 1300000, 1265000, 40.80, '管道铺设完成 2.4km', 'CONFIRMED', 67
  UNION ALL SELECT 3, 5, '2026-08', 1500000, 1420000, 68.30, '水稳层摊铺过半', 'APPROVING', 67
  UNION ALL SELECT 3, 2, '2026-09', 800000, 760000, 82.60, '沥青面层备料，照明预埋', 'DRAFT', 67
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_progress p WHERE p.project_id = x.project_id AND p.period = x.period);

-- ---------- 2) 签证变更 rdm_change（补充 4 条，覆盖 设计变更/现场签证/索赔 三类） ----------
INSERT INTO rdm_change (change_code, project_id, contract_id, change_type, title, amount, confirmed_amount, cause, impact, status, confirmed_date, create_by)
SELECT * FROM (
  SELECT 'QZ2026-003' change_code, 1 project_id, 1 contract_id, 'DESIGN_CHANGE' change_type,
         '外立面造型调整增加铝板幕墙' title, 260000 amount, NULL confirmed_amount,
         '建设单位下发设计变更通知单 LS-2026-08' cause, '工期顺延 12 天，幕墙深化图重新报审' impact,
         'APPROVING' status, NULL confirmed_date, 67 create_by
  UNION ALL SELECT 'QZ2026-004', 2, 4, 'SITE_VISA', '基坑排水方案变更增加降水台班', 45000, 42000,
         '连续降雨导致地下水位高于方案预期', '增加降水台班 45 个', 'CONFIRMED', '2026-09-28', 67
  UNION ALL SELECT 'QZ2026-005', 3, 5, 'CLAIM', '管线迁改费用索赔', 120000, NULL,
         '现状燃气管线迁改由建设单位负责，实际由我方垫资实施', '索赔成立后冲减项目成本', 'DRAFT', NULL, 67
  UNION ALL SELECT 'QZ2026-006', 1, 2, 'CLAIM', '劳务班组窝工索赔', 30000, NULL,
         '混凝土供应中断导致班组停工 3 天', '按合同条款补偿窝工费用', 'DRAFT', NULL, 67
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_change c WHERE c.change_code = x.change_code);

-- ---------- 3) 结算单 rdm_settlement（补充 2 条，丰富结算页签） ----------
INSERT INTO rdm_settlement (settlement_code, project_id, contract_id, direction, period, amount, confirmed_amount, status, remark, create_by)
SELECT * FROM (
  SELECT 'JS2026-IN-004' settlement_code, 1 project_id, 1 contract_id, 'IN' direction, '2026-08' period,
         1800000 amount, 1760000 confirmed_amount, 'CONFIRMED' status, '2026-08 月度产值确认', 67 create_by
  UNION ALL SELECT 'JS2026-OUT-003', 1, 2, 'OUT', '2026-08', 600000, 585000, 'APPROVING',
         '主体劳务 8 月进度款结算', 67
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_settlement s WHERE s.settlement_code = x.settlement_code);

-- ---------- 4) 付款/收款单 rdm_fund（补充 2 条，与结算联动） ----------
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by)
SELECT * FROM (
  SELECT 'ZJ2026-010' fund_code, 1 project_id, 1 contract_id, 'IN' direction, 'PROGRESS' fund_type,
         1760000 amount, '2026-09-15' planned_date, '2026-09-20' actual_date, 'RECEIVED' status,
         '2026-08 月度进度款到账', 67 create_by
  UNION ALL SELECT 'ZJ2026-011', 1, 2, 'OUT', 'PROGRESS', 585000, '2026-10-10', NULL, 'APPROVING',
         '主体劳务 8 月进度款付款申请', 67
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund f WHERE f.fund_code = x.fund_code);

-- ---------- 5) 让当前登录的李伟(67)可见项目 1/2 的数据（原仅项目 3 成员） ----------
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT x.project_id, 67, x.dept_id, 'COMMERCIAL', 1, NOW() FROM (
  SELECT 1 project_id, 12 dept_id UNION ALL SELECT 2, 13
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_member m WHERE m.project_id = x.project_id AND m.user_id = 67);

-- ---------- 6) 商务经理沈国强(80)参与三个项目 ----------
-- 资金台账按项目可见性过滤，不在任何项目里的人打开「资金管理」会是空表，
-- 而合同/线索/投标都归他，资金单也都是他登记的，理应能看这三个项目的收支。
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT x.project_id, 80, NULL, 'COMMERCIAL', 1, NOW() FROM (
  SELECT 1 project_id UNION ALL SELECT 2 UNION ALL SELECT 3
) x
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_member m WHERE m.project_id = x.project_id AND m.user_id = 80);
