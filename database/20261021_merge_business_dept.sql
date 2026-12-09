-- =====================================================================
-- 1) 熊涛（user 8）摘掉「研发项目经理」角色——人在市场部，不该拿研发权限
-- 2) 经营开发部（dept 15）并入商务部（dept 24），经营开发角色（role 17）删除，
--    只保留商务部这一套角色（商务经理 20 / 商务专员 21）
--
-- 备份表一律用 CREATE TABLE IF NOT EXISTS ... AS SELECT：
-- 脚本重跑时数据已删光，用 DROP+CREATE 会把备份冲成空表，那就真没得恢复了。
-- =====================================================================
USE oasys;

-- ---------- 备份 ----------
CREATE TABLE IF NOT EXISTS bak_20261021_role17      AS SELECT * FROM aoa_role_ WHERE role_id = 17;
CREATE TABLE IF NOT EXISTS bak_20261021_role17_perm AS SELECT * FROM aoa_role_permission WHERE role_id = 17;
CREATE TABLE IF NOT EXISTS bak_20261021_dept15      AS SELECT * FROM aoa_dept WHERE dept_id = 15;
CREATE TABLE IF NOT EXISTS bak_20261021_user_role   AS SELECT * FROM aoa_user_role WHERE user_id = 8 AND role_id = 15;
CREATE TABLE IF NOT EXISTS bak_20261021_user        AS SELECT user_id, user_realname, dept_id, role_id FROM aoa_user WHERE user_id IN (8, 64);

-- ---------- 1) 熊涛：只留部门经理 ----------
DELETE FROM aoa_user_role WHERE user_id = 8 AND role_id = 15;

-- ---------- 2) 刘建国：并入商务部，角色改商务经理 ----------
UPDATE aoa_user
SET dept_id = 24, role_id = 20
WHERE user_id = 64 AND dept_id = 15;

-- 他身上还挂着「部门经理」附加角色，两套叠加后是 90 条权限，
-- 而同样是商务经理的沈国强只有 45 条——多出来的是考勤管理、核验定位、
-- 发布通知这类跟商务无关的东西。合并后商务部负责人是沈国强（manager_id=80），
-- 这个附加角色一并摘掉，两个商务经理的权限才对得上。
CREATE TABLE IF NOT EXISTS bak_20261021_user_role64 AS
SELECT * FROM aoa_user_role WHERE user_id = 64 AND role_id = 2;
DELETE FROM aoa_user_role WHERE user_id = 64 AND role_id = 2;

-- ---------- 3) 删除经营开发角色及其权限 ----------
DELETE FROM aoa_role_permission WHERE role_id = 17;
DELETE FROM aoa_role_          WHERE role_id = 17;

-- ---------- 4) 删除经营开发部（确认已无人挂在下面才删） ----------
DELETE FROM aoa_dept
WHERE dept_id = 15
  AND NOT EXISTS (SELECT 1 FROM aoa_user u WHERE u.dept_id = 15);

-- ---------- 校验 ----------
SELECT u.user_id,
       u.user_realname,
       d.dept_name                                   AS 部门,
       r.role_name                                   AS 主角色,
       (SELECT GROUP_CONCAT(r2.role_name)
        FROM aoa_user_role ur
        JOIN aoa_role_ r2 ON r2.role_id = ur.role_id
        WHERE ur.user_id = u.user_id)                AS 附加角色,
       (SELECT COUNT(*)
        FROM aoa_role_permission rp
        WHERE rp.role_id = u.role_id
           OR rp.role_id IN (SELECT ur2.role_id FROM aoa_user_role ur2 WHERE ur2.user_id = u.user_id)) AS 权限数
FROM aoa_user u
LEFT JOIN aoa_dept d ON d.dept_id = u.dept_id
LEFT JOIN aoa_role_ r ON r.role_id = u.role_id
WHERE u.user_id IN (8, 64, 80, 81)
ORDER BY u.dept_id, u.user_id;

SELECT '--- 剩余部门 ---' AS t;
SELECT dept_id, dept_name, manager_id,
       (SELECT COUNT(*) FROM aoa_user u WHERE u.dept_id = d.dept_id) AS 人数
FROM aoa_dept d ORDER BY dept_id;

SELECT '--- 剩余角色 ---' AS t;
SELECT role_id, role_name FROM aoa_role_ ORDER BY role_id;
