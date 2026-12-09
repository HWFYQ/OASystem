-- =====================================================================
-- 项目预算与成本核算：B1 成本地基
-- 日期：2026-11-03
--
-- 目标：
--   1) 补齐成本归集所需的字段（费率快照、期间、红冲、归集幂等键）
--   2) 新建费率表 / 间接费池 / 分摊表
--   3) 预算增加版本与状态（支持调整留痕）
--   4) 新增权限码与菜单，授权 系统管理员 / 研发中心总监 / 研发项目经理
--   5) 修正演示项目"目标成本 = 合同额导致毛利恒为 0"的口径错误
--
-- 全部语句可重复执行（幂等）。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. rdm_cost_ledger 扩展
-- ---------------------------------------------------------------------
SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD COLUMN qty DECIMAL(10,2) DEFAULT NULL COMMENT ''数量：工时/天数/份数''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND column_name = 'qty');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD COLUMN unit_price DECIMAL(12,2) DEFAULT NULL COMMENT ''单价快照，费率变动不影响历史成本''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND column_name = 'unit_price');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT ''NORMAL'' COMMENT ''NORMAL/REVERSED 红冲''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND column_name = 'status');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD COLUMN reversed_by BIGINT DEFAULT NULL COMMENT ''红冲关联的原流水''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND column_name = 'reversed_by');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD COLUMN biz_period VARCHAR(7) DEFAULT NULL COMMENT ''成本归属期间 yyyy-MM''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND column_name = 'biz_period');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD COLUMN accrual_key VARCHAR(64) DEFAULT NULL COMMENT ''归集幂等键，如 LABOR:123''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND column_name = 'accrual_key');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD UNIQUE KEY uk_ledger_accrual (accrual_key)',
  'SELECT 1') FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND index_name = 'uk_ledger_accrual');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_cost_ledger ADD KEY idx_ledger_period (project_id, biz_period)',
  'SELECT 1') FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'rdm_cost_ledger' AND index_name = 'idx_ledger_period');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------------------------------------------------------------------
-- 2. rdm_budget 扩展：版本 + 状态 + 调整原因
-- ---------------------------------------------------------------------
SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_budget ADD COLUMN version INT NOT NULL DEFAULT 1 COMMENT ''预算版本''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_budget' AND column_name = 'version');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_budget ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT ''APPROVED'' COMMENT ''DRAFT/APPROVING/APPROVED''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_budget' AND column_name = 'status');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_budget ADD COLUMN change_reason VARCHAR(200) DEFAULT NULL COMMENT ''预算调整原因''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_budget' AND column_name = 'change_reason');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_budget ADD COLUMN effective_date DATE DEFAULT NULL COMMENT ''生效日期''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_budget' AND column_name = 'effective_date');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------------------------------------------------------------------
-- 3. 费率表 / 间接费池 / 分摊表
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_cost_rate (
  rate_id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  scope_type      VARCHAR(20) NOT NULL COMMENT 'USER/POSITION/ROLE/DEPT',
  scope_id        BIGINT NOT NULL COMMENT '对应 user_id / position_id / role_id / dept_id',
  rate_per_hour   DECIMAL(10,2) NOT NULL COMMENT '元/小时，界面按人天录入时 ×8 换算',
  cost_subject_id BIGINT NOT NULL COMMENT '归集到哪个成本科目（建议二级，如 HR-DEV）',
  valid_from      DATE NOT NULL,
  valid_to        DATE DEFAULT NULL COMMENT 'NULL 表示长期有效',
  remark          VARCHAR(200) DEFAULT NULL,
  create_by       BIGINT DEFAULT NULL,
  create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_rate_scope_date (scope_type, scope_id, valid_from),
  KEY idx_rate_subject (cost_subject_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='人力成本费率表';

CREATE TABLE IF NOT EXISTS rdm_cost_pool (
  pool_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  period       VARCHAR(7) NOT NULL COMMENT 'yyyy-MM',
  subject_id   BIGINT NOT NULL COMMENT '间接费科目',
  total_amount DECIMAL(14,2) NOT NULL COMMENT '本期池金额',
  status       VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/ALLOCATED/CLOSED',
  create_by    BIGINT DEFAULT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_pool_period_subject (period, subject_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='间接费池';

CREATE TABLE IF NOT EXISTS rdm_cost_alloc (
  alloc_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  pool_id    BIGINT NOT NULL,
  project_id BIGINT NOT NULL,
  hours      DECIMAL(10,1) NOT NULL DEFAULT 0 COMMENT '本期人工工时（分摊权重）',
  amount     DECIMAL(14,2) NOT NULL DEFAULT 0,
  ledger_id  BIGINT DEFAULT NULL COMMENT '生成的成本流水',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_alloc_pool_project (pool_id, project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='间接费分摊明细';

-- ---------------------------------------------------------------------
-- 4. 权限码 + 菜单
-- ---------------------------------------------------------------------
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:cost:write', '成本登记与归集', 'rdm', '手工登记成本流水、触发工时归集、红冲、间接费分摊'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:cost:write');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:cost:rate:manage', '人力费率维护', 'rdm', '维护人力成本费率（按人/岗位/角色/部门）'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:cost:rate:manage');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE r.role_id IN (1, 14, 15)
  AND p.permission_code IN ('rdm:cost:write', 'rdm:cost:rate:manage')
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 118, '成本中心', 'Coin', '/rdm/cost', 100, 15, 2, 'C', '1', 'rdm:cost:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 118);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 119, '人力费率', 'Money', '/rdm/cost-rate', 100, 16, 2, 'C', '1', 'rdm:cost:rate:manage'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 119);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 118)
WHERE role_id IN (1, 14, 15) AND NOT JSON_CONTAINS(menu_ids, '118');
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 119)
WHERE role_id IN (1, 14, 15) AND NOT JSON_CONTAINS(menu_ids, '119');

-- ---------------------------------------------------------------------
-- 5. 费率种子：按岗位（元/小时 = 人天单价 / 8）
--    个人费率优先于岗位费率，后续可在"人力费率"页按人覆盖
-- ---------------------------------------------------------------------
INSERT INTO rdm_cost_rate (scope_type, scope_id, rate_per_hour, cost_subject_id, valid_from, remark)
SELECT 'POSITION', t.pid, t.rate, t.subject, '2026-01-01', t.note
FROM (
  SELECT 3  AS pid, 120.00 AS rate, 2 AS subject, '研发经理 960 元/人天' AS note
  UNION ALL SELECT 53, 110.00, 2, '项目经理 880 元/人天'
  UNION ALL SELECT 16, 130.00, 2, '技术架构师 1040 元/人天'
  UNION ALL SELECT 15, 100.00, 4, '产品经理 800 元/人天'
  UNION ALL SELECT 5,   80.00, 2, '研发工程师 640 元/人天'
  UNION ALL SELECT 71,  80.00, 2, '前端工程师 640 元/人天'
  UNION ALL SELECT 73,  85.00, 2, '后端工程师 680 元/人天'
  UNION ALL SELECT 69,  65.00, 4, '产品助理 520 元/人天'
  UNION ALL SELECT 17,  65.00, 3, '测试工程师 520 元/人天'
  UNION ALL SELECT 76,  70.00, 2, '运维工程师 560 元/人天'
) t
WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_rate r
                  WHERE r.scope_type = 'POSITION' AND r.scope_id = t.pid AND r.valid_from = '2026-01-01');

-- ---------------------------------------------------------------------
-- 6. 修正演示数据：目标成本不应等于合同额（否则毛利恒为 0）
--    目标成本率按 78% 重算，让毛利/毛利率有真实数据可看
-- ---------------------------------------------------------------------
UPDATE rdm_budget SET amount = ROUND(amount * 0.78, 2) WHERE project_id IN (1, 2);

INSERT INTO rdm_budget (project_id, subject_id, amount, remark, create_by, status)
SELECT 3, s.subject_id, s.amount, 'AI 中台目标成本基线（78%）', 1, 'APPROVED'
FROM (
  SELECT 1 AS subject_id, 1200000.00 AS amount
  UNION ALL SELECT 5, 150000.00
  UNION ALL SELECT 9, 80000.00
  UNION ALL SELECT 12, 120000.00
  UNION ALL SELECT 15, 50000.00
) s
WHERE NOT EXISTS (SELECT 1 FROM rdm_budget b WHERE b.project_id = 3 AND b.subject_id = s.subject_id);

UPDATE rdm_project p
SET p.target_cost_total = IFNULL((SELECT SUM(b.amount) FROM rdm_budget b
                                  WHERE b.project_id = p.project_id AND b.status = 'APPROVED'), 0)
WHERE p.project_id IN (1, 2, 3);

-- ---------------------------------------------------------------------
-- 验证
-- ---------------------------------------------------------------------
SELECT p.project_id, p.project_name, p.contract_amount, p.target_cost_total,
       ROUND(p.contract_amount - p.target_cost_total, 2) AS gross_profit,
       ROUND((p.contract_amount - p.target_cost_total) / p.contract_amount * 100, 1) AS gross_margin_pct
FROM rdm_project p WHERE p.project_id IN (1, 2, 3);

SELECT scope_type, COUNT(*) AS rates FROM rdm_cost_rate GROUP BY scope_type;
SELECT permission_code, permission_name FROM aoa_permission WHERE permission_code LIKE 'rdm:cost%';

-- ---------------------------------------------------------------------
-- 回滚（谨慎）：
-- DELETE FROM aoa_role_permission WHERE permission_id IN
--   (SELECT permission_id FROM aoa_permission WHERE permission_code LIKE 'rdm:cost%');
-- DELETE FROM aoa_permission WHERE permission_code LIKE 'rdm:cost%';
-- DELETE FROM aoa_sys_menu WHERE menu_id IN (118, 119);
-- DROP TABLE IF EXISTS rdm_cost_alloc, rdm_cost_pool, rdm_cost_rate;
-- ALTER TABLE rdm_cost_ledger DROP INDEX uk_ledger_accrual,
--   DROP COLUMN accrual_key, DROP COLUMN biz_period, DROP COLUMN reversed_by,
--   DROP COLUMN status, DROP COLUMN unit_price, DROP COLUMN qty;
-- ---------------------------------------------------------------------
