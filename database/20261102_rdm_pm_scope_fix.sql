-- 项目可见口径修正 + 项目2 经理更正（2026-11-02）
-- 1) 撤销研发部协作授权：项目经理只看到自己负责/参与的项目；
-- 2) 项目2（移动办公 APP）经理由陈立（产品助理，不当 PM）更正为杨浩（前端组项目经理，前端牵头）；
-- 3) 角色随岗位走：杨浩授研发项目经理角色，陈立回普通员工。
USE oasys;

-- 1. 撤协作授权（上一轮为修可见性加的，口径改为只看负责/参与）
DELETE FROM aoa_dept_collaboration
WHERE biz_type='PROJECT' AND from_dept_id IN (19,20,21,22,23) AND to_dept_id=2;

-- 2. 项目2 经理：陈立 -> 杨浩
UPDATE rdm_project SET manager_user_id=74 WHERE project_id=2 AND manager_user_id=68;
DELETE FROM rdm_project_member WHERE project_id=2 AND user_id=68;                 -- 陈立移出项目2
DELETE FROM rdm_project_member WHERE project_id=2 AND user_id=74;                 -- 防重
INSERT INTO rdm_project_member (project_id, user_id, source_dept_id, role_code, status, join_time)
SELECT 2, 74, u.dept_id, 'PROJECT_MANAGER', 1, NOW() FROM aoa_user u WHERE u.user_id=74;

-- 3. 角色随岗位：杨浩 = 研发项目经理；陈立 = 普通员工（仅作项目成员，无管理权限）
UPDATE aoa_user SET role_id=15 WHERE user_id=74;
UPDATE aoa_user SET role_id=3  WHERE user_id=68;

-- 校验
SELECT project_id, project_name, m.user_realname manager FROM rdm_project p
LEFT JOIN aoa_user m ON m.user_id = p.manager_user_id ORDER BY project_id;
SELECT project_id, user_id, role_code FROM rdm_project_member WHERE project_id=2 ORDER BY user_id;
SELECT user_id, user_realname, role_id FROM aoa_user WHERE user_id IN (68,74);
