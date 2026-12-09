-- 研发部协作授权：各组项目经理可横向看到研发部名下的全部项目（2026-11-02）
-- 背景：项目可见性 = 部门数据范围(本组及子树) ∪ 我参与的项目。
--      项目经理岗位设在小组里，数据范围只覆盖本组，跨组项目原先只能靠成员关系看见——
--      一旦成员关系变了（如本次成员重构清理商务角色），项目就从台账里消失。
-- 方案：给研发部各小组与研发部互相授权协作（BOTH），使项目经理的数据范围扩到整个研发部树。
-- 可重复执行：按 from+to+biz_type 判重。
USE oasys;

INSERT INTO aoa_dept_collaboration (from_dept_id, to_dept_id, biz_type, direction, start_date, status, remark, create_by)
SELECT 19, 2, 'PROJECT', 'BOTH', CURDATE(), 1, '产品组与研发部项目互通：项目经理可横向查看研发部全部项目', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_dept_collaboration c WHERE c.from_dept_id=19 AND c.to_dept_id=2 AND c.biz_type='PROJECT');
INSERT INTO aoa_dept_collaboration (from_dept_id, to_dept_id, biz_type, direction, start_date, status, remark, create_by)
SELECT 20, 2, 'PROJECT', 'BOTH', CURDATE(), 1, '前端组与研发部项目互通', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_dept_collaboration c WHERE c.from_dept_id=20 AND c.to_dept_id=2 AND c.biz_type='PROJECT');
INSERT INTO aoa_dept_collaboration (from_dept_id, to_dept_id, biz_type, direction, start_date, status, remark, create_by)
SELECT 21, 2, 'PROJECT', 'BOTH', CURDATE(), 1, '后端组与研发部项目互通', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_dept_collaboration c WHERE c.from_dept_id=21 AND c.to_dept_id=2 AND c.biz_type='PROJECT');
INSERT INTO aoa_dept_collaboration (from_dept_id, to_dept_id, biz_type, direction, start_date, status, remark, create_by)
SELECT 22, 2, 'PROJECT', 'BOTH', CURDATE(), 1, '测试组与研发部项目互通', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_dept_collaboration c WHERE c.from_dept_id=22 AND c.to_dept_id=2 AND c.biz_type='PROJECT');
INSERT INTO aoa_dept_collaboration (from_dept_id, to_dept_id, biz_type, direction, start_date, status, remark, create_by)
SELECT 23, 2, 'PROJECT', 'BOTH', CURDATE(), 1, '运维组与研发部项目互通', 1 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM aoa_dept_collaboration c WHERE c.from_dept_id=23 AND c.to_dept_id=2 AND c.biz_type='PROJECT');

-- 项目归属部门统一到研发部：项目是部门立的项目，小组是部门内建制
UPDATE rdm_project SET team_id = 2 WHERE project_id IN (1,2,3);

-- 校验：可见范围（部门树 + 协作）应覆盖研发部全树
SELECT p.project_id, p.project_name, p.team_id, d.dept_name
FROM rdm_project p LEFT JOIN aoa_dept d ON d.dept_id = p.team_id;
SELECT from_dept_id, to_dept_id, direction, status FROM aoa_dept_collaboration WHERE biz_type='PROJECT';
