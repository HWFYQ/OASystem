-- =====================================================================
-- 合同履约：变更单 + 分包/采购付款
-- 日期：2026-11-04
--
-- 解决两个把毛利算错的根源问题：
--   1) 合同变更多发生在施工中，钱是后来加的，但系统里的合同额一直是最初那个数
--      → 收入偏低、提成基数偏低、应收也少建了。
--   2) 分包付款是项目最大的成本块之一，原来只能人工往成本流水里补一条，
--      既不知道付了几次、也不知道还剩多少没付，更不知道有没有超付。
--
-- 两张表都只认"审批通过"这一个生效时点，
-- 草稿和审批中的单据对账面零影响。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 0. 合同表补两个字段
-- ---------------------------------------------------------------------
SET @sql = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_contract ADD COLUMN retention_rate DECIMAL(5,4) NOT NULL DEFAULT 0.0500 COMMENT ''质保金留存比例，付款上限要用''',
  'SELECT 1')
  FROM information_schema.columns
  WHERE table_schema = 'oasys' AND table_name = 'rdm_contract' AND column_name = 'retention_rate');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

SET @sql = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_contract ADD COLUMN change_amount DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT ''已生效变更累计，从变更单重算''',
  'SELECT 1')
  FROM information_schema.columns
  WHERE table_schema = 'oasys' AND table_name = 'rdm_contract' AND column_name = 'change_amount');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

/*
 * 合同原值单独存：amount 永远 = base_amount + change_amount。
 * 不这么做的话，"加变更额"这个动作重复执行一次就会多加一遍，
 * 300 万的合同能变成 315 万，而且没人看得出来。
 */
SET @sql = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE rdm_contract ADD COLUMN base_amount DECIMAL(14,2) DEFAULT NULL COMMENT ''签约原值，amount 由它加变更额得出''',
  'SELECT 1')
  FROM information_schema.columns
  WHERE table_schema = 'oasys' AND table_name = 'rdm_contract' AND column_name = 'base_amount');
PREPARE s FROM @sql; EXECUTE s; DEALLOCATE PREPARE s;

-- ---------------------------------------------------------------------
-- 1. 合同变更单
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_contract_change (
  change_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  change_code   VARCHAR(40) NOT NULL COMMENT '变更单号 BG2026-001',
  contract_id   BIGINT NOT NULL,
  project_id    BIGINT DEFAULT NULL COMMENT '冗余，便于按项目汇总变更额',
  change_type   VARCHAR(20) NOT NULL DEFAULT 'ADD' COMMENT 'ADD增补/DEDUCT核减/SCOPE范围调整/TIME工期顺延',
  amount        DECIMAL(14,2) NOT NULL COMMENT '增减金额，核减填负数',
  reason        VARCHAR(500) NOT NULL COMMENT '变更原因，必填',
  status        VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED',
  apply_by      BIGINT DEFAULT NULL,
  apply_time    DATETIME DEFAULT NULL,
  approve_by    BIGINT DEFAULT NULL,
  approve_time  DATETIME DEFAULT NULL,
  reject_reason VARCHAR(300) DEFAULT NULL,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_change_code (change_code),
  KEY idx_change_contract (contract_id, status),
  KEY idx_change_project (project_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='合同变更单';

-- ---------------------------------------------------------------------
-- 2. 分包/采购付款申请
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_payment (
  payment_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  payment_code   VARCHAR(40) NOT NULL COMMENT '付款单号 FK2026-001',
  contract_id    BIGINT NOT NULL COMMENT '指向分包/采购合同',
  project_id     BIGINT DEFAULT NULL,
  apply_amount   DECIMAL(14,2) NOT NULL,
  approve_amount DECIMAL(14,2) DEFAULT NULL COMMENT '批下来的金额，可以不等于申请额',
  pay_date       DATE DEFAULT NULL,
  subject_id     BIGINT DEFAULT NULL COMMENT '成本科目，默认按合同类型映射',
  invoice_no     VARCHAR(40) DEFAULT NULL COMMENT '发票号，无票付款要留痕',
  status         VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/PAID/REJECTED',
  ledger_id      BIGINT DEFAULT NULL COMMENT '入成本后回写的流水ID，红冲靠它定位',
  remark         VARCHAR(300) DEFAULT NULL,
  apply_by       BIGINT DEFAULT NULL,
  apply_time     DATETIME DEFAULT NULL,
  approve_by     BIGINT DEFAULT NULL,
  approve_time   DATETIME DEFAULT NULL,
  reject_reason  VARCHAR(300) DEFAULT NULL,
  create_time    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_payment_code (payment_code),
  KEY idx_payment_contract (contract_id, status),
  KEY idx_payment_project (project_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分包/采购付款申请';

-- ---------------------------------------------------------------------
-- 3. 权限 + 菜单
-- ---------------------------------------------------------------------
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:change:approve', '合同变更审批', 'rdm', '审批合同变更单，通过后调整合同额与提成基数'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:change:approve');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:payment:approve', '分包付款审批', 'rdm', '审批分包/采购付款，通过后自动计入项目成本'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:payment:approve');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE p.permission_code IN ('rdm:change:approve', 'rdm:payment:approve')
  AND r.role_id IN (1, 14)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 122, '合同履约', 'Files', '/rdm/contract-perf', 100, 19, 2, 'C', '1', 'rdm:contract:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 122);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 122)
WHERE role_id IN (1, 14, 15) AND JSON_CONTAINS(menu_ids, '100') AND NOT JSON_CONTAINS(menu_ids, '122');

-- ---------------------------------------------------------------------
-- 4. 种子：分包/采购合同（复用 rdm_contract，type 区分）
-- ---------------------------------------------------------------------
INSERT INTO rdm_contract
  (contract_id, contract_code, contract_name, contract_type, project_id, partner_id, amount,
   sign_date, start_date, end_date, payment_terms, status, retention_rate, change_amount, remark, create_by)
SELECT 4, 'HT2026-S-001', '协同办公平台外包开发分包合同', 'SUBCONTRACT', 1, 6, 450000.00,
       '2026-07-01', '2026-07-01', '2026-12-31', '按里程碑 40%/40%/20%，留 5% 质保', 'ACTIVE', 0.0500, 0,
       '外包开发，按里程碑付款', 1
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract WHERE contract_id = 4);

INSERT INTO rdm_contract
  (contract_id, contract_code, contract_name, contract_type, project_id, partner_id, amount,
   sign_date, start_date, end_date, payment_terms, status, retention_rate, change_amount, remark, create_by)
SELECT 5, 'HT2026-S-002', 'AI 能力中台云资源采购合同', 'PURCHASE', 3, 5, 320000.00,
       '2026-05-10', '2026-05-10', '2027-05-09', '按年预付，无质保', 'ACTIVE', 0.0000, 0,
       'GPU 算力与对象存储年度采购', 1
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract WHERE contract_id = 5);

-- ---------------------------------------------------------------------
-- 5. 种子：变更单（一条已生效、一条审批中，正好演示"未生效不影响账面"）
-- ---------------------------------------------------------------------
INSERT INTO rdm_contract_change
  (change_id, change_code, contract_id, project_id, change_type, amount, reason, status,
   apply_by, apply_time, approve_by, approve_time)
SELECT 1, 'BG2026-001', 1, 1, 'ADD', 150000.00,
       '业主新增单点登录与移动端签批模块，属原合同范围外新增功能', 'APPROVED',
       66, '2026-08-20 10:00:00', 1, '2026-08-22 15:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_change WHERE change_id = 1);

INSERT INTO rdm_contract_change
  (change_id, change_code, contract_id, project_id, change_type, amount, reason, status,
   apply_by, apply_time)
SELECT 2, 'BG2026-002', 2, 2, 'ADD', 80000.00,
       '离线缓存与消息推送能力升级，待商务确认', 'APPROVING',
       1, '2026-10-28 09:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_change WHERE change_id = 2);

-- 生效结果落库（等价于审批通过时服务里做的事，顺序不能乱）
-- 1) 先把还没记录原值的合同钉住 base_amount
UPDATE rdm_contract SET base_amount = amount WHERE base_amount IS NULL OR base_amount = 0;

-- 2) 变更额永远从已生效变更单重算，不从旧值累加
UPDATE rdm_contract c
SET c.change_amount = IFNULL((SELECT SUM(ch.amount) FROM rdm_contract_change ch
                              WHERE ch.contract_id = c.contract_id AND ch.status = 'APPROVED'), 0);

-- 3) 合同额 = 原值 + 变更额
UPDATE rdm_contract SET amount = base_amount + change_amount WHERE base_amount IS NOT NULL AND base_amount > 0;

-- 4) 项目级变更额 = 该项目全部已生效变更之和（提成与毛利都读这个字段）
UPDATE rdm_project p
SET p.change_amount = IFNULL((SELECT SUM(ch.amount) FROM rdm_contract_change ch
                              WHERE ch.project_id = p.project_id AND ch.status = 'APPROVED'), 0);

-- ---------------------------------------------------------------------
-- 6. 种子：付款单（一条已付并入成本、一条审批中）
-- ---------------------------------------------------------------------
INSERT INTO rdm_payment
  (payment_id, payment_code, contract_id, project_id, apply_amount, approve_amount, pay_date,
   subject_id, invoice_no, status, remark, apply_by, apply_time, approve_by, approve_time)
SELECT 1, 'FK2026-001', 4, 1, 200000.00, 200000.00, '2026-09-15',
       13, 'FP-S-2026-0311', 'PAID', '外包开发一期里程碑款', 66, '2026-09-10 11:00:00', 1, '2026-09-12 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_payment WHERE payment_id = 1);

INSERT INTO rdm_payment
  (payment_id, payment_code, contract_id, project_id, apply_amount, invoice_no, status, remark, apply_by, apply_time)
SELECT 2, 'FK2026-002', 4, 1, 100000.00, NULL, 'APPROVING', '外包开发二期里程碑款', 66, '2026-11-01 14:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_payment WHERE payment_id = 2);

-- 已付的进成本流水（accrual_key 幂等，重复执行不会多记一笔）
INSERT INTO rdm_cost_ledger
  (project_id, subject_id, amount, qty, unit_price, source_type, source_id, occur_date,
   biz_period, accrual_key, status, remark, create_by)
SELECT p.project_id, p.subject_id, p.approve_amount, 1, p.approve_amount, 'SUBCONTRACT', p.payment_id,
       p.pay_date, DATE_FORMAT(p.pay_date, '%Y-%m'), CONCAT('PAY:', p.payment_id), 'NORMAL',
       '分包付款入成本', 1
FROM rdm_payment p
WHERE p.status = 'PAID' AND p.approve_amount > 0
  AND NOT EXISTS (SELECT 1 FROM rdm_cost_ledger l WHERE l.accrual_key = CONCAT('PAY:', p.payment_id));

UPDATE rdm_payment p
SET p.ledger_id = (SELECT l.ledger_id FROM rdm_cost_ledger l WHERE l.accrual_key = CONCAT('PAY:', p.payment_id) LIMIT 1)
WHERE p.ledger_id IS NULL;

-- ---------------------------------------------------------------------
-- 验证
-- ---------------------------------------------------------------------
SELECT c.contract_id, c.contract_code, c.contract_type, c.amount, c.change_amount, c.retention_rate
FROM rdm_contract c ORDER BY c.contract_id;
SELECT p.project_id, p.contract_amount, p.change_amount,
       p.contract_amount + p.change_amount AS revenue
FROM rdm_project p ORDER BY p.project_id;
SELECT '变更' AS kind, status, COUNT(*) n, SUM(amount) amt FROM rdm_contract_change GROUP BY status
UNION ALL
SELECT '付款', status, COUNT(*), SUM(IFNULL(approve_amount, apply_amount)) FROM rdm_payment GROUP BY status;
SELECT ledger_id, project_id, subject_id, amount, source_type, accrual_key FROM rdm_cost_ledger WHERE source_type = 'SUBCONTRACT';

-- ---------------------------------------------------------------------
-- 回滚：
-- DELETE FROM rdm_cost_ledger WHERE source_type = 'SUBCONTRACT';
-- DROP TABLE IF EXISTS rdm_payment, rdm_contract_change;
-- ALTRE TABLE 回滚略（两列保留无副作用）
-- ---------------------------------------------------------------------
