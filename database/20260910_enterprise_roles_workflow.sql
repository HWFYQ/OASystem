-- 企业角色与请假三级审批增量迁移
-- 角色边界：SYSTEM_ADMIN / DEPARTMENT_MANAGER / COMPANY_LEADER /
--           HR_SPECIALIST / EMPLOYEE

-- 将历史角色编码统一为当前企业角色模型（保留原 role_id，避免已有用户失联）
UPDATE aoa_role_ SET role_name = '系统管理员', role_code = 'SYSTEM_ADMIN',
    role_describe = '仅负责平台维护、权限配置和审计，不参与业务办理或审批',
    data_scope = 'ALL'
 WHERE role_id = 1;
UPDATE aoa_role_ SET role_name = '部门经理', role_code = 'DEPARTMENT_MANAGER',
    role_describe = '负责本部门业务管理和流程审批', data_scope = 'DEPT'
 WHERE role_id = 2;
UPDATE aoa_role_ SET role_name = '普通员工', role_code = 'EMPLOYEE',
    role_describe = '发起和查看本人业务申请', data_scope = 'SELF'
 WHERE role_id = 3;
UPDATE aoa_role_ SET role_name = '人事专员', role_code = 'HR_SPECIALIST',
    role_describe = '人事业务复核、假期和员工档案管理', data_scope = 'ALL'
 WHERE role_id = 4;

INSERT INTO aoa_role_ (role_id, role_name, role_code, role_value, create_time,
                       role_describe, data_scope, menu_ids)
VALUES (7, '公司领导', 'COMPANY_LEADER', 7, NOW(),
        '公司级业务审批和经营授权', 'ALL',
        '[1,3,4,15,16,17,18,19,33,34,37]')
ON DUPLICATE KEY UPDATE role_name = VALUES(role_name),
  role_code = VALUES(role_code), role_describe = VALUES(role_describe),
  data_scope = VALUES(data_scope), menu_ids = VALUES(menu_ids);

-- 系统管理员只保留平台治理菜单；业务账号仍可通过 EMPLOYEE 角色办理本人业务。
UPDATE aoa_role_ SET menu_ids = '[1,2,11,12,13,14,35,36]' WHERE role_id = 1;
UPDATE aoa_role_ SET menu_ids = '[1,3,4,5,6,7,8,9,10,15,16,17,18,19,20,21,22,23,24,25,26,27,29,30,31,32,33,34,37]' WHERE role_id = 2;
UPDATE aoa_role_ SET menu_ids = '[1,3,4,5,6,7,8,9,10,15,16,17,18,19,20,21,22,23,24,25,26,27,29,30,31,32,33,34,37]' WHERE role_id = 3;
UPDATE aoa_role_ SET menu_ids = '[1,3,4,6,10,15,16,17,18,19,33,34,36,37]' WHERE role_id = 4;

-- 清理旧角色权限：系统管理员不得创建/审批业务流程、发布任务或通知。
DELETE rp FROM aoa_role_permission rp
JOIN aoa_permission p ON p.permission_id = rp.permission_id
WHERE rp.role_id = 1 AND p.permission_code IN
 ('process:create','process:review','process:read:dept','task:create','task:update:self',
  'notice:publish','file:share');
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT 1, permission_id FROM aoa_permission
 WHERE permission_code IN ('system:user:read','system:user:write','system:role:manage',
   'system:dept:manage','system:employee:read','system:employee:import',
   'system:employee:review');

-- 公司领导拥有流程终审和授权范围内的查询能力。
INSERT IGNORE INTO aoa_role_permission (role_id, permission_id)
SELECT 7, permission_id FROM aoa_permission
 WHERE permission_code IN ('process:create','process:review','process:read:dept',
   'task:create','task:update:self','notice:publish','file:share','ai:chat',
   'ai:summarize','ai:draft','ai:knowledge:department');

-- 请假流程使用人事专员角色；兼容已有 FINANCE 角色，不改变报销流程。
UPDATE aoa_process SET current_approver_stage = 'HR'
 WHERE current_approver_stage = 'PERSONNEL';

