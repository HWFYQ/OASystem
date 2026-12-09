-- ============================================================================
-- 员工信息页数据修正（2026-10-23）
-- 1) 在册员工口径统一为 aoa_user 在职账号：user_isoffice = 1 AND account_status = 'ACTIVE'
--    当前为 72 人，但 aoa_employee 只有 25 条档案，结构树/列表缺人
-- 2) 员工结构树：已有档案 dept_id 为空时按登录账号所在部门回填，避免挤在「未分配部门」
-- ============================================================================
USE oasys;

-- 1) 回填缺失的部门归属（按登录账号的 dept_id）
UPDATE aoa_employee e
    LEFT JOIN aoa_user u ON u.user_name = e.username
SET e.dept_id = u.dept_id
WHERE e.dept_id IS NULL
  AND u.dept_id IS NOT NULL;

-- 2) 补齐缺失的员工档案（按用户名或工号判重，已存在的档案不重复插入）
INSERT INTO aoa_employee (
    username, employee_no, real_name, gender, mobile,
    company_email, personal_mail,
    source, dept_id, position_id, hire_date,
    employment_type, employment_status, employment_start, mentor_id,
    status, submitted_by, submit_time, reviewed_by, review_time, review_remark
)
SELECT
    u.user_name,
    COALESCE(u.employee_no, CONCAT('EMP', LPAD(u.user_id, 4, '0'))),
    COALESCE(NULLIF(TRIM(u.user_realname), ''), u.user_name),
    u.user_sex,
    u.user_mobile,
    u.company_email,
    u.personal_mail,
    'ACCOUNT_SYNC',
    u.dept_id,
    u.position_id,
    DATE(u.user_jointime),
    u.employment_type,
    'ACTIVE',
    DATE(u.user_jointime),
    u.mentor_id,
    'APPROVED',
    1,
    NOW(),
    1,
    NOW(),
    '账号同步自动建档'
FROM aoa_user u
WHERE u.user_isoffice = 1
  AND u.account_status = 'ACTIVE'
  AND NOT EXISTS (
      SELECT 1 FROM aoa_employee e
      WHERE e.username = u.user_name
         OR (u.employee_no IS NOT NULL AND e.employee_no = u.employee_no)
  );

-- 3) 校验：在册员工（aoa_user 在职）应等于 APPROVED 档案数
SELECT
    (SELECT COUNT(*) FROM aoa_user WHERE user_isoffice = 1 AND account_status = 'ACTIVE') AS user_total,
    (SELECT COUNT(*) FROM aoa_employee WHERE status = 'APPROVED') AS employee_total,
    (SELECT COUNT(*) FROM aoa_dept) AS dept_total,
    (SELECT COUNT(*) FROM aoa_employee WHERE dept_id IS NULL) AS unassigned_total;
