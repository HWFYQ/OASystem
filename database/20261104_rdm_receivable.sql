-- =====================================================================
-- 应收 · 开票 · 回款核销（RD 业务财务底座）
-- 日期：2026-11-04
--
-- 为什么需要这一层：
--   原来"回款"直接记在 rdm_fund 资金流水上，等于把"客户欠我多少"和
--   "我实际收到多少钱"混成一笔。结果是：没开票也敢确认收入、一笔回款
--   不知道冲的是哪张应收、逾期多久没人知道、提成释放比例只能拍脑袋。
--
-- 这一层把三件事分开：
--   应收单（right）= 客户欠我的，有到期日，能算账龄
--   发票（invoice）= 我开出去的，受应收额度约束，价税分离
--   核销（writeoff）= 收到的钱冲哪张应收，多对多，可部分冲
--
-- 全部语句可重复执行。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. 应收单
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_receivable (
  receivable_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  receivable_code VARCHAR(40) NOT NULL COMMENT '应收单号 YS2026-001',
  contract_id     BIGINT DEFAULT NULL,
  project_id      BIGINT NOT NULL,
  fund_id         BIGINT DEFAULT NULL COMMENT '来源收款计划 rdm_fund，一计划一应收',
  receivable_type VARCHAR(20) NOT NULL DEFAULT 'MILESTONE' COMMENT 'ADVANCE预付/MILESTONE进度/SETTLE结算/FINAL尾款/RETENTION质保金',
  amount          DECIMAL(14,2) NOT NULL COMMENT '含税金额',
  tax_rate        DECIMAL(5,4) NOT NULL DEFAULT 0.0600 COMMENT '税率：软件服务 6%',
  amount_excl_tax DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '不含税金额',
  tax_amount      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '税额',
  invoiced_amount DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '已开票金额（含税）',
  received_amount DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '已核销回款',
  bill_date       DATE DEFAULT NULL COMMENT '应收确认日',
  due_date        DATE NOT NULL COMMENT '到期日，账龄与逾期都基于它',
  status          VARCHAR(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/PARTIAL/SETTLED/BAD_DEBT/CANCELLED',
  remark          VARCHAR(300) DEFAULT NULL,
  create_by       BIGINT DEFAULT NULL,
  create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_receivable_code (receivable_code),
  UNIQUE KEY uk_receivable_fund (fund_id),
  KEY idx_receivable_project (project_id, status),
  KEY idx_receivable_due (due_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='应收单';

-- ---------------------------------------------------------------------
-- 2. 销项发票
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_invoice (
  invoice_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  invoice_no     VARCHAR(40) NOT NULL COMMENT '发票号',
  invoice_type   VARCHAR(20) NOT NULL DEFAULT 'SPECIAL' COMMENT 'SPECIAL专票/NORMAL普票',
  contract_id    BIGINT DEFAULT NULL,
  project_id     BIGINT NOT NULL,
  amount         DECIMAL(14,2) NOT NULL COMMENT '价税合计',
  tax_rate       DECIMAL(5,4) NOT NULL DEFAULT 0.0600,
  amount_excl_tax DECIMAL(14,2) NOT NULL DEFAULT 0,
  tax_amount     DECIMAL(14,2) NOT NULL DEFAULT 0,
  invoice_date   DATE NOT NULL,
  buyer_name     VARCHAR(200) DEFAULT NULL COMMENT '购方名称',
  status         VARCHAR(20) NOT NULL DEFAULT 'ISSUED' COMMENT 'DRAFT/ISSUED/VOID',
  void_reason    VARCHAR(200) DEFAULT NULL,
  void_time      DATETIME DEFAULT NULL,
  create_by      BIGINT DEFAULT NULL,
  create_time    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_invoice_no (invoice_no),
  KEY idx_invoice_project (project_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='销项发票';

-- ---------------------------------------------------------------------
-- 3. 开票明细（一张发票可合并多张应收）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_invoice_item (
  item_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  invoice_id    BIGINT NOT NULL,
  receivable_id BIGINT NOT NULL,
  amount        DECIMAL(14,2) NOT NULL COMMENT '本次开票金额（含税）',
  UNIQUE KEY uk_invoice_item (invoice_id, receivable_id),
  KEY idx_invoice_item_recv (receivable_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='发票-应收开票明细';

-- ---------------------------------------------------------------------
-- 4. 回款核销（多对多，可部分核销）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_receipt_writeoff (
  writeoff_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  fund_id       BIGINT NOT NULL COMMENT '回款资金流水 rdm_fund',
  receivable_id BIGINT NOT NULL,
  amount        DECIMAL(14,2) NOT NULL,
  writeoff_date DATE NOT NULL,
  remark        VARCHAR(200) DEFAULT NULL,
  create_by     BIGINT DEFAULT NULL,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_writeoff_fund_recv (fund_id, receivable_id),
  KEY idx_writeoff_recv (receivable_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='回款核销明细';

-- ---------------------------------------------------------------------
-- 5. 坏账计提政策（按账龄分档）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_bad_debt_policy (
  policy_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  bucket_name    VARCHAR(20) NOT NULL COMMENT '账龄档名称',
  days_from      INT NOT NULL DEFAULT 0,
  days_to        INT DEFAULT NULL COMMENT 'NULL 表示无上限',
  provision_rate DECIMAL(5,4) NOT NULL DEFAULT 0 COMMENT '一般应收计提比例',
  retention_rate DECIMAL(5,4) DEFAULT NULL COMMENT '质保金计提比例，NULL 则用一般比例',
  sort_order     INT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='坏账计提政策';

INSERT INTO rdm_bad_debt_policy (bucket_name, days_from, days_to, provision_rate, retention_rate, sort_order)
SELECT * FROM (
  SELECT '未到期' AS b, -99999 AS f, -1 AS t, 0.0000 AS p, 0.0000 AS r, 1 AS s
  UNION ALL SELECT '1-30天', 1, 30, 0.0100, 0.0000, 2
  UNION ALL SELECT '31-60天', 31, 60, 0.0500, 0.0200, 3
  UNION ALL SELECT '61-90天', 61, 90, 0.1000, 0.0500, 4
  UNION ALL SELECT '91-180天', 91, 180, 0.3000, 0.1000, 5
  UNION ALL SELECT '180天以上', 181, NULL, 0.5000, 0.2000, 6
) t
WHERE NOT EXISTS (SELECT 1 FROM rdm_bad_debt_policy);

-- ---------------------------------------------------------------------
-- 6. 权限 + 菜单
-- ---------------------------------------------------------------------
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:receivable:read', '查看应收台账', 'rdm', '查看应收、发票、账龄与催收'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:receivable:read');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:receivable:manage', '应收开票与核销', 'rdm', '生成应收、开票、作废发票、回款核销'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:receivable:manage');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE ((p.permission_code = 'rdm:receivable:read' AND r.role_id IN (1, 14, 15, 16))
    OR (p.permission_code = 'rdm:receivable:manage' AND r.role_id IN (1, 14)))
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 121, '应收台账', 'Tickets', '/rdm/receivable', 100, 18, 2, 'C', '1', 'rdm:receivable:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 121);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 121)
WHERE role_id IN (1, 14, 15, 16) AND JSON_CONTAINS(menu_ids, '100') AND NOT JSON_CONTAINS(menu_ids, '121');

-- ---------------------------------------------------------------------
-- 7. 数据校准：让账龄有真实分布
--    项目2 进度款到期 10-20（逾期）、项目3 进度款到期 09-30（逾期更久）
-- ---------------------------------------------------------------------
UPDATE rdm_fund SET planned_date = '2026-10-20' WHERE fund_id = 6 AND planned_date > '2026-10-20';
UPDATE rdm_fund SET planned_date = '2026-09-30' WHERE fund_id = 9 AND planned_date > '2026-09-30';

-- ---------------------------------------------------------------------
-- 8. 从收款计划生成应收单（一计划一应收，fund_id 唯一保幂等）
-- ---------------------------------------------------------------------
INSERT INTO rdm_receivable
  (receivable_code, contract_id, project_id, fund_id, receivable_type, amount, tax_rate,
   amount_excl_tax, tax_amount, bill_date, due_date, status, remark, create_by)
SELECT CONCAT('YS', SUBSTRING(f.fund_code, 3)),
       f.contract_id, f.project_id, f.fund_id, f.fund_type, f.amount, 0.0600,
       ROUND(f.amount / 1.06, 2), f.amount - ROUND(f.amount / 1.06, 2),
       f.planned_date, f.planned_date, 'OPEN', '由收款计划生成', 1
FROM rdm_fund f
WHERE f.direction = 'IN'
  AND NOT EXISTS (SELECT 1 FROM rdm_receivable r WHERE r.fund_id = f.fund_id);

-- ---------------------------------------------------------------------
-- 9. 已收回款自动核销到对应应收
-- ---------------------------------------------------------------------
INSERT INTO rdm_receipt_writeoff (fund_id, receivable_id, amount, writeoff_date, remark, create_by)
SELECT f.fund_id, r.receivable_id, f.amount, IFNULL(f.actual_date, CURDATE()), '初始化自动核销', 1
FROM rdm_fund f
JOIN rdm_receivable r ON r.fund_id = f.fund_id
WHERE f.direction = 'IN' AND f.status = 'RECEIVED'
  AND NOT EXISTS (SELECT 1 FROM rdm_receipt_writeoff w
                  WHERE w.fund_id = f.fund_id AND w.receivable_id = r.receivable_id);

-- 回写已核销金额与状态
UPDATE rdm_receivable r
SET r.received_amount = (SELECT IFNULL(SUM(w.amount), 0) FROM rdm_receipt_writeoff w
                         WHERE w.receivable_id = r.receivable_id),
    r.status = CASE
      WHEN (SELECT IFNULL(SUM(w.amount), 0) FROM rdm_receipt_writeoff w WHERE w.receivable_id = r.receivable_id) <= 0 THEN 'OPEN'
      WHEN (SELECT IFNULL(SUM(w.amount), 0) FROM rdm_receipt_writeoff w WHERE w.receivable_id = r.receivable_id) >= r.amount THEN 'SETTLED'
      ELSE 'PARTIAL' END
WHERE r.status <> 'CANCELLED';

-- ---------------------------------------------------------------------
-- 10. 已回款部分补开发票（真实业务：不开票不收钱）
-- ---------------------------------------------------------------------
INSERT INTO rdm_invoice
  (invoice_no, invoice_type, contract_id, project_id, amount, tax_rate,
   amount_excl_tax, tax_amount, invoice_date, buyer_name, status, create_by)
SELECT CONCAT('FP2026-', LPAD(ROW_NUMBER() OVER (ORDER BY r.fund_id), 4, '0')),
       'SPECIAL', r.contract_id, r.project_id, r.received_amount, r.tax_rate,
       ROUND(r.received_amount / 1.06, 2), r.received_amount - ROUND(r.received_amount / 1.06, 2),
       IFNULL((SELECT f.actual_date FROM rdm_fund f WHERE f.fund_id = r.fund_id), CURDATE()),
       (SELECT CONCAT(p.project_name, '（业主）') FROM rdm_project p WHERE p.project_id = r.project_id),
       'ISSUED', 1
FROM rdm_receivable r
WHERE r.received_amount > 0
  AND NOT EXISTS (SELECT 1 FROM rdm_invoice LIMIT 1);

INSERT INTO rdm_invoice_item (invoice_id, receivable_id, amount)
SELECT i.invoice_id, r.receivable_id, r.received_amount
FROM rdm_receivable r
JOIN rdm_invoice i ON i.project_id = r.project_id AND i.amount = r.received_amount
WHERE r.received_amount > 0
  AND NOT EXISTS (SELECT 1 FROM rdm_invoice_item it
                  WHERE it.invoice_id = i.invoice_id AND it.receivable_id = r.receivable_id);

UPDATE rdm_receivable r
SET r.invoiced_amount = (SELECT IFNULL(SUM(it.amount), 0) FROM rdm_invoice_item it
                         JOIN rdm_invoice i ON i.invoice_id = it.invoice_id AND i.status = 'ISSUED'
                         WHERE it.receivable_id = r.receivable_id)
WHERE r.status <> 'CANCELLED';

-- ---------------------------------------------------------------------
-- 验证
-- ---------------------------------------------------------------------
SELECT COUNT(*) AS recv_cnt, SUM(amount) AS total, SUM(received_amount) AS received,
       SUM(amount - received_amount) AS outstanding FROM rdm_receivable;
SELECT COUNT(*) AS inv_cnt, SUM(amount) AS inv_total FROM rdm_invoice WHERE status = 'ISSUED';
SELECT r.project_id, r.receivable_type, r.amount, r.received_amount, r.due_date,
       DATEDIFF('2026-11-04', r.due_date) AS overdue_days, r.status
FROM rdm_receivable r ORDER BY r.due_date;

-- ---------------------------------------------------------------------
-- 回滚：
-- DELETE FROM aoa_role_permission WHERE permission_id IN
--   (SELECT permission_id FROM aoa_permission WHERE permission_code LIKE 'rdm:receivable%');
-- DELETE FROM aoa_permission WHERE permission_code LIKE 'rdm:receivable%';
-- DELETE FROM aoa_sys_menu WHERE menu_id = 121;
-- DROP TABLE IF EXISTS rdm_receipt_writeoff, rdm_invoice_item, rdm_invoice, rdm_receivable, rdm_bad_debt_policy;
-- ---------------------------------------------------------------------
