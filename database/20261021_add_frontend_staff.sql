-- =====================================================================
-- 前端组补两名普通员工（原来只有杨浩一个人）
--
-- 取值依据：
--   姓名：比对过现有 70 人名单，「邓」「傅」两个姓都没出现过，「浩然」「思远」
--         也没有同名，不会重名
--   user_name：拼音，aoa_user.user_name 是唯一键，denghaoran / fusiyuan 未占用
--   密码：现有 70 人的 password 全是明文 123456，保持一致才能登录
--   岗位：前端组没有专属岗位，用 position_id=5「研发工程师」（研发部通用）
--   father_id：直属上级填 74（杨浩，前端组负责人）
--   手机号/邮箱：接在现有最大号 13800138039 后面，用 040、041
-- =====================================================================
USE oasys;

INSERT INTO aoa_user (user_name, password, user_realname, user_sex, role_id, dept_id,
                      position_id, father_id, user_mobile, company_email,
                      user_age, user_edu, user_jointime,
                      user_isoffice, registration_status, employment_type,
                      account_status, self_registered, user_isstay, holiday)
SELECT 'denghaoran', '123456', '邓浩然', '男', 3, 20, 5, 74,
       '13800138040', 'denghaoran@oa.com', 26, '本科', NOW(),
       1, 1, 'REGULAR', 'ACTIVE', 0, 0, 0
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user u
                  WHERE u.user_name = 'denghaoran' OR u.user_realname = '邓浩然');

INSERT INTO aoa_user (user_name, password, user_realname, user_sex, role_id, dept_id,
                      position_id, father_id, user_mobile, company_email,
                      user_age, user_edu, user_jointime,
                      user_isoffice, registration_status, employment_type,
                      account_status, self_registered, user_isstay, holiday)
SELECT 'fusiyuan', '123456', '傅思远', '男', 3, 20, 5, 74,
       '13800138041', 'fusiyuan@oa.com', 28, '本科', NOW(),
       1, 1, 'REGULAR', 'ACTIVE', 0, 0, 0
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_user u
                  WHERE u.user_name = 'fusiyuan' OR u.user_realname = '傅思远');

-- 补 aoa_user_role：现有普通员工在主角色之外，这张表里也有一条对应的角色记录
INSERT INTO aoa_user_role (user_id, role_id)
SELECT u.user_id, 3
FROM aoa_user u
WHERE u.user_name IN ('denghaoran', 'fusiyuan')
  AND NOT EXISTS (SELECT 1 FROM aoa_user_role ur
                  WHERE ur.user_id = u.user_id AND ur.role_id = 3);

-- 杨浩的岗位原本是「施工员」（position_id=56，工程现场管施工的岗位），
-- 挂在前端开发头上不对，改成 position_id=5「研发工程师」，跟新加的两个人一致
UPDATE aoa_user SET position_id = 5 WHERE user_id = 74 AND position_id <> 5;

-- ---------- 校验 ----------
SELECT '--- 前端组成员 ---' AS t;
SELECT u.user_id, u.user_name, u.user_realname, u.user_sex,
       d.dept_name AS 部门, r.role_name AS 角色, p.name AS 岗位,
       u.user_mobile, u.company_email, DATE(u.user_jointime) AS 入职日期
FROM aoa_user u
LEFT JOIN aoa_dept   d ON d.dept_id = u.dept_id
LEFT JOIN aoa_role_  r ON r.role_id = u.role_id
LEFT JOIN aoa_position p ON p.position_id = u.position_id
WHERE u.dept_id = 20
ORDER BY u.user_id;

SELECT '--- 重名检查（应为空） ---' AS t;
SELECT user_realname, COUNT(*) AS 人数
FROM aoa_user GROUP BY user_realname HAVING COUNT(*) > 1;

SELECT '--- 总人数 ---' AS t;
SELECT COUNT(*) AS 总人数 FROM aoa_user;
