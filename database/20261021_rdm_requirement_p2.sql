-- =====================================================================
-- 研发需求管理 P2：变更单 / 父子需求拆分 / 导入导出 / 看板
-- 幂等，可重复执行
-- =====================================================================
USE oasys;

DROP PROCEDURE IF EXISTS p2_add_col_if_missing;
DELIMITER $$
CREATE PROCEDURE p2_add_col_if_missing(
    IN t_name VARCHAR(64), IN c_name VARCHAR(64), IN c_def TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.COLUMNS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = t_name AND COLUMN_NAME = c_name) THEN
        SET @s = CONCAT('ALTER TABLE ', t_name, ' ADD COLUMN ', c_name, ' ', c_def);
        PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
    END IF;
END$$
DELIMITER ;

-- ---------------------------------------------------------------- 1) 父子需求拆分
CALL p2_add_col_if_missing('rdm_requirement', 'parent_id', 'BIGINT NULL COMMENT ''父需求ID，NULL 表示顶层需求''');
CALL p2_add_col_if_missing('rdm_requirement', 'sort_no', 'INT NOT NULL DEFAULT 0 COMMENT ''同级排序''');

-- 索引也要幂等：重复执行不能报 Duplicate key name
DROP PROCEDURE IF EXISTS p2_add_index_if_missing;
DELIMITER $$
CREATE PROCEDURE p2_add_index_if_missing(
    IN t_name VARCHAR(64), IN i_name VARCHAR(64), IN i_cols TEXT)
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.STATISTICS
        WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = t_name AND INDEX_NAME = i_name) THEN
        SET @s = CONCAT('CREATE INDEX ', i_name, ' ON ', t_name, ' (', i_cols, ')');
        PREPARE st FROM @s; EXECUTE st; DEALLOCATE PREPARE st;
    END IF;
END$$
DELIMITER ;

CALL p2_add_index_if_missing('rdm_requirement', 'idx_req_parent', 'parent_id');

-- ---------------------------------------------------------------- 2) 需求变更单
CREATE TABLE IF NOT EXISTS rdm_requirement_change (
    change_id        BIGINT       NOT NULL AUTO_INCREMENT,
    change_code      VARCHAR(50)  NOT NULL COMMENT '变更单号 CHG20260001',
    requirement_id   BIGINT       NOT NULL COMMENT '被变更的需求',
    project_id       BIGINT       NULL,
    change_type      VARCHAR(20)  NOT NULL DEFAULT 'SCOPE' COMMENT 'SCOPE 范围 / SCHEDULE 进度 / COST 成本 / OTHER 其他',
    reason           VARCHAR(500) NULL COMMENT '变更原因',
    impact_scope     VARCHAR(500) NULL COMMENT '对范围的影响',
    impact_schedule  VARCHAR(500) NULL COMMENT '对进度的影响',
    old_content      TEXT         NULL COMMENT '变更前快照：标题/描述/验收标准/计划完成/迭代',
    new_content      TEXT         NULL COMMENT '变更后的内容',
    status           VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT 草稿 / APPROVING 审批中 / APPROVED 已批准 / REJECTED 已驳回',
    process_id       BIGINT       NULL COMMENT '流程实例',
    apply_by         BIGINT       NULL,
    approved_by      BIGINT       NULL,
    approve_time     DATETIME     NULL,
    create_time      DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    update_time      DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (change_id),
    UNIQUE KEY uk_change_code (change_code),
    KEY idx_change_req (requirement_id),
    KEY idx_change_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求变更单';

-- ---------------------------------------------------------------- 3) 权限码
-- 幂等：已存在就不重复插
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT v.code, v.name, 'rdm', v.remark FROM (
    SELECT 'rdm:requirement:change' AS code, '需求变更' AS name, '发起与审批需求变更单' AS remark
    UNION ALL SELECT 'rdm:requirement:import', '导入需求', '按模板批量导入需求'
    UNION ALL SELECT 'rdm:requirement:export', '导出需求', '按筛选条件导出需求'
) v
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission p WHERE p.permission_code = v.code);

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code IN
    ('rdm:requirement:change', 'rdm:requirement:import', 'rdm:requirement:export')
WHERE r.role_id IN (14, 15, 16, 19)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

-- ---------------------------------------------------------------- 4) 流程定义：需求变更
INSERT INTO aoa_process_definition (process_type, def_name, version, status, remark, create_time)
SELECT 'rdm_req_change', '需求变更', 1, 1, '需求变更：产品负责人 → 技术负责人（串行）', NOW()
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_definition d WHERE d.process_type = 'rdm_req_change');

INSERT INTO aoa_process_node (def_id, node_code, node_name, node_type, approver_strategy, approver_role, multi_mode, allow_transfer, allow_add_sign, sort_order)
SELECT d.def_id, 'PRODUCT_OWNER', '产品负责人确认', 'APPROVE', 'PROJECT_ROLE', 'PRODUCT_OWNER', 'SINGLE', 1, 1, 1
FROM aoa_process_definition d
WHERE d.process_type = 'rdm_req_change'
  AND NOT EXISTS (SELECT 1 FROM aoa_process_node n WHERE n.def_id = d.def_id AND n.node_code = 'PRODUCT_OWNER');

INSERT INTO aoa_process_node (def_id, node_code, node_name, node_type, approver_strategy, approver_role, multi_mode, allow_transfer, allow_add_sign, sort_order)
SELECT d.def_id, 'TECH_LEAD', '技术负责人确认', 'APPROVE', 'PROJECT_ROLE', 'TECH_LEAD', 'SINGLE', 1, 1, 2
FROM aoa_process_definition d
WHERE d.process_type = 'rdm_req_change'
  AND NOT EXISTS (SELECT 1 FROM aoa_process_node n WHERE n.def_id = d.def_id AND n.node_code = 'TECH_LEAD');

INSERT INTO aoa_process_node_link (def_id, source_node_code, target_node_code, is_default, sort_order)
SELECT d.def_id, 'PRODUCT_OWNER', 'TECH_LEAD', 1, 1
FROM aoa_process_definition d
WHERE d.process_type = 'rdm_req_change'
  AND NOT EXISTS (SELECT 1 FROM aoa_process_node_link l
                  WHERE l.def_id = d.def_id AND l.source_node_code = 'PRODUCT_OWNER');

INSERT INTO aoa_biz_form_meta (biz_type, biz_name, code_prefix, process_type, main_fields, title_rule, status, remark)
SELECT 'rdm_req_change', '需求变更单', 'CHG', 'rdm_req_change',
       '[{"key":"reqCode","type":"text","label":"需求编号"},{"key":"title","type":"text","label":"需求标题"},{"key":"changeType","type":"text","label":"变更类型"},{"key":"reason","type":"text","label":"变更原因"}]',
       '需求变更：{title}', 1, '需求范围/进度/成本变更需经产品负责人与技术负责人确认'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_form_meta m WHERE m.biz_type = 'rdm_req_change');

DROP PROCEDURE IF EXISTS p2_add_col_if_missing;
