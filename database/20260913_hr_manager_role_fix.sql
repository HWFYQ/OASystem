-- ============================================================
-- 修正：宋佳 → 人事经理（部门经理），琪琪 → 人事专员
-- 背景：系统中"XX经理"岗位对应 部门经理(DEPT_MANAGER) 核心角色；
--       此前误加的 人事总监(HR_DIRECTOR) 角色与职位在此撤销。
-- 该脚本可重复执行（幂等）
-- ============================================================

-- 0) 变量
SET @songjia_id = (SELECT user_id FROM aoa_user WHERE user_name = 'songjia');
SET @dept_manager_role_id = (SELECT role_id FROM aoa_role_ WHERE role_code = 'DEPT_MANAGER');
SET @hr_specialist_role_id = (SELECT role_id FROM aoa_role_ WHERE role_code = 'HR_SPECIALIST');
SET @hr_manager_position_id = (SELECT position_id FROM aoa_position WHERE name = '人事经理' AND dept_id = 5 LIMIT 1);

-- 1) 宋佳 = 人事经理 + 部门经理核心角色
UPDATE aoa_user SET role_id = @dept_manager_role_id, position_id = @hr_manager_position_id
WHERE user_id = @songjia_id;

-- 宋佳的附加角色重置为 部门经理（与李四/熊涛等经理保持一致）
DELETE FROM aoa_user_role WHERE user_id = @songjia_id;
INSERT INTO aoa_user_role (user_id, role_id, valid_from, valid_until, is_active, source, create_time)
SELECT @songjia_id, @dept_manager_role_id, CURRENT_DATE, u.valid_until, 1, 'POSITION_RULE', NOW()
FROM aoa_user u WHERE u.user_id = @songjia_id;

-- 2) 撤销误加的人事总监角色（角色权限 + 用户授权 + 角色本体）
SET @hr_director_role_id = (SELECT role_id FROM aoa_role_ WHERE role_code = 'HR_DIRECTOR');
DELETE FROM aoa_role_permission WHERE role_id = @hr_director_role_id;
DELETE FROM aoa_user_role WHERE role_id = @hr_director_role_id;
DELETE FROM aoa_role_ WHERE role_code = 'HR_DIRECTOR';

-- 3) 撤销误加的人事总监职位（此时已无用户引用）
DELETE FROM aoa_position WHERE name = '人事总监' AND dept_id = 5;

-- 4) 琪琪 保持 人事专员（职位 + 角色，缺失则补齐）
UPDATE aoa_user SET position_id = (SELECT position_id FROM aoa_position WHERE name = '人事专员' AND dept_id = 5 LIMIT 1)
WHERE user_name = 'qiqi';

INSERT INTO aoa_user_role (user_id, role_id, valid_from, valid_until, is_active, source, create_time)
SELECT u.user_id, @hr_specialist_role_id, CURRENT_DATE, u.valid_until, 1, 'POSITION_RULE', NOW()
FROM aoa_user u
WHERE u.user_name = 'qiqi'
  AND NOT EXISTS (
      SELECT 1 FROM (SELECT user_id, role_id FROM aoa_user_role) x
      WHERE x.user_id = u.user_id AND x.role_id = @hr_specialist_role_id
  );

-- 5) 结果校验
SELECT u.user_name, u.user_realname, p.name AS position_name, r.role_code AS primary_code,
       GROUP_CONCAT(rr.role_code) AS all_roles
FROM aoa_user u
LEFT JOIN aoa_position p ON p.position_id = u.position_id
LEFT JOIN aoa_role_ r ON r.role_id = u.role_id
LEFT JOIN aoa_user_role ur ON ur.user_id = u.user_id AND ur.is_active = 1
LEFT JOIN aoa_role_ rr ON rr.role_id = ur.role_id
WHERE u.user_name IN ('songjia', 'qiqi')
GROUP BY u.user_id;
