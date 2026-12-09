-- =====================================================================
-- 删除 3 张纯工程表（2026-10-21）
--
--   rdm_change      签证变更  → 与 rdm_requirement_change（需求变更）重复
--   rdm_progress    施工进度  → 与 rdm_iteration（迭代进度）重复
--   rdm_settlement  计量结算  → 与 rdm_fund（资金里程碑）重复
--
-- 前置：后端 4 个类 + 前端 2 个文件的引用已全部清理，编译已通过。
-- 本脚本还处理 rdm_fund.settlement_id 的外键依赖（后端代码 0 处引用，是死外键）。
-- =====================================================================
USE oasys;

-- ---------- 1) 摘掉资金表对计量结算的外键（存在才执行，保证幂等） ----------
DROP PROCEDURE IF EXISTS tmp_drop_fk;
DELIMITER //
CREATE PROCEDURE tmp_drop_fk()
BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.table_constraints
             WHERE constraint_schema = 'oasys' AND table_name = 'rdm_fund'
               AND constraint_name = 'fk_fund_settlement') THEN
    ALTER TABLE rdm_fund DROP FOREIGN KEY fk_fund_settlement;
  END IF;
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_schema = 'oasys' AND table_name = 'rdm_fund'
               AND column_name = 'settlement_id') THEN
    ALTER TABLE rdm_fund DROP COLUMN settlement_id;
  END IF;
END //
DELIMITER ;
CALL tmp_drop_fk();
DROP PROCEDURE IF EXISTS tmp_drop_fk;

-- ---------- 2) 删表（先删引用方 rdm_change，再删被引方 rdm_settlement） ----------
DROP TABLE IF EXISTS rdm_change;
DROP TABLE IF EXISTS rdm_progress;
DROP TABLE IF EXISTS rdm_settlement;

-- ---------- 3) 清理随之失效的权限 ----------
DELETE rp FROM aoa_role_permission rp
  JOIN aoa_permission p ON p.permission_id = rp.permission_id
  WHERE p.permission_code LIKE 'rdm:change:%'
     OR p.permission_code LIKE 'rdm:settlement:%';
DELETE FROM aoa_permission
  WHERE permission_code LIKE 'rdm:change:%'
     OR permission_code LIKE 'rdm:settlement:%';

-- ---------- 4) 校验 ----------
SELECT '--- 三张表是否还存在（期望 0）---' AS t;
SELECT COUNT(*) 剩余表数 FROM information_schema.tables
WHERE table_schema = 'oasys'
  AND table_name IN ('rdm_change', 'rdm_progress', 'rdm_settlement');

SELECT '--- 资金表结构（settlement_id 应已消失）---' AS t;
SELECT column_name FROM information_schema.columns
WHERE table_schema = 'oasys' AND table_name = 'rdm_fund'
ORDER BY ordinal_position;

SELECT '--- 残留的孤儿权限（期望 0）---' AS t;
SELECT COUNT(*) 孤儿权限数 FROM aoa_permission
WHERE permission_code LIKE 'rdm:change:%'
   OR permission_code LIKE 'rdm:settlement:%';

SELECT '--- rdm 表总数 ---' AS t;
SELECT COUNT(*) rdm表数 FROM information_schema.tables
WHERE table_schema = 'oasys' AND table_name LIKE 'rdm%';
