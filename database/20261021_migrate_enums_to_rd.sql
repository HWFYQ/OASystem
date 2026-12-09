-- =====================================================================
-- 枚举值迁移：房建工程术语 → 软件研发术语（2026-10-21）
--
-- RdmMasterService.options() 里的三个字典已改，库里的存量数据要跟着换，
-- 否则下拉筛选按新枚举值查不到任何记录（字典是数据源，不是装饰）。
--
--   partnerTypes   OWNER(业主/建设单位) → CUSTOMER(客户/甲方)
--   contractTypes  OWNER(收入合同)      → SOFTWARE(软件开发合同)
--   fundTypes      PROGRESS(进度款)     → MILESTONE(里程碑款) / FINAL(验收尾款)
--                  BOND(保证金/保函)    → 直接废弃（没有存量）
-- 幂等：全部带原值条件，重跑无副作用。
-- =====================================================================
USE oasys;

-- ---------- 1) 客户类型 ----------
UPDATE rdm_partner SET partner_type = 'CUSTOMER' WHERE partner_type = 'OWNER';

-- ---------- 2) 合同类型 ----------
UPDATE rdm_contract SET contract_type = 'SOFTWARE' WHERE contract_type IN ('OWNER', 'SUBCONTRACT', 'PURCHASE');
UPDATE rdm_contract SET contract_type = 'SALE'     WHERE contract_type = 'LEASE';

-- ---------- 3) 资金类型 ----------
-- 阶段款（需求评审 / 双端内测 / POC）→ 里程碑款
UPDATE rdm_fund SET fund_type = 'MILESTONE'
WHERE fund_type = 'PROGRESS'
  AND fund_code IN ('ZJ2026-002', 'ZJ2026-006', 'ZJ2026-009');
-- 验收款（上线验收 / 上架验收 / 全量上线）→ 验收尾款
UPDATE rdm_fund SET fund_type = 'FINAL'
WHERE fund_type = 'PROGRESS'
  AND fund_code IN ('ZJ2026-003', 'ZJ2026-007', 'ZJ2026-010');
-- 结算款 → 验收尾款（工程说法，研发里没有"结算"这个环节）
UPDATE rdm_fund SET fund_type = 'FINAL' WHERE fund_type = 'SETTLE';
-- 保证金/保函：改为里程碑款兜底，避免下拉里出现字典没有的值
UPDATE rdm_fund SET fund_type = 'MILESTONE' WHERE fund_type = 'BOND';

-- ---------- 4) 校验 ----------
SELECT '--- 客户类型（应全为 CUSTOMER）---' AS t;
SELECT partner_type, COUNT(*) 数量 FROM rdm_partner GROUP BY partner_type;

SELECT '--- 合同类型 ---' AS t;
SELECT contract_type, COUNT(*) 数量 FROM rdm_contract GROUP BY contract_type;

SELECT '--- 资金类型（应只剩 ADVANCE/MILESTONE/FINAL/RETENTION）---' AS t;
SELECT fund_type, COUNT(*) 数量 FROM rdm_fund GROUP BY fund_type;

SELECT '--- 客户清单 ---' AS t;
SELECT partner_code 编号, partner_name 名称, partner_type 类型 FROM rdm_partner ORDER BY partner_id;

SELECT '--- 遗留旧值检查（应为空）---' AS t;
SELECT 'rdm_partner 残留' 项, COUNT(*) 条数 FROM rdm_partner WHERE partner_type NOT IN ('CUSTOMER','SUPPLIER','OUTSOURCE','PARTNER')
UNION ALL SELECT 'rdm_contract 残留', COUNT(*) FROM rdm_contract WHERE contract_type NOT IN ('SOFTWARE','SALE','MAINTENANCE','OUTSOURCE')
UNION ALL SELECT 'rdm_fund 残留',    COUNT(*) FROM rdm_fund    WHERE fund_type    NOT IN ('ADVANCE','MILESTONE','FINAL','RETENTION');
