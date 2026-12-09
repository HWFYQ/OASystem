-- =====================================================================
-- 补齐从未设置过的部门负责人（manager_id IS NULL 的 8 个部门）
--
-- 选人规则（人必须在本部门编制内，不从别的部门借）：
--   1) 部门里挂着「部门经理」角色的，取其中 user_id 最小的（记录最早的）
--   2) 研发部下面 5 个组都没有部门经理，取「主角色与本组职能对口」且 user_id 最小的
--      产品组→产品需求主管  后端组/前端组→研发项目经理
--      测试组→质量测试工程师  运维组→运维工程师
--
-- 只填 manager_id，不动任何人的角色——负责人是组织树上的标识，
-- 权限仍然按角色走，不会因为当上负责人就多出管理权限。
-- manager_id IS NULL 作为幂等闸门，重跑不会覆盖已填好的值。
-- =====================================================================
USE oasys;

-- 一级部门：取本部门最早的部门经理
UPDATE aoa_dept SET manager_id = 15 WHERE dept_id = 8  AND manager_id IS NULL; -- 销售部 马强（另有郭强 45）
UPDATE aoa_dept SET manager_id = 16 WHERE dept_id = 9  AND manager_id IS NULL; -- 业务部 吴桐（另有田磊 46）
UPDATE aoa_dept SET manager_id = 17 WHERE dept_id = 10 AND manager_id IS NULL; -- 行政部 林薇（唯一的部门经理+行政）

-- 研发部下设组：按职能对口取人
UPDATE aoa_dept SET manager_id = 68 WHERE dept_id = 19 AND manager_id IS NULL; -- 产品组 陈立（产品需求主管；张宏是研发项目经理）
UPDATE aoa_dept SET manager_id = 74 WHERE dept_id = 20 AND manager_id IS NULL; -- 前端组 杨浩（组内只有 1 人）
UPDATE aoa_dept SET manager_id = 67 WHERE dept_id = 21 AND manager_id IS NULL; -- 后端组 李伟（三人都是研发项目经理，取最早）
UPDATE aoa_dept SET manager_id = 72 WHERE dept_id = 22 AND manager_id IS NULL; -- 测试组 马晓东（主角色即质量测试工程师）
UPDATE aoa_dept SET manager_id = 71 WHERE dept_id = 23 AND manager_id IS NULL; -- 运维组 郭建（主角色即运维工程师）

-- ---------- 校验 ----------
-- 1) 逐部门看负责人是否落在本部门
SELECT d.dept_id,
       d.dept_name,
       d.manager_id,
       m.user_realname                    AS 负责人,
       (SELECT r.role_name FROM aoa_role_ r WHERE r.role_id = m.role_id) AS 负责人主角色,
       CASE WHEN d.manager_id IS NULL      THEN '未设置'
            WHEN m.dept_id = d.dept_id     THEN 'OK'
            ELSE '跨部门!' END             AS 检查
FROM aoa_dept d
LEFT JOIN aoa_user m ON m.user_id = d.manager_id
ORDER BY d.dept_id;

-- 2) 兜底断言：任何负责人跨部门都要能查出来（正常应为 0）
SELECT COUNT(*) AS 跨部门负责人数
FROM aoa_dept d
JOIN aoa_user m ON m.user_id = d.manager_id
WHERE m.dept_id <> d.dept_id;
