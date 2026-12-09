-- =====================================================================
-- 20261018 项目立项表单对齐 RuoYi 版式: 立项单扩展字段
-- 项目分类 / 所属项目集 / 关联合同
-- 可重复执行
-- =====================================================================
USE oasys;

SET @c1 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE table_schema = 'oasys' AND table_name = 'rdm_project_setup' AND column_name = 'project_category');
SET @d1 = IF(@c1 = 0,
  'ALTER TABLE rdm_project_setup ADD COLUMN project_category VARCHAR(50) NULL COMMENT ''项目分类'' AFTER project_type',
  'SELECT 1');
PREPARE p1 FROM @d1; EXECUTE p1; DEALLOCATE PREPARE p1;

SET @c2 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE table_schema = 'oasys' AND table_name = 'rdm_project_setup' AND column_name = 'portfolio_id');
SET @d2 = IF(@c2 = 0,
  'ALTER TABLE rdm_project_setup ADD COLUMN portfolio_id VARCHAR(50) NULL COMMENT ''所属项目集'' AFTER project_category',
  'SELECT 1');
PREPARE p2 FROM @d2; EXECUTE p2; DEALLOCATE PREPARE p2;

SET @c3 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE table_schema = 'oasys' AND table_name = 'rdm_project_setup' AND column_name = 'contract_id');
SET @d3 = IF(@c3 = 0,
  'ALTER TABLE rdm_project_setup ADD COLUMN contract_id BIGINT NULL COMMENT ''关联合同 rdm_contract'' AFTER portfolio_id',
  'SELECT 1');
PREPARE p3 FROM @d3; EXECUTE p3; DEALLOCATE PREPARE p3;
