-- ============================================================================
-- 需求管理增强（20261021）：状态机闭环 + 评审进流程中心 + 提测/验收 + 操作留痕 + 附件
--   1) 需求主表新增阶段/评审/测试/验收/关闭字段
--   2) rdm_requirement_review  评审记录（评审人、结论、意见、关联流程任务）
--   3) rdm_requirement_log     操作日志（字段级 diff，支撑详情页时间线）
--   4) rdm_requirement_file    需求附件（复用文件中心 aoa_file_list）
--   5) rdm_requirement_stage_log 补齐 remark
--   6) rdm_test_case / rdm_bug 增加 requirement_id，打通「需求→用例→缺陷」追溯
--   7) 权限码：rdm:requirement:review / :test / :accept
--   8) 流程定义：rdm_req_review（产品负责人 → 技术负责人，串行两节点）
--   9) 历史数据 stage 初始化
-- 说明：加列统一走 add_col_if_missing 存储过程，脚本可重复执行。
-- 执行：mysql -uroot -p123456 -D oasys -e "source <本文件绝对路径>"
-- ============================================================================

-- ---------------------------------------------------------------- 0) 备份
CREATE TABLE IF NOT EXISTS bak_rdm_requirement_20261021 AS SELECT * FROM rdm_requirement;

DROP PROCEDURE IF EXISTS add_col_if_missing;
DELIMITER $$
CREATE PROCEDURE add_col_if_missing(IN p_table VARCHAR(64), IN p_col VARCHAR(64), IN p_ddl VARCHAR(500))
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.COLUMNS
                 WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = p_table AND COLUMN_NAME = p_col) THEN
    SET @ddl = CONCAT('ALTER TABLE ', p_table, ' ADD COLUMN ', p_ddl);
    PREPARE st FROM @ddl;
    EXECUTE st;
    DEALLOCATE PREPARE st;
  END IF;
END$$
DELIMITER ;

-- ---------------------------------------------------------------- 1) 需求主表
CALL add_col_if_missing('rdm_requirement', 'stage',             "stage VARCHAR(20) DEFAULT 'WAIT' COMMENT '阶段: WAIT/PLANNED/DEVELOPING/TESTING/ACCEPTING/RELEASED' AFTER status");
CALL add_col_if_missing('rdm_requirement', 'review_round',      "review_round INT DEFAULT 0 COMMENT '评审轮次（驳回重提 +1）'");
CALL add_col_if_missing('rdm_requirement', 'review_process_id', "review_process_id BIGINT NULL COMMENT '当前评审流程实例'");
CALL add_col_if_missing('rdm_requirement', 'tester_id',         "tester_id BIGINT NULL COMMENT '测试负责人'");
CALL add_col_if_missing('rdm_requirement', 'test_plan_id',     "test_plan_id BIGINT NULL COMMENT '提测生成的测试计划'");
CALL add_col_if_missing('rdm_requirement', 'test_pass_at',     "test_pass_at DATETIME NULL COMMENT '测试通过时间'");
CALL add_col_if_missing('rdm_requirement', 'accept_by',        "accept_by BIGINT NULL COMMENT '验收人'");
CALL add_col_if_missing('rdm_requirement', 'accept_time',      "accept_time DATETIME NULL COMMENT '验收通过时间'");
CALL add_col_if_missing('rdm_requirement', 'close_reason',     "close_reason VARCHAR(30) NULL COMMENT '关闭原因: DUPLICATE/POSTPONE/CANCEL/NOT_DO'");
CALL add_col_if_missing('rdm_requirement', 'update_time',      "update_time DATETIME NULL ON UPDATE CURRENT_TIMESTAMP");
CALL add_col_if_missing('rdm_requirement', 'attachment_count', "attachment_count INT DEFAULT 0 COMMENT '附件数'");

-- ---------------------------------------------------------------- 2) 评审记录
CREATE TABLE IF NOT EXISTS rdm_requirement_review (
  review_id      BIGINT       NOT NULL AUTO_INCREMENT,
  requirement_id BIGINT       NOT NULL,
  round          INT          NOT NULL DEFAULT 1 COMMENT '评审轮次',
  reviewer_id    BIGINT       NOT NULL,
  reviewer_role  VARCHAR(30)  NULL COMMENT 'PRODUCT_OWNER / TECH_LEAD',
  status         VARCHAR(20)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/PASS/REJECT',
  comment        VARCHAR(1000) NULL,
  process_id     BIGINT       NULL,
  task_id        BIGINT       NULL,
  review_time    DATETIME     NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (review_id),
  KEY idx_req (requirement_id),
  KEY idx_reviewer (reviewer_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求评审记录';

-- ---------------------------------------------------------------- 3) 操作日志
CREATE TABLE IF NOT EXISTS rdm_requirement_log (
  log_id         BIGINT       NOT NULL AUTO_INCREMENT,
  requirement_id BIGINT       NOT NULL,
  action         VARCHAR(30)  NOT NULL COMMENT 'CREATE/UPDATE/REVIEW/TEST/ACCEPT/CLOSE/FILE/COMMENT',
  field          VARCHAR(50)  NULL,
  old_value      VARCHAR(500) NULL,
  new_value      VARCHAR(500) NULL,
  operator_id    BIGINT       NULL,
  remark         VARCHAR(500) NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (log_id),
  KEY idx_req (requirement_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求操作日志';

-- ---------------------------------------------------------------- 4) 附件（文件中心 aoa_file_list）
CREATE TABLE IF NOT EXISTS rdm_requirement_file (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  requirement_id BIGINT       NOT NULL,
  file_id        BIGINT       NOT NULL COMMENT 'aoa_file_list.file_id',
  file_name      VARCHAR(255)  NULL,
  category       VARCHAR(20)  NOT NULL DEFAULT 'DOC' COMMENT 'DOC/PRD/PROTOTYPE/DESIGN/TEST/ACCEPT',
  upload_by      BIGINT       NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uk_req_file (requirement_id, file_id),
  KEY idx_req (requirement_id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '需求附件';

-- ---------------------------------------------------------------- 5) 状态流水补意见
CALL add_col_if_missing('rdm_requirement_stage_log', 'remark', "remark VARCHAR(255) NULL");

-- ---------------------------------------------------------------- 6) 追溯：用例 / 缺陷回挂需求
CALL add_col_if_missing('rdm_test_case', 'requirement_id', "requirement_id BIGINT NULL");
CALL add_col_if_missing('rdm_bug',       'requirement_id', "requirement_id BIGINT NULL");

-- ---------------------------------------------------------------- 7) 权限码
INSERT INTO aoa_permission (permission_code, permission_name, module, description) VALUES
  ('rdm:requirement:review', '评审需求', 'rdm', '需求评审：通过/驳回'),
  ('rdm:requirement:test',   '提测与测试结论', 'rdm', '提交测试、录入测试结果'),
  ('rdm:requirement:accept', '验收需求', 'rdm', '需求验收通过/打回');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code IN ('rdm:requirement:review', 'rdm:requirement:test', 'rdm:requirement:accept')
WHERE r.role_id IN (14, 15, 16, 19)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

-- ---------------------------------------------------------------- 7.2) 评审人需要有流程审批权限，否则在流程中心/需求详情页点审批会被 process:review 拦截
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code = 'process:review'
WHERE r.role_id IN (14, 15, 16, 19)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

-- ---------------------------------------------------------------- 8) 流程定义：需求评审
INSERT INTO aoa_process_definition (process_type, def_name, version, status, remark, create_time)
SELECT 'rdm_req_review', '需求评审', 1, 1, '需求评审：产品负责人 → 技术负责人（串行）', NOW()
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_definition d WHERE d.process_type = 'rdm_req_review');

INSERT INTO aoa_process_node (def_id, node_code, node_name, node_type, approver_strategy, approver_role, multi_mode, allow_transfer, allow_add_sign, sort_order)
SELECT d.def_id, 'PRODUCT_OWNER', '产品负责人评审', 'APPROVE', 'PROJECT_ROLE', 'PRODUCT_OWNER', 'SINGLE', 1, 1, 1
FROM aoa_process_definition d
WHERE d.process_type = 'rdm_req_review'
  AND NOT EXISTS (SELECT 1 FROM aoa_process_node n WHERE n.def_id = d.def_id AND n.node_code = 'PRODUCT_OWNER');

INSERT INTO aoa_process_node (def_id, node_code, node_name, node_type, approver_strategy, approver_role, multi_mode, allow_transfer, allow_add_sign, sort_order)
SELECT d.def_id, 'TECH_LEAD', '技术负责人评审', 'APPROVE', 'PROJECT_ROLE', 'TECH_LEAD', 'SINGLE', 1, 1, 2
FROM aoa_process_definition d
WHERE d.process_type = 'rdm_req_review'
  AND NOT EXISTS (SELECT 1 FROM aoa_process_node n WHERE n.def_id = d.def_id AND n.node_code = 'TECH_LEAD');

INSERT INTO aoa_process_node_link (def_id, source_node_code, target_node_code, is_default, sort_order)
SELECT d.def_id, 'PRODUCT_OWNER', 'TECH_LEAD', 1, 1
FROM aoa_process_definition d
WHERE d.process_type = 'rdm_req_review'
  AND NOT EXISTS (SELECT 1 FROM aoa_process_node_link l
                  WHERE l.def_id = d.def_id AND l.source_node_code = 'PRODUCT_OWNER');

INSERT INTO aoa_biz_form_meta (biz_type, biz_name, code_prefix, process_type, main_fields, title_rule, status, remark)
SELECT 'rdm_req_review', '需求评审单', 'RVR', 'rdm_req_review',
       '[{"key":"reqCode","type":"text","label":"需求编号"},{"key":"title","type":"text","label":"需求标题"},{"key":"projectName","type":"text","label":"所属项目"},{"key":"priority","type":"text","label":"优先级"}]',
       '需求评审：{title}', 1, '需求提交评审后进入流程中心，评审人待办可处理'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_form_meta m WHERE m.biz_type = 'rdm_req_review');

-- ---------------------------------------------------------------- 9) 历史数据 stage 初始化
UPDATE rdm_requirement SET stage = CASE status
  WHEN 'DRAFT' THEN 'WAIT'
  WHEN 'REVIEWING' THEN 'WAIT'
  WHEN 'APPROVED' THEN 'PLANNED'
  WHEN 'DEV' THEN 'DEVELOPING'
  WHEN 'TESTING' THEN 'TESTING'
  WHEN 'DONE' THEN 'RELEASED'
  ELSE 'WAIT' END
WHERE stage IS NULL OR stage = '' OR stage = 'WAIT';
