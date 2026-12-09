-- =====================================================================
-- 部门归属与负责人修正（2026-10-21）
--
-- 背景：aoa_dept.manager_id 存的是 aoa_user.user_id，但有三个部门
--       的负责人指向了别的部门的人：
--         财务部 manager_id=6  → 宋佳，人在人事部
--         市场部 manager_id=8  → 熊涛，但熊涛被写进了研发部
--         人事部 manager_id=10 → 陈总，人在总经办
--
-- 实际归属（业务确认）：宋佳=人事部、熊涛=市场部、陈总=总经办。
-- 所以：熊涛的部门写错了（应改到市场部），财务部和人事部的负责人要换成本部门的人。
-- =====================================================================
USE oasys;

-- 1) 熊涛从研发部改回市场部。改完后市场部 manager_id=8 才是名正言顺的「本部门负责人」
UPDATE aoa_user SET dept_id = 4 WHERE user_id = 8 AND dept_id <> 4;

-- 2) 财务部负责人：宋佳（人事部）→ 郑雪（user_id=12，财务部，部门经理+财务）
UPDATE aoa_dept SET manager_id = 12 WHERE dept_id = 3 AND manager_id <> 12;

-- 3) 人事部负责人：陈总（总经办）→ 宋佳（user_id=6，人事部，部门经理+人事+人事经理）
UPDATE aoa_dept SET manager_id = 6 WHERE dept_id = 5 AND manager_id <> 6;

-- 校验：每个部门的负责人都必须落在本部门
SELECT d.dept_id,
       d.dept_name,
       d.manager_id,
       m.user_realname        AS 负责人,
       m.dept_id              AS 负责人所在部门,
       CASE WHEN m.dept_id = d.dept_id THEN 'OK' ELSE '跨部门' END AS 检查
FROM aoa_dept d
LEFT JOIN aoa_user m ON m.user_id = d.manager_id
ORDER BY d.dept_id;
