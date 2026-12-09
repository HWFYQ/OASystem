-- 研发菜单 read 权限码补齐（2026-11-02）
-- 问题：菜单下发了入口，但接口权限码没跟上——李诗涵（普通员工角色）点项目台账
--      直接报「权限不足：rdm.project.read」。菜单可见 ≠ 有 read 权限码，两边要一致。
-- 口径：基础层页面（研发部所有人可见）的 read 码 → 普通员工角色(3)；
--      扩展层页面按菜单可见范围补：合并请求/部署运维 → role 3 + 运维角色(18)；
--      运维闭环 → 运维角色(18)；设计文档 → 普通员工(3，架构师岗位) + 公司领导(7)；
--      结项归档 → 公司领导(7)。数据安全仍由数据范围兜底（非项目成员看不到项目数据）。
USE oasys;

-- 普通员工(3)：基础层 read + 扩展层 read（前端/后端组看 MR/部署，运维组看运维闭环，架构师看设计文档）
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT 3, p.permission_id FROM aoa_permission p
WHERE p.permission_code IN (
  'rdm:project:read','rdm:requirement:read','rdm:bug:read','rdm:iteration:read','rdm:release:read',
  'rdm:mr:read','rdm:design:read','rdm:deploy:read','rdm:ops:read')
AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp WHERE rp.role_id=3 AND rp.permission_id=p.permission_id);

-- 运维工程师(18)：需求/合并请求/部署运维/运维闭环的 read（基础层含需求管理；扩展层含 MR/部署/运维闭环）
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT 18, p.permission_id FROM aoa_permission p
WHERE p.permission_code IN ('rdm:requirement:read','rdm:mr:read','rdm:deploy:read','rdm:ops:read')
AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp WHERE rp.role_id=18 AND rp.permission_id=p.permission_id);

-- 公司领导(7)：配了完整研发目录，扩展层页面的 read 也要给齐
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT 7, p.permission_id FROM aoa_permission p
WHERE p.permission_code IN ('rdm:mr:read','rdm:design:read','rdm:deploy:read','rdm:ops:read','rdm:closure:read')
AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp WHERE rp.role_id=7 AND rp.permission_id=p.permission_id);

-- 校验：角色 × 研发读权限码矩阵
SELECT r.role_id, r.role_name,
       MAX(CASE WHEN p.permission_code='rdm:project:read' THEN 1 ELSE 0 END) proj,
       MAX(CASE WHEN p.permission_code='rdm:requirement:read' THEN 1 ELSE 0 END) req,
       MAX(CASE WHEN p.permission_code='rdm:bug:read' THEN 1 ELSE 0 END) bug,
       MAX(CASE WHEN p.permission_code='rdm:iteration:read' THEN 1 ELSE 0 END) iter,
       MAX(CASE WHEN p.permission_code='rdm:release:read' THEN 1 ELSE 0 END) rel,
       MAX(CASE WHEN p.permission_code='rdm:task:read' THEN 1 ELSE 0 END) task,
       MAX(CASE WHEN p.permission_code='rdm:mr:read' THEN 1 ELSE 0 END) mr,
       MAX(CASE WHEN p.permission_code='rdm:design:read' THEN 1 ELSE 0 END) design,
       MAX(CASE WHEN p.permission_code='rdm:deploy:read' THEN 1 ELSE 0 END) deploy,
       MAX(CASE WHEN p.permission_code='rdm:ops:read' THEN 1 ELSE 0 END) ops,
       MAX(CASE WHEN p.permission_code='rdm:closure:read' THEN 1 ELSE 0 END) closure,
       MAX(CASE WHEN p.permission_code='rdm:deliverable:submit' THEN 1 ELSE 0 END) dlv_sub,
       MAX(CASE WHEN p.permission_code='rdm:deliverable:approve' THEN 1 ELSE 0 END) dlv_appr
FROM aoa_role_ r
LEFT JOIN aoa_role_permission rp ON rp.role_id=r.role_id
LEFT JOIN aoa_permission p ON p.permission_id=rp.permission_id
WHERE r.role_id IN (1,3,7,14,15,16,18,19)
  AND (p.permission_code LIKE 'rdm:%:read' OR p.permission_code LIKE 'rdm:deliverable:%')
GROUP BY r.role_id, r.role_name ORDER BY r.role_id;
