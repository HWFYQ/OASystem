-- =====================================================================
-- 项目提成 → 薪资（B3）
-- 日期：2026-11-03
--
-- 业务链路：
--   项目毛利 → 提成池（阶梯）→ 个人分配（角色权重 + 工时）→ 审批
--   → 按回款率释放 → 写入工资条项目提成项
--
-- 三条硬口径：
--   1) 提成基数 = 合同额 + 变更 - 实际成本（毛利），负毛利池金额为 0，绝不发负提成；
--   2) 提成池算出来不等于能发——按回款率释放，质保金留存 10%，回款不到账不发钱；
--   3) 工资项幂等：biz_key 唯一，重复发放不会重复加钱；工资条已发布则锁定。
--
-- 全部语句可重复执行（幂等）。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. 提成规则
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_commission_rule (
  rule_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  rule_name      VARCHAR(100) NOT NULL,
  base_type      VARCHAR(20) NOT NULL DEFAULT 'GROSS_PROFIT' COMMENT 'GROSS_PROFIT毛利/RECEIPT回款/REVENUE收入',
  tiers_json     JSON NOT NULL COMMENT '阶梯：[{"lte":200000,"rate":0.05},{"lte":null,"rate":0.10}]，lte=null 表示无上限档',
  release_json   JSON DEFAULT NULL COMMENT '释放：{"warranty":0.1} 质保留存比例，其余按回款率释放',
  role_weight_json JSON DEFAULT NULL COMMENT '分配：{"PM":0.4,"PRODUCT":0.2,"MEMBER":0.4}',
  min_hours      DECIMAL(10,1) NOT NULL DEFAULT 4 COMMENT '成员参与门槛工时（不足不分）',
  min_hours_ratio DECIMAL(5,4) NOT NULL DEFAULT 0.05 COMMENT '或占项目总工时比例，二者取大',
  single_cap     DECIMAL(5,4) NOT NULL DEFAULT 0.30 COMMENT '单人合计占比上限，防一人吃两份',
  effective_from DATE DEFAULT NULL,
  effective_to   DATE DEFAULT NULL,
  status         TINYINT NOT NULL DEFAULT 1 COMMENT '1启用 0停用',
  remark         VARCHAR(200) DEFAULT NULL,
  create_by      BIGINT DEFAULT NULL,
  create_time    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目提成规则';

-- ---------------------------------------------------------------------
-- 2. 提成池（一个项目一个期间一条）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_commission_pool (
  pool_id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id       BIGINT NOT NULL,
  rule_id          BIGINT NOT NULL,
  calc_period      VARCHAR(7) NOT NULL COMMENT '计提期间 yyyy-MM',
  revenue          DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '合同额+变更',
  actual_cost      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '实际成本',
  base_amount      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '提成基数（毛利）',
  tier_rate        DECIMAL(6,4) NOT NULL DEFAULT 0 COMMENT '命中的阶梯比例',
  pool_amount      DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '池金额',
  receivable_ratio DECIMAL(6,4) NOT NULL DEFAULT 0 COMMENT '回款率',
  released_amount  DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '本次可释放金额',
  negative_flag    TINYINT NOT NULL DEFAULT 0 COMMENT '1=负毛利，池金额强制为0',
  status           VARCHAR(20) NOT NULL DEFAULT 'CALC' COMMENT 'CALC/APPROVING/APPROVED/PAID/CANCELLED',
  version          INT NOT NULL DEFAULT 1,
  approve_by       BIGINT DEFAULT NULL,
  approve_time     DATETIME DEFAULT NULL,
  remark           VARCHAR(300) DEFAULT NULL,
  create_by        BIGINT DEFAULT NULL,
  create_time      DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time      DATETIME DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_pool_project_period (project_id, calc_period),
  KEY idx_pool_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目提成池';

-- ---------------------------------------------------------------------
-- 3. 个人分配
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS rdm_commission_alloc (
  alloc_id        BIGINT AUTO_INCREMENT PRIMARY KEY,
  pool_id         BIGINT NOT NULL,
  user_id         BIGINT NOT NULL,
  user_name       VARCHAR(50) DEFAULT NULL COMMENT '冗余，便于工资项展示',
  role_type       VARCHAR(20) NOT NULL COMMENT 'PM/PRODUCT/MEMBER',
  weight          DECIMAL(6,4) NOT NULL DEFAULT 0 COMMENT '分配权重',
  base_hours      DECIMAL(10,1) NOT NULL DEFAULT 0 COMMENT '成员按工时的依据',
  amount          DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '应发金额（池金额×权重）',
  released_amount DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '按回款实际可发',
  pay_period      VARCHAR(7) DEFAULT NULL COMMENT '发放期间 yyyy-MM',
  payslip_id      BIGINT DEFAULT NULL,
  payslip_item_id BIGINT DEFAULT NULL,
  status          VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PAID/REVERSED/WAIVED',
  remark          VARCHAR(200) DEFAULT NULL,
  create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_alloc_pool_user (pool_id, user_id),
  KEY idx_alloc_user (user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='项目提成个人分配';

-- ---------------------------------------------------------------------
-- 4. 工资项幂等键（跨服务发放的防重依据）
-- ---------------------------------------------------------------------
SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE aoa_payslip_item ADD COLUMN biz_key VARCHAR(80) DEFAULT NULL COMMENT ''幂等键，如 COMMISSION:alloc_id''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'aoa_payslip_item' AND column_name = 'biz_key');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE aoa_payslip_item ADD UNIQUE KEY uk_payslip_item_biz (biz_key)',
  'SELECT 1') FROM information_schema.statistics
  WHERE table_schema = DATABASE() AND table_name = 'aoa_payslip_item' AND index_name = 'uk_payslip_item_biz');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE aoa_payslip_item ADD COLUMN source_type VARCHAR(20) DEFAULT NULL COMMENT ''来源类型 RDM_COMMISSION''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'aoa_payslip_item' AND column_name = 'source_type');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = (SELECT IF(COUNT(*) = 0,
  'ALTER TABLE aoa_payslip_item ADD COLUMN source_id BIGINT DEFAULT NULL COMMENT ''来源单据ID''',
  'SELECT 1') FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'aoa_payslip_item' AND column_name = 'source_id');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------------------------------------------------------------------
-- 5. 权限码 + 菜单
-- ---------------------------------------------------------------------
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:commission:read', '查看项目提成', 'rdm', '查看项目提成池与分配明细'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:commission:read');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:commission:manage', '提成规则与计提', 'rdm', '维护提成规则、计提提成池、审批与发放'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:commission:manage');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE ((p.permission_code = 'rdm:commission:read' AND r.role_id IN (1, 14, 15, 16))
    OR (p.permission_code = 'rdm:commission:manage' AND r.role_id IN (1, 14)))
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 120, '项目提成', 'Wallet', '/rdm/commission', 100, 17, 2, 'C', '1', 'rdm:commission:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 120);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 120)
WHERE role_id IN (1, 14, 15) AND NOT JSON_CONTAINS(menu_ids, '120');

-- ---------------------------------------------------------------------
-- 6. 默认规则（按拍板口径）
--    毛利 ≤20万 5%，20~50万 8%，>50万 10%
--    PM 40% / 产品 20% / 成员 40%；质保留存 10%，其余按回款率释放
-- ---------------------------------------------------------------------
INSERT INTO rdm_commission_rule
  (rule_name, base_type, tiers_json, release_json, role_weight_json,
   min_hours, min_hours_ratio, single_cap, effective_from, status, remark, create_by)
SELECT '研发项目标准提成规则', 'GROSS_PROFIT',
  JSON_ARRAY(
    JSON_OBJECT('lte', 200000, 'rate', 0.05),
    JSON_OBJECT('lte', 500000, 'rate', 0.08),
    JSON_OBJECT('lte', NULL, 'rate', 0.10)
  ),
  JSON_OBJECT('warranty', 0.10),
  JSON_OBJECT('PM', 0.40, 'PRODUCT', 0.20, 'MEMBER', 0.40),
  4, 0.05, 0.30, '2026-01-01', 1,
  '毛利基数；PM40/产品20/成员40；质保留存10%，其余按回款率释放', 1
WHERE NOT EXISTS (SELECT 1 FROM rdm_commission_rule WHERE rule_name = '研发项目标准提成规则');

-- ---------------------------------------------------------------------
-- 验证
-- ---------------------------------------------------------------------
SELECT rule_id, rule_name, tiers_json, role_weight_json, release_json, status FROM rdm_commission_rule;
SELECT permission_code, permission_name FROM aoa_permission WHERE permission_code LIKE 'rdm:commission%';
SELECT menu_id, menu_name, menu_url FROM aoa_sys_menu WHERE menu_id = 120;

-- ---------------------------------------------------------------------
-- 回滚（谨慎）：
-- DELETE FROM aoa_role_permission WHERE permission_id IN
--   (SELECT permission_id FROM aoa_permission WHERE permission_code LIKE 'rdm:commission%');
-- DELETE FROM aoa_permission WHERE permission_code LIKE 'rdm:commission%';
-- DELETE FROM aoa_sys_menu WHERE menu_id = 120;
-- DROP TABLE IF EXISTS rdm_commission_alloc, rdm_commission_pool, rdm_commission_rule;
-- ALTER TABLE aoa_payslip_item DROP INDEX uk_payslip_item_biz,
--   DROP COLUMN biz_key, DROP COLUMN source_type, DROP COLUMN source_id;
-- ---------------------------------------------------------------------
