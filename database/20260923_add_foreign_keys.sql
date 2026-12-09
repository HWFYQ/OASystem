-- 为 OA 系统核心表补充外键关联
-- 策略：
--   可空字段使用 ON DELETE SET NULL
--   非空关系表使用 ON DELETE CASCADE
--   业务强关联非空字段使用 ON DELETE RESTRICT（删除主表前需先处理子表）
-- 脚本可重复执行：开头会先清理 oasys 库中所有已有外键

USE oasys;

SET FOREIGN_KEY_CHECKS = 0;

-- ============================================================
-- 0. 预清理：删除已存在的两个外键（脚本可重复执行）
-- ============================================================
SET @fk1 = (SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS
            WHERE TABLE_SCHEMA='oasys' AND TABLE_NAME='aoa_office_supply'
              AND CONSTRAINT_NAME='fk_supply_category' AND CONSTRAINT_TYPE='FOREIGN KEY');
SET @sql1 = IF(@fk1 IS NOT NULL, 'ALTER TABLE aoa_office_supply DROP FOREIGN KEY fk_supply_category', 'SELECT 1');
PREPARE stmt1 FROM @sql1; EXECUTE stmt1; DEALLOCATE PREPARE stmt1;

SET @fk2 = (SELECT CONSTRAINT_NAME FROM information_schema.TABLE_CONSTRAINTS
            WHERE TABLE_SCHEMA='oasys' AND TABLE_NAME='aoa_office_supply_stock_log'
              AND CONSTRAINT_NAME='fk_stock_log_supply' AND CONSTRAINT_TYPE='FOREIGN KEY');
SET @sql2 = IF(@fk2 IS NOT NULL, 'ALTER TABLE aoa_office_supply_stock_log DROP FOREIGN KEY fk_stock_log_supply', 'SELECT 1');
PREPARE stmt2 FROM @sql2; EXECUTE stmt2; DEALLOCATE PREPARE stmt2;

-- ============================================================
-- 1. 修复自关联/普通外键中的孤儿记录（把无效引用置为 NULL）
-- ============================================================
UPDATE aoa_dept d
LEFT JOIN aoa_dept p ON d.parent_id = p.dept_id
SET d.parent_id = NULL
WHERE d.parent_id IS NOT NULL AND p.dept_id IS NULL;

UPDATE aoa_sys_menu m
LEFT JOIN aoa_sys_menu p ON m.parent_id = p.menu_id
SET m.parent_id = NULL
WHERE m.parent_id IS NOT NULL AND p.menu_id IS NULL;

UPDATE aoa_file_path p
LEFT JOIN aoa_file_path pp ON p.parent_id = pp.path_id
SET p.parent_id = NULL
WHERE p.parent_id IS NOT NULL AND pp.path_id IS NULL;

-- ============================================================
-- 2. 用户/部门/角色/岗位/菜单 核心关联
-- ============================================================
ALTER TABLE aoa_user ADD CONSTRAINT fk_user_dept
    FOREIGN KEY (dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_user ADD CONSTRAINT fk_user_position
    FOREIGN KEY (position_id) REFERENCES aoa_position(position_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_user ADD CONSTRAINT fk_user_mentor
    FOREIGN KEY (mentor_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_user ADD CONSTRAINT fk_user_father
    FOREIGN KEY (father_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_user ADD CONSTRAINT fk_user_role
    FOREIGN KEY (role_id) REFERENCES aoa_role_(role_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_employee ADD CONSTRAINT fk_employee_dept
    FOREIGN KEY (dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_employee ADD CONSTRAINT fk_employee_position
    FOREIGN KEY (position_id) REFERENCES aoa_position(position_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_employee ADD CONSTRAINT fk_employee_mentor
    FOREIGN KEY (mentor_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_position ADD CONSTRAINT fk_position_dept
    FOREIGN KEY (dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_dept ADD CONSTRAINT fk_dept_manager
    FOREIGN KEY (manager_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_dept ADD CONSTRAINT fk_dept_parent
    FOREIGN KEY (parent_id) REFERENCES aoa_dept(dept_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_sys_menu ADD CONSTRAINT fk_menu_parent
    FOREIGN KEY (parent_id) REFERENCES aoa_sys_menu(menu_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

-- ============================================================
-- 3. 用户-角色、角色-权限 关系表
-- ============================================================
ALTER TABLE aoa_user_role ADD CONSTRAINT fk_user_role_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE aoa_user_role ADD CONSTRAINT fk_user_role_role
    FOREIGN KEY (role_id) REFERENCES aoa_role_(role_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE aoa_role_permission ADD CONSTRAINT fk_role_permission_role
    FOREIGN KEY (role_id) REFERENCES aoa_role_(role_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE aoa_role_permission ADD CONSTRAINT fk_role_permission_permission
    FOREIGN KEY (permission_id) REFERENCES aoa_permission(permission_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

-- ============================================================
-- 4. 任务/文件/通讯录/流程/内容/考勤等业务表
-- ============================================================
ALTER TABLE aoa_task ADD CONSTRAINT fk_task_user
    FOREIGN KEY (task_user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_file_list ADD CONSTRAINT fk_file_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_file_list ADD CONSTRAINT fk_file_path
    FOREIGN KEY (path_id) REFERENCES aoa_file_path(path_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_file_path ADD CONSTRAINT fk_file_path_parent
    FOREIGN KEY (parent_id) REFERENCES aoa_file_path(path_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_payslip ADD CONSTRAINT fk_payslip_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE aoa_payslip_item ADD CONSTRAINT fk_payslip_item_payslip
    FOREIGN KEY (payslip_id) REFERENCES aoa_payslip(payslip_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE aoa_attends ADD CONSTRAINT fk_attends_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_audit ADD CONSTRAINT fk_audit_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_contact ADD CONSTRAINT fk_contact_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_content ADD CONSTRAINT fk_content_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_content ADD CONSTRAINT fk_content_dept
    FOREIGN KEY (dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_process ADD CONSTRAINT fk_process_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_process ADD CONSTRAINT fk_process_dept
    FOREIGN KEY (dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_process ADD CONSTRAINT fk_process_attach
    FOREIGN KEY (attach_id) REFERENCES aoa_file_list(file_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_dept_collaboration ADD CONSTRAINT fk_dept_collab_from
    FOREIGN KEY (from_dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE aoa_dept_collaboration ADD CONSTRAINT fk_dept_collab_to
    FOREIGN KEY (to_dept_id) REFERENCES aoa_dept(dept_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE aoa_office_supply ADD CONSTRAINT fk_supply_category
    FOREIGN KEY (category_id) REFERENCES aoa_office_supply_category(category_id)
    ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE aoa_office_supply_stock_log ADD CONSTRAINT fk_stock_log_supply
    FOREIGN KEY (supply_id) REFERENCES aoa_office_supply(supply_id)
    ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE aoa_office_supply_stock_log ADD CONSTRAINT fk_stock_log_operator
    FOREIGN KEY (operator_id) REFERENCES aoa_user(user_id)
    ON DELETE SET NULL ON UPDATE CASCADE;

ALTER TABLE aoa_attendance_warning ADD CONSTRAINT fk_attendance_warning_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE RESTRICT ON UPDATE CASCADE;

-- ============================================================
-- 5. AI 会话/消息
-- ============================================================
ALTER TABLE aoa_ai_conversation ADD CONSTRAINT fk_ai_conv_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE aoa_ai_message ADD CONSTRAINT fk_ai_msg_user
    FOREIGN KEY (user_id) REFERENCES aoa_user(user_id)
    ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE aoa_ai_message ADD CONSTRAINT fk_ai_msg_conv
    FOREIGN KEY (conversation_id) REFERENCES aoa_ai_conversation(conversation_id)
    ON DELETE CASCADE ON UPDATE CASCADE;

SET FOREIGN_KEY_CHECKS = 1;
