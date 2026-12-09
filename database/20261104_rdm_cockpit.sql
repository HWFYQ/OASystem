-- =====================================================================
-- 经营驾驶舱：菜单与权限
-- 日期：2026-11-04
--
-- 驾驶舱不建新表。所有指标从 rdm_project / rdm_contract / rdm_receivable /
-- rdm_cost_ledger / rdm_payment / rdm_commission_pool / rdm_retention 现算。
-- 建汇总表看起来更快，但一旦有人绕过接口改数，看板就会和明细永久对不上，
-- 而看板一旦不可信就没人看了。
-- =====================================================================

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:cockpit:read', '经营驾驶舱查看', 'rdm', '查看公司级收入成本回款与项目健康度'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:cockpit:read');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE p.permission_code = 'rdm:cockpit:read'
  AND r.role_id IN (1, 14, 15, 16)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 124, '经营驾驶舱', 'DataLine', '/rdm/cockpit', 100, 13, 2, 'C', '1', 'rdm:cockpit:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 124);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 124)
WHERE role_id IN (1, 14, 15, 16) AND JSON_CONTAINS(menu_ids, '100') AND NOT JSON_CONTAINS(menu_ids, '124');

-- ---------------------------------------------------------------------
-- 验证：口径自检。这几个数字必须和明细一致，否则看板就是假的。
-- ---------------------------------------------------------------------
SELECT '在手合同' AS item, IFNULL(SUM(contract_amount + change_amount), 0) AS val FROM rdm_project
UNION ALL
SELECT '已确认收入', IFNULL(SUM(amount), 0) FROM rdm_receivable WHERE status <> 'CANCELLED'
UNION ALL
SELECT '已回款', IFNULL(SUM(received_amount), 0) FROM rdm_receivable WHERE status <> 'CANCELLED'
UNION ALL
SELECT '已发生成本', IFNULL(SUM(amount), 0) FROM rdm_cost_ledger WHERE status = 'NORMAL'
UNION ALL
SELECT '逾期未收', IFNULL(SUM(amount - received_amount), 0) FROM rdm_receivable
       WHERE status <> 'CANCELLED' AND due_date < CURDATE() AND amount > received_amount;

SELECT role_id, JSON_CONTAINS(menu_ids, '124') AS has_cockpit FROM aoa_role_ WHERE role_id IN (1, 14, 15, 16);
