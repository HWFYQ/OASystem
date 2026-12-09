-- 财务角色的研发目录配置清理（2026-11-02）
-- 财务的 menu_ids 里带着「研发项目管理」目录（73），是历史脏配置——
-- 研发工作台对财务没有业务意义；后端 filterRdmMenus 也会按部门/角色过滤，这里从源头清掉。
USE oasys;

UPDATE aoa_role_ r
SET r.menu_ids = (
  SELECT COALESCE(JSON_ARRAYAGG(jt.menu_id), JSON_ARRAY())
  FROM JSON_TABLE(r.menu_ids, '$[*]' COLUMNS(menu_id BIGINT PATH '$')) jt
  WHERE jt.menu_id <> 73
)
WHERE r.role_id = 6 AND JSON_CONTAINS(r.menu_ids, '73');

-- 校验
SELECT role_id, role_name, JSON_CONTAINS(menu_ids,'73') has_rdm_root FROM aoa_role_ WHERE role_id IN (1,6,7,14,15,16,18,19);
