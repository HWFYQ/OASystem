-- =====================================================================
-- 项目结项决算
-- 日期：2026-11-04
--
-- 为什么需要这张表：
--   现在项目点"结项"只是把 status 改成 CLOSED，账面一行没变 ——
--   结项之后成本还能记、应收还能建、提成还能发，所谓"结项"只是个标签。
--
--   决算做的事情是把项目一生的账一次性拍成快照：
--   终版收入、终版成本（人工/分包/其他分开）、毛利、质保金、
--   应收余额、应付余额、提成终版与已发差额。
--   批准之后这些数字冻结，后续任何成本/应收写入都会被拒绝。
--
-- 同时把质保金从"合同里的一句话"变成台账：
--   应收质保（业主压着我的）和应付质保（我压着供应商的）分开记，
--   各自带到期日，到期才能释放。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. 决算单
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_project_settlement (
  settlement_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  settlement_code VARCHAR(40) NOT NULL COMMENT '决算单号 JS2026-001',
  project_id      BIGINT NOT NULL,

  /* 收入侧 */
  revenue_contract DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '合同原值',
  revenue_change   DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '已生效变更',
  revenue_final    DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '终版收入',

  /* 成本侧，按来源拆开，否则看不出钱花在哪 */
  cost_labor       DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '人工',
  cost_subcontract DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '分包/采购',
  cost_other       DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '其他',
  cost_final       DECIMAL(14,2) NOT NULL DEFAULT 0,
  budget_cost      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '目标成本，用来算超支',
  cost_variance    DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '实际-预算，正数为超支',

  /* 毛利 */
  gross_profit    DECIMAL(14,2) NOT NULL DEFAULT 0,
  gross_rate      DECIMAL(8,4)  NOT NULL DEFAULT 0,

  /* 应收 / 应付 */
  receivable_total    DECIMAL(14,2) NOT NULL DEFAULT 0,
  received_total      DECIMAL(14,2) NOT NULL DEFAULT 0,
  receivable_balance  DECIMAL(14,2) NOT NULL DEFAULT 0,
  payable_total       DECIMAL(14,2) NOT NULL DEFAULT 0,
  paid_total          DECIMAL(14,2) NOT NULL DEFAULT 0,
  payable_balance     DECIMAL(14,2) NOT NULL DEFAULT 0,

  /* 质保金 */
  retention_receivable DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '应收质保（业主压款）',
  retention_payable    DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '应付质保（压供应商）',

  /* 提成 */
  commission_final DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '按终版毛利重算的池',
  commission_paid  DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '已计提已发',
  commission_diff  DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '差额，正数补发负数追回',

  check_json   JSON DEFAULT NULL COMMENT '结项预检明细快照',
  status       VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED',
  settle_by    BIGINT DEFAULT NULL,
  settle_time  DATETIME DEFAULT NULL,
  approve_by   BIGINT DEFAULT NULL,
  approve_time DATETIME DEFAULT NULL,
  reject_reason VARCHAR(300) DEFAULT NULL,
  remark       VARCHAR(500) DEFAULT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_settle_code (settlement_code),
  KEY idx_settle_project (project_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目结项决算单';

-- ---------------------------------------------------------------------
-- 2. 质保金台账
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_retention (
  retention_id  BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id    BIGINT NOT NULL,
  contract_id   BIGINT DEFAULT NULL,
  settlement_id BIGINT DEFAULT NULL COMMENT '决算批准时生成，便于追溯',
  direction     VARCHAR(10) NOT NULL COMMENT 'RECEIVE 应收质保 / PAY 应付质保',
  partner_name  VARCHAR(200) DEFAULT NULL,
  amount        DECIMAL(14,2) NOT NULL DEFAULT 0,
  base_amount   DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '计提基数（合同额或应收额）',
  rate          DECIMAL(6,4)  NOT NULL DEFAULT 0,
  due_date      DATE DEFAULT NULL COMMENT '质保到期日，到期才可释放',
  status        VARCHAR(20) NOT NULL DEFAULT 'HOLD' COMMENT 'HOLD/RELEASED/LOST/VOID',
  release_date  DATE DEFAULT NULL,
  remark        VARCHAR(300) DEFAULT NULL,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_ret_project (project_id, status),
  KEY idx_ret_due (due_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='质保金台账';

-- ---------------------------------------------------------------------
-- 3. 权限 + 菜单
-- ---------------------------------------------------------------------
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:settlement:read', '项目决算查看', 'rdm', '查看结项决算单与质保金台账'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:settlement:read');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:settlement:manage', '项目决算编制', 'rdm', '发起结项决算、提交审批、维护质保金'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:settlement:manage');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:settlement:approve', '项目决算审批', 'rdm', '批准决算并冻结项目账面'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:settlement:approve');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE p.permission_code LIKE 'rdm:settlement:%'
  AND (r.role_id = 1
       OR (r.role_id IN (14, 15, 16) AND p.permission_code = 'rdm:settlement:read')
       OR (r.role_id IN (14, 15) AND p.permission_code = 'rdm:settlement:manage')
       OR (r.role_id = 14 AND p.permission_code = 'rdm:settlement:approve'))
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 123, '项目决算', 'Finished', '/rdm/settlement', 100, 20, 2, 'C', '1', 'rdm:settlement:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 123);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 123)
WHERE role_id IN (1, 14, 15, 16) AND JSON_CONTAINS(menu_ids, '100') AND NOT JSON_CONTAINS(menu_ids, '123');

-- ---------------------------------------------------------------------
-- 4. 种子：项目1 的决算单（草稿，数字按当前账面拼出来）
-- ---------------------------------------------------------------------
INSERT INTO rdm_project_settlement
  (settlement_code, project_id, revenue_contract, revenue_change, revenue_final,
   cost_labor, cost_subcontract, cost_other, cost_final, budget_cost, cost_variance,
   gross_profit, gross_rate, receivable_total, received_total, receivable_balance,
   payable_total, paid_total, payable_balance,
   retention_receivable, retention_payable,
   commission_final, commission_paid, commission_diff, status, remark)
SELECT 'JS2026-001', 1, p.contract_amount, p.change_amount, p.contract_amount + p.change_amount,
       IFNULL(c.labor, 0), IFNULL(c.subcontract, 0), IFNULL(c.other, 0), IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0),
       p.target_cost_total,
       (IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0)) - p.target_cost_total,
       (p.contract_amount + p.change_amount) - (IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0)),
       ROUND(((p.contract_amount + p.change_amount) - (IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0)))
             / NULLIF(p.contract_amount + p.change_amount, 0), 4),
       IFNULL(r.total, 0), IFNULL(r.received, 0), IFNULL(r.total, 0) - IFNULL(r.received, 0),
       IFNULL(sb.total, 0), IFNULL(sb.paid, 0), IFNULL(sb.total, 0) - IFNULL(sb.paid, 0),
       IFNULL(r.retention, 0), IFNULL(sb.retention, 0),
       ROUND(GREATEST((p.contract_amount + p.change_amount) - (IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0)), 0)
             * CASE WHEN (p.contract_amount + p.change_amount) - (IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0)) > 500000 THEN 0.10
                    WHEN (p.contract_amount + p.change_amount) - (IFNULL(c.labor, 0) + IFNULL(c.subcontract, 0) + IFNULL(c.other, 0)) > 200000 THEN 0.08
                    ELSE 0.05 END, 2),
       IFNULL((SELECT SUM(released_amount) FROM rdm_commission_pool cp WHERE cp.project_id = p.project_id), 0),
       0, 'DRAFT', '首次结项决算，待财务复核'
FROM rdm_project p
LEFT JOIN (
  SELECT project_id,
         SUM(CASE WHEN subject_id IN (1,2,3,4) THEN amount ELSE 0 END) AS labor,
         SUM(CASE WHEN source_type = 'SUBCONTRACT' OR subject_id IN (12,13,14) THEN amount ELSE 0 END) AS subcontract,
         SUM(CASE WHEN subject_id NOT IN (1,2,3,4,12,13,14) AND IFNULL(source_type,'') <> 'SUBCONTRACT' THEN amount ELSE 0 END) AS other
  FROM rdm_cost_ledger WHERE status = 'NORMAL' GROUP BY project_id
) c ON c.project_id = p.project_id
LEFT JOIN (
  SELECT project_id, SUM(amount) AS total, SUM(received_amount) AS received,
         SUM(CASE WHEN receivable_type = 'RETENTION' THEN amount ELSE 0 END) AS retention
  FROM rdm_receivable WHERE status <> 'CANCELLED' GROUP BY project_id
) r ON r.project_id = p.project_id
LEFT JOIN (
  SELECT project_id, SUM(amount) AS total,
         SUM(IFNULL((SELECT SUM(IFNULL(pay.approve_amount, pay.apply_amount)) FROM rdm_payment pay
                     WHERE pay.contract_id = c2.contract_id AND pay.status = 'PAID'), 0)) AS paid,
         SUM(amount * retention_rate) AS retention
  FROM rdm_contract c2 WHERE contract_type IN ('SUBCONTRACT','PURCHASE','LEASE') GROUP BY project_id
) sb ON sb.project_id = p.project_id
WHERE p.project_id = 1
  AND NOT EXISTS (SELECT 1 FROM rdm_project_settlement WHERE settlement_code = 'JS2026-001');

UPDATE rdm_project_settlement
SET commission_diff = commission_final - commission_paid
WHERE settlement_code = 'JS2026-001';

-- ---------------------------------------------------------------------
-- 验证
-- ---------------------------------------------------------------------
SELECT settlement_id, settlement_code, project_id, revenue_final, cost_labor, cost_subcontract,
       cost_other, cost_final, budget_cost, cost_variance, gross_profit, gross_rate,
       receivable_balance, payable_balance, retention_receivable, retention_payable,
       commission_final, commission_paid, commission_diff, status
FROM rdm_project_settlement;

SELECT '成本合计校验' AS chk, p.project_id,
       IFNULL((SELECT SUM(amount) FROM rdm_cost_ledger WHERE project_id = p.project_id AND status = 'NORMAL'), 0) AS ledger_total,
       s.cost_final
FROM rdm_project p JOIN rdm_project_settlement s ON s.project_id = p.project_id
WHERE s.settlement_code = 'JS2026-001';

-- ---------------------------------------------------------------------
-- 回滚：
-- DROP TABLE IF EXISTS rdm_retention, rdm_project_settlement;
-- ---------------------------------------------------------------------
