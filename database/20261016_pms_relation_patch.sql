-- ============================================================================
-- 补齐 20261016_pms_engineering_platform.sql 遗漏的表间关联字段
-- 幂等: 通过 information_schema 判断列是否存在, 可重复执行
-- ============================================================================

SET @db = 'oasys';

-- 1. pm_project 缺 setup_id: 项目与立项单之间仅靠 setup_code(字符串)关联, 补 ID 外键等价字段
SET @s = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=@db AND table_name='pm_project' AND column_name='setup_id') = 0,
  'ALTER TABLE pm_project ADD COLUMN setup_id BIGINT NULL COMMENT ''来源立项单 pm_project_setup.setup_id'' AFTER setup_code, ADD KEY idx_project_setup (setup_id)',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- 2. pm_progress 缺 contract_id: 计量报量必须对具体合同(多合同项目必须区分)
SET @s = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=@db AND table_name='pm_progress' AND column_name='contract_id') = 0,
  'ALTER TABLE pm_progress ADD COLUMN contract_id BIGINT NULL COMMENT ''计量对应的合同 pm_contract.contract_id'' AFTER project_id',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- 3. pm_fund 缺 settlement_id: 收付款要能追溯到结算单(付款核销的关键)
SET @s = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=@db AND table_name='pm_fund' AND column_name='settlement_id') = 0,
  'ALTER TABLE pm_fund ADD COLUMN settlement_id BIGINT NULL COMMENT ''关联结算单 pm_settlement.settlement_id'' AFTER contract_id',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- 4. pm_change 缺 settlement_id: 签证变更最终进入哪次结算要可追溯
SET @s = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=@db AND table_name='pm_change' AND column_name='settlement_id') = 0,
  'ALTER TABLE pm_change ADD COLUMN settlement_id BIGINT NULL COMMENT ''进入哪次结算 pm_settlement.settlement_id'' AFTER confirmed_date',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- 5. pm_project_member 缺 source_dept_id: 跨组借调成员的归属部门
SET @s = IF(
  (SELECT COUNT(*) FROM information_schema.columns
   WHERE table_schema=@db AND table_name='pm_project_member' AND column_name='source_dept_id') = 0,
  'ALTER TABLE pm_project_member ADD COLUMN source_dept_id BIGINT NULL COMMENT ''成员归属部门(跨组借调时用) aoa_dept.dept_id'' AFTER user_id',
  'SELECT 1');
PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;

-- ============================ 数据回填 ====================================

-- 项目 ← 立项单 (按立项单号回填)
UPDATE pm_project p
  JOIN pm_project_setup s ON s.setup_code = p.setup_code
SET p.setup_id = s.setup_id
WHERE p.setup_id IS NULL AND p.setup_code IS NOT NULL;

-- 项目 ← 立项单 (按来源投标兜底回填)
UPDATE pm_project p
  JOIN pm_project_setup s ON s.bid_id = p.bid_id AND p.bid_id IS NOT NULL
SET p.setup_id = s.setup_id
WHERE p.setup_id IS NULL;

-- 计量 ← 该项目下的收入(业主)合同
UPDATE pm_progress g
  JOIN pm_contract c ON c.project_id = g.project_id AND c.contract_type = 'OWNER'
SET g.contract_id = c.contract_id
WHERE g.contract_id IS NULL;

-- 项目成员 ← 归属部门取自用户主部门
UPDATE pm_project_member m
  JOIN aoa_user u ON u.user_id = m.user_id
SET m.source_dept_id = u.dept_id
WHERE m.source_dept_id IS NULL;

-- ============================ 校验输出 ====================================
SELECT 'pm_project.setup_id' item, COUNT(*) filled FROM pm_project WHERE setup_id IS NOT NULL
UNION ALL SELECT 'pm_progress.contract_id', COUNT(*) FROM pm_progress WHERE contract_id IS NOT NULL
UNION ALL SELECT 'pm_project_member.source_dept_id', COUNT(*) FROM pm_project_member WHERE source_dept_id IS NOT NULL;
