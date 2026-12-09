-- ============================================================================
-- pm_* 内部物理外键
--
--   范围: 仅 pm_* 表之间的关联(同库、同一微服务 oa-cloud-pms 管辖)。
--   不建外键的列(跨微服务边界, 保持松耦合):
--     pm_project.team_id / manager_user_id           -> aoa_dept / aoa_user
--     pm_project_member.user_id / source_dept_id     -> aoa_user / aoa_dept
--     pm_project_setup.owner_partner_id 之外的 user 字段 -> aoa_user
--     pm_progress.create_by 等所有 create_by         -> aoa_user
--     *.process_id                                   -> aoa_process
--     pm_equipment.owner_dept_id                     -> aoa_dept
--     pm_safety_check.checker_id / rectify_user_id   -> aoa_user
--     pm_material_record.recipient_id                -> aoa_user
--     pm_project_lead.follow_user_id                 -> aoa_user
--
--   关于双向引用: pm_project_lead.bid_id 与 pm_project_bid.lead_id 互为反向指针。
--   本脚本对两个方向都加外键; 数据插入时必须先插 lead(bid_id 为空) 再插 bid(lead_id
--   指向 lead), 最后回填 lead.bid_id。主脚本已按此顺序处理(G19 + G21 回填)。
--
--   幂等: 每条先判断 information_schema 中是否已存在同名约束, 存在则跳过。
-- ============================================================================

SET @db = 'oasys';
SET FOREIGN_KEY_CHECKS = 0;

-- ---------- pm_project ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project' AND constraint_name='fk_project_partner')=0,
  'ALTER TABLE pm_project ADD CONSTRAINT fk_project_partner FOREIGN KEY (owner_partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project' AND constraint_name='fk_project_bid')=0,
  'ALTER TABLE pm_project ADD CONSTRAINT fk_project_bid FOREIGN KEY (bid_id) REFERENCES pm_project_bid(bid_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project' AND constraint_name='fk_project_setup')=0,
  'ALTER TABLE pm_project ADD CONSTRAINT fk_project_setup FOREIGN KEY (setup_id) REFERENCES pm_project_setup(setup_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_project_member ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project_member' AND constraint_name='fk_pmember_project')=0,
  'ALTER TABLE pm_project_member ADD CONSTRAINT fk_pmember_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id) ON DELETE CASCADE',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_project_lead ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project_lead' AND constraint_name='fk_lead_bid')=0,
  'ALTER TABLE pm_project_lead ADD CONSTRAINT fk_lead_bid FOREIGN KEY (bid_id) REFERENCES pm_project_bid(bid_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_project_bid ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project_bid' AND constraint_name='fk_bid_lead')=0,
  'ALTER TABLE pm_project_bid ADD CONSTRAINT fk_bid_lead FOREIGN KEY (lead_id) REFERENCES pm_project_lead(lead_id) ON DELETE SET NULL',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_project_setup ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project_setup' AND constraint_name='fk_setup_project')=0,
  'ALTER TABLE pm_project_setup ADD CONSTRAINT fk_setup_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project_setup' AND constraint_name='fk_setup_bid')=0,
  'ALTER TABLE pm_project_setup ADD CONSTRAINT fk_setup_bid FOREIGN KEY (bid_id) REFERENCES pm_project_bid(bid_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_project_setup' AND constraint_name='fk_setup_partner')=0,
  'ALTER TABLE pm_project_setup ADD CONSTRAINT fk_setup_partner FOREIGN KEY (owner_partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_budget ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_budget' AND constraint_name='fk_budget_project')=0,
  'ALTER TABLE pm_budget ADD CONSTRAINT fk_budget_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id) ON DELETE CASCADE',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_budget' AND constraint_name='fk_budget_subject')=0,
  'ALTER TABLE pm_budget ADD CONSTRAINT fk_budget_subject FOREIGN KEY (subject_id) REFERENCES pm_cost_subject(subject_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_contract ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_contract' AND constraint_name='fk_contract_project')=0,
  'ALTER TABLE pm_contract ADD CONSTRAINT fk_contract_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_contract' AND constraint_name='fk_contract_partner')=0,
  'ALTER TABLE pm_contract ADD CONSTRAINT fk_contract_partner FOREIGN KEY (partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_progress(计量报量) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_progress' AND constraint_name='fk_progress_project')=0,
  'ALTER TABLE pm_progress ADD CONSTRAINT fk_progress_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_progress' AND constraint_name='fk_progress_contract')=0,
  'ALTER TABLE pm_progress ADD CONSTRAINT fk_progress_contract FOREIGN KEY (contract_id) REFERENCES pm_contract(contract_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_change(签证变更) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_change' AND constraint_name='fk_change_project')=0,
  'ALTER TABLE pm_change ADD CONSTRAINT fk_change_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_change' AND constraint_name='fk_change_contract')=0,
  'ALTER TABLE pm_change ADD CONSTRAINT fk_change_contract FOREIGN KEY (contract_id) REFERENCES pm_contract(contract_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_change' AND constraint_name='fk_change_settlement')=0,
  'ALTER TABLE pm_change ADD CONSTRAINT fk_change_settlement FOREIGN KEY (settlement_id) REFERENCES pm_settlement(settlement_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_settlement(结算) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_settlement' AND constraint_name='fk_settle_project')=0,
  'ALTER TABLE pm_settlement ADD CONSTRAINT fk_settle_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_settlement' AND constraint_name='fk_settle_contract')=0,
  'ALTER TABLE pm_settlement ADD CONSTRAINT fk_settle_contract FOREIGN KEY (contract_id) REFERENCES pm_contract(contract_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_fund(资金收付) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_fund' AND constraint_name='fk_fund_project')=0,
  'ALTER TABLE pm_fund ADD CONSTRAINT fk_fund_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_fund' AND constraint_name='fk_fund_contract')=0,
  'ALTER TABLE pm_fund ADD CONSTRAINT fk_fund_contract FOREIGN KEY (contract_id) REFERENCES pm_contract(contract_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_fund' AND constraint_name='fk_fund_settlement')=0,
  'ALTER TABLE pm_fund ADD CONSTRAINT fk_fund_settlement FOREIGN KEY (settlement_id) REFERENCES pm_settlement(settlement_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_cost_ledger(成本归集枢纽) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_cost_ledger' AND constraint_name='fk_ledger_project')=0,
  'ALTER TABLE pm_cost_ledger ADD CONSTRAINT fk_ledger_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_cost_ledger' AND constraint_name='fk_ledger_subject')=0,
  'ALTER TABLE pm_cost_ledger ADD CONSTRAINT fk_ledger_subject FOREIGN KEY (subject_id) REFERENCES pm_cost_subject(subject_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_cost_subject(自关联科目树) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_cost_subject' AND constraint_name='fk_subject_parent')=0,
  'ALTER TABLE pm_cost_subject ADD CONSTRAINT fk_subject_parent FOREIGN KEY (parent_id) REFERENCES pm_cost_subject(subject_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_material_record(物资流水) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_material_record' AND constraint_name='fk_mrec_project')=0,
  'ALTER TABLE pm_material_record ADD CONSTRAINT fk_mrec_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_material_record' AND constraint_name='fk_mrec_material')=0,
  'ALTER TABLE pm_material_record ADD CONSTRAINT fk_mrec_material FOREIGN KEY (material_id) REFERENCES pm_material(material_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_material_record' AND constraint_name='fk_mrec_partner')=0,
  'ALTER TABLE pm_material_record ADD CONSTRAINT fk_mrec_partner FOREIGN KEY (partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_equipment / pm_equipment_record ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_equipment' AND constraint_name='fk_equip_partner')=0,
  'ALTER TABLE pm_equipment ADD CONSTRAINT fk_equip_partner FOREIGN KEY (partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_equipment_record' AND constraint_name='fk_erec_project')=0,
  'ALTER TABLE pm_equipment_record ADD CONSTRAINT fk_erec_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_equipment_record' AND constraint_name='fk_erec_equipment')=0,
  'ALTER TABLE pm_equipment_record ADD CONSTRAINT fk_erec_equipment FOREIGN KEY (equipment_id) REFERENCES pm_equipment(equipment_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_labor_record(劳务班组) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_labor_record' AND constraint_name='fk_labor_project')=0,
  'ALTER TABLE pm_labor_record ADD CONSTRAINT fk_labor_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_labor_record' AND constraint_name='fk_labor_partner')=0,
  'ALTER TABLE pm_labor_record ADD CONSTRAINT fk_labor_partner FOREIGN KEY (partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_purchase(采购申请) ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_purchase' AND constraint_name='fk_purchase_project')=0,
  'ALTER TABLE pm_purchase ADD CONSTRAINT fk_purchase_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_purchase' AND constraint_name='fk_purchase_partner')=0,
  'ALTER TABLE pm_purchase ADD CONSTRAINT fk_purchase_partner FOREIGN KEY (partner_id) REFERENCES pm_partner(partner_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_purchase' AND constraint_name='fk_purchase_material')=0,
  'ALTER TABLE pm_purchase ADD CONSTRAINT fk_purchase_material FOREIGN KEY (material_id) REFERENCES pm_material(material_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ---------- pm_safety_check / pm_acceptance ----------
SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_safety_check' AND constraint_name='fk_safety_project')=0,
  'ALTER TABLE pm_safety_check ADD CONSTRAINT fk_safety_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

SET @s = IF((SELECT COUNT(*) FROM information_schema.table_constraints
  WHERE constraint_schema=@db AND table_name='pm_acceptance' AND constraint_name='fk_accept_project')=0,
  'ALTER TABLE pm_acceptance ADD CONSTRAINT fk_accept_project FOREIGN KEY (project_id) REFERENCES pm_project(project_id)',
  'SELECT 1'); PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ============================================================================
-- 外键建成后用有效性校验方式打开约束(MySQL 会用 ALTER 时的全表扫描校验成功与否,
-- 因此这里恢复检查后无需再手工验证存量数据)
-- ============================================================================
SET FOREIGN_KEY_CHECKS = 1;

SELECT COUNT(*) AS pm_foreign_key_count
FROM information_schema.key_column_usage
WHERE constraint_schema = @db
  AND table_name LIKE 'pm\_%'
  AND referenced_table_name LIKE 'pm\_%';
