-- ============================================================================
-- RDM 研发项目管理改造 (20261017)
--   1) 删除工程专有表(物资/设备/劳动力/安全质量/旧验收/进度)
--   2) 表名 pm_* -> rdm_* (游标批量, 幂等)
--   3) 字段改造(技术栈/仓库/产品负责人/版本/迭代周期) + 新表(需求/缺陷/迭代/发布)
--   4) 组织: 研发部下建产品/前端/后端/测试/运维组, 演示员工整体搬迁, 旧工程部门清除
--   5) 角色改名 + 权限码 pm: -> rdm: (删除物资/设备/安全, 新增研发四模块)
--   6) 菜单: 工程项目管理 -> 研发项目管理, URL /pms -> /rdm, 删除三模块, 新增四模块
-- 幂等: 可重复执行
-- ============================================================================

-- ---------------------------------------------------------------- 1) 删表
SET FOREIGN_KEY_CHECKS = 0;
DROP TABLE IF EXISTS pm_material;
DROP TABLE IF EXISTS pm_material_record;
DROP TABLE IF EXISTS pm_equipment;
DROP TABLE IF EXISTS pm_equipment_record;
DROP TABLE IF EXISTS pm_labor_record;
DROP TABLE IF EXISTS pm_safety_check;
DROP TABLE IF EXISTS pm_acceptance;
DROP TABLE IF EXISTS pm_progress;

-- ------------------------------------------------- 2) pm_* -> rdm_* (批量)
DROP PROCEDURE IF EXISTS rdm_rename_tables;
DELIMITER $$
CREATE PROCEDURE rdm_rename_tables()
BEGIN
  DECLARE done INT DEFAULT 0;
  DECLARE tname VARCHAR(64);
  DECLARE cur CURSOR FOR
    SELECT table_name FROM information_schema.tables
    WHERE table_schema = DATABASE() AND table_name LIKE 'pm\_%';
  DECLARE CONTINUE HANDLER FOR NOT FOUND SET done = 1;
  OPEN cur;
  read_loop: LOOP
    FETCH cur INTO tname;
    IF done THEN LEAVE read_loop; END IF;
    SET @newname = CONCAT('rdm', SUBSTRING(tname, 3));
    SET @exists = (SELECT COUNT(*) FROM information_schema.tables
                   WHERE table_schema = DATABASE() AND table_name = @newname);
    IF @exists = 0 THEN
      SET @sql = CONCAT('RENAME TABLE `', tname, '` TO `', @newname, '`');
      PREPARE st FROM @sql; EXECUTE st; DEALLOCATE PREPARE st;
    END IF;
  END LOOP;
  CLOSE cur;
END$$
DELIMITER ;
CALL rdm_rename_tables();
DROP PROCEDURE rdm_rename_tables;

-- --------------------------------------- 3) 项目表字段改造(研发语义)
SET @has = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_project' AND column_name = 'tech_stack');
SET @ddl = IF(@has = 0, '
  ALTER TABLE rdm_project
    ADD COLUMN tech_stack      VARCHAR(200) NULL COMMENT ''技术栈'' AFTER project_type,
    ADD COLUMN repo_url        VARCHAR(200) NULL COMMENT ''代码仓库'' AFTER tech_stack,
    ADD COLUMN product_owner_id BIGINT NULL COMMENT ''产品负责人'' AFTER manager_user_id,
    ADD COLUMN current_version VARCHAR(30) NULL COMMENT ''当前版本'' AFTER product_owner_id,
    ADD COLUMN iteration_cycle INT DEFAULT 2 COMMENT ''迭代周期(周)'' AFTER current_version', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- 项目类型改研发语义(演示数据迁移)
UPDATE rdm_project SET project_type = 'PRODUCT'  WHERE project_type = 'HOUSE_BUILD';
UPDATE rdm_project SET project_type = 'WEB'      WHERE project_type = 'MUNICIPAL';
UPDATE rdm_project SET project_type = 'APP'      WHERE project_type = 'MECHANICAL';
UPDATE rdm_project SET project_type = 'DATA'     WHERE project_type = 'DECORATION';

-- ------------------------------------------------- 4) 新表: 研发四模块
CREATE TABLE IF NOT EXISTS rdm_requirement (
  requirement_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  req_code       VARCHAR(50) NOT NULL UNIQUE COMMENT '需求编号 REQ-xxx',
  project_id     BIGINT NOT NULL COMMENT '所属项目',
  iteration_id   BIGINT NULL COMMENT '所属迭代',
  title          VARCHAR(200) NOT NULL COMMENT '需求标题',
  req_type       VARCHAR(20) DEFAULT 'FUNC' COMMENT 'FUNC功能/PERF性能/TECH技术/INTERFACE接口',
  priority       VARCHAR(10) DEFAULT 'MEDIUM' COMMENT 'HIGH/MEDIUM/LOW',
  source         VARCHAR(30) DEFAULT 'INTERNAL' COMMENT '来源: 客户/内部/竞品/监管',
  status         VARCHAR(20) DEFAULT 'DRAFT' COMMENT 'DRAFT/REVIEWING/APPROVED/DEV/TESTING/DONE/REJECTED',
  owner_id       BIGINT NULL COMMENT '需求负责人',
  plan_finish    DATE NULL COMMENT '计划完成',
  description    VARCHAR(2000) COMMENT '需求描述',
  criteria       VARCHAR(1000) COMMENT '验收标准',
  create_by      BIGINT NULL,
  create_time    DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_req_proj (project_id), KEY idx_req_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='研发需求';

CREATE TABLE IF NOT EXISTS rdm_bug (
  bug_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  bug_code     VARCHAR(50) NOT NULL UNIQUE COMMENT '缺陷编号 BUG-xxx',
  project_id   BIGINT NOT NULL,
  iteration_id BIGINT NULL,
  title        VARCHAR(200) NOT NULL,
  module_name  VARCHAR(80) NULL COMMENT '所属模块',
  severity     VARCHAR(20) DEFAULT 'MAJOR' COMMENT 'BLOCKER/MAJOR/MINOR/TRIVIAL',
  status       VARCHAR(20) DEFAULT 'NEW' COMMENT 'NEW/ASSIGNED/FIXED/VERIFIED/CLOSED/REJECTED',
  found_by     BIGINT NULL COMMENT '发现人',
  assignee_id  BIGINT NULL COMMENT '处理人',
  found_date   DATE NULL,
  due_date     DATE NULL,
  description  VARCHAR(2000),
  solution     VARCHAR(1000) COMMENT '处理方案',
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_bug_proj (project_id), KEY idx_bug_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='研发缺陷';

CREATE TABLE IF NOT EXISTS rdm_iteration (
  iteration_id BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id   BIGINT NOT NULL,
  iter_name    VARCHAR(100) NOT NULL COMMENT '迭代名称',
  goal         VARCHAR(500) COMMENT '迭代目标',
  start_date   DATE NULL,
  end_date     DATE NULL,
  status       VARCHAR(20) DEFAULT 'PLANNING' COMMENT 'PLANNING/ACTIVE/DONE',
  progress     INT DEFAULT 0 COMMENT '完成度%',
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_iter_proj (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='研发迭代(Sprint)';

CREATE TABLE IF NOT EXISTS rdm_release (
  release_id   BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id   BIGINT NOT NULL,
  version_no   VARCHAR(30) NOT NULL COMMENT '版本号 v1.0.0',
  title        VARCHAR(200) COMMENT '发布标题',
  env          VARCHAR(20) DEFAULT 'PROD' COMMENT 'DEV/TEST/PROD',
  status       VARCHAR(20) DEFAULT 'PLANNING' COMMENT 'PLANNING/TESTING/RELEASED/ROLLBACK',
  release_date DATE NULL COMMENT '发布日期',
  content      VARCHAR(2000) COMMENT '发布说明',
  publisher_id BIGINT NULL COMMENT '发布人',
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_rel_proj (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='版本发布';

-- ------------------------------------------------- 5) 组织: 研发部子部门
INSERT INTO aoa_dept (dept_id, dept_name, parent_id, dept_create) VALUES
  (19, '产品组',   2, NOW()),
  (20, '前端组',   2, NOW()),
  (21, '后端组',   2, NOW()),
  (22, '测试组',   2, NOW()),
  (23, '运维组',   2, NOW())
ON DUPLICATE KEY UPDATE dept_name = VALUES(dept_name), parent_id = VALUES(parent_id);

-- 演示员工整体搬迁到研发组织树
UPDATE aoa_user SET dept_id = 2  WHERE user_id = 65;    -- 王振华 研发中心总监
UPDATE aoa_user SET dept_id = 19 WHERE user_id IN (66, 77, 68); -- 张宏/苏娜/陈立 产品组
UPDATE aoa_user SET dept_id = 20 WHERE user_id IN (74); -- 杨浩 前端组
UPDATE aoa_user SET dept_id = 21 WHERE user_id IN (67, 73, 75); -- 李伟/赵凯/陆强 后端组
UPDATE aoa_user SET dept_id = 22 WHERE user_id IN (76, 79, 72); -- 韩冰/田宇/马晓东 测试组
UPDATE aoa_user SET dept_id = 23 WHERE user_id IN (78, 71); -- 吴军/郭建 运维组
UPDATE aoa_employee SET dept_id = (SELECT dept_id FROM aoa_user u WHERE u.user_name = aoa_employee.username)
WHERE username IN ('wangzhenhua','zhanghong','liwei','chenli','zhaokai','yanghao','luqiang','hanbing','suna','wujun','tianyu','guojian','maxiaodong');

-- 项目归属迁到研发组
UPDATE rdm_project SET team_id = 21 WHERE project_id = 1;
UPDATE rdm_project SET team_id = 20 WHERE project_id = 2;
UPDATE rdm_project SET team_id = 19 WHERE project_id = 3;
UPDATE rdm_project SET team_id = 21 WHERE team_id IS NULL OR team_id NOT IN (2,19,20,21,22,23);
SET FOREIGN_KEY_CHECKS = 1;

-- 清除旧工程部门(已无人员)
DELETE FROM aoa_dept WHERE dept_id IN (12, 13, 14, 17, 18)
  AND NOT EXISTS (SELECT 1 FROM aoa_user u WHERE u.dept_id = aoa_dept.dept_id);
SET @dept_child = (SELECT COUNT(*) FROM aoa_dept WHERE parent_id = 11);
SET @dept_user  = (SELECT COUNT(*) FROM aoa_user WHERE dept_id IN (11,12,13,14));
SET @del11 = IF(@dept_child = 0 AND @dept_user = 0, 'DELETE FROM aoa_dept WHERE dept_id = 11', 'SELECT 1');
PREPARE s3 FROM @del11; EXECUTE s3; DEALLOCATE PREPARE s3;

-- ------------------------------------------------- 6) 角色改名(研发语义)
UPDATE aoa_role_ SET role_name = '研发中心总监',   role_code = 'RD_DIRECTOR'    WHERE role_id = 14;
UPDATE aoa_role_ SET role_name = '研发项目经理',   role_code = 'PROJECT_MANAGER' WHERE role_id = 15;
UPDATE aoa_role_ SET role_name = '产品需求主管',   role_code = 'RD_PRODUCT'      WHERE role_id = 16;
UPDATE aoa_role_ SET role_name = '运维工程师',     role_code = 'RD_DEVOPS'       WHERE role_id = 18;
UPDATE aoa_role_ SET role_name = '质量测试工程师', role_code = 'RD_QA'           WHERE role_id = 19;

-- ------------------------------------------------- 7) 权限码 pm: -> rdm:
UPDATE aoa_permission SET permission_code = REPLACE(permission_code, 'pm:', 'rdm:')
WHERE permission_code LIKE 'pm:%';
DELETE FROM aoa_role_permission WHERE permission_id IN (
  SELECT permission_id FROM aoa_permission WHERE permission_code LIKE 'rdm:material:%'
     OR permission_code LIKE 'rdm:equipment:%' OR permission_code LIKE 'rdm:safety:%');
DELETE FROM aoa_permission WHERE permission_code LIKE 'rdm:material:%'
   OR permission_code LIKE 'rdm:equipment:%' OR permission_code LIKE 'rdm:safety:%';

UPDATE aoa_permission SET module = 'rdm' WHERE module = 'pms';

INSERT INTO aoa_permission (permission_id, permission_code, permission_name, module) VALUES
  (126, 'rdm:requirement:read',  '查看研发需求', 'rdm'),
  (127, 'rdm:requirement:write', '维护研发需求', 'rdm'),
  (128, 'rdm:bug:read',          '查看缺陷',     'rdm'),
  (129, 'rdm:bug:write',         '维护缺陷',     'rdm'),
  (130, 'rdm:iteration:read',    '查看迭代',     'rdm'),
  (131, 'rdm:iteration:write',   '维护迭代',     'rdm'),
  (132, 'rdm:release:read',      '查看版本发布', 'rdm'),
  (133, 'rdm:release:write',     '维护版本发布', 'rdm')
ON DUPLICATE KEY UPDATE permission_name = VALUES(permission_name);

-- 新权限授予相关角色(研发总监/项目经理/产品/QA)
-- 注意：不要授予 role_id = 3（普通员工），否则人事/财务/行政等非研发员工会看到研发菜单
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_id BETWEEN 126 AND 133
WHERE r.role_id IN (14, 15, 16, 19)
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

-- 菜单 perm_code 同步
UPDATE aoa_sys_menu SET perm_code = REPLACE(perm_code, 'pm:', 'rdm:') WHERE perm_code LIKE 'pm:%';

-- ------------------------------------------------- 8) 菜单改造
UPDATE aoa_sys_menu SET menu_name = '研发项目管理' WHERE menu_id = 73;
UPDATE aoa_sys_menu SET menu_url = REPLACE(menu_url, '/pms', '/rdm') WHERE menu_url LIKE '/pms%';
DELETE FROM aoa_sys_menu WHERE menu_id IN (83, 84, 86);   -- 物资管理/安全质量/设备管理

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code) VALUES
  (88, '需求管理', 'Document',    '/rdm/requirement', 73, 15, 2, 'C', 'true', 'rdm:requirement:read'),
  (89, '缺陷管理', 'Warning',     '/rdm/bug',         73, 16, 2, 'C', 'true', 'rdm:bug:read'),
  (90, '迭代管理', 'RefreshRight','/rdm/iteration',   73, 17, 2, 'C', 'true', 'rdm:iteration:read'),
  (91, '版本发布', 'Promotion',   '/rdm/release',     73, 18, 2, 'C', 'true', 'rdm:release:read')
ON DUPLICATE KEY UPDATE menu_name = VALUES(menu_name), menu_url = VALUES(menu_url);

-- 相关角色追加新菜单（不含 role_id = 3 普通员工）
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 88)
WHERE role_id IN (14, 15, 16) AND NOT JSON_CONTAINS(menu_ids, '88', '$');
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 89)
WHERE role_id IN (14, 15, 16, 19) AND NOT JSON_CONTAINS(menu_ids, '89', '$');
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 90)
WHERE role_id IN (14, 15, 16) AND NOT JSON_CONTAINS(menu_ids, '90', '$');
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 91)
WHERE role_id IN (14, 15, 16) AND NOT JSON_CONTAINS(menu_ids, '91', '$');

-- ------------------------------------------------- 9) 流程定义 biz_type 同步
SET @has_biz = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'aoa_process_definition' AND column_name = 'biz_type');
SET @upd = IF(@has_biz > 0,
  "UPDATE aoa_process_definition SET biz_type = REPLACE(biz_type, 'pm_', 'rdm_') WHERE biz_type LIKE 'pm\\_%'",
  'SELECT 1');
PREPARE s2 FROM @upd; EXECUTE s2; DEALLOCATE PREPARE s2;

-- ------------------------------------------------- 10) 任务关联需求(需求拆解)
SET @has = (SELECT COUNT(*) FROM information_schema.columns
  WHERE table_schema = DATABASE() AND table_name = 'rdm_project_task' AND column_name = 'requirement_id');
SET @ddl = IF(@has = 0,
  'ALTER TABLE rdm_project_task ADD COLUMN requirement_id BIGINT NULL COMMENT ''关联需求'' AFTER parent_id',
  'SELECT 1');
PREPARE s4 FROM @ddl; EXECUTE s4; DEALLOCATE PREPARE s4;

-- ------------------------------------------------- 11) 进度计量表(保留模块, 重建为 rdm_)
CREATE TABLE IF NOT EXISTS rdm_progress (
  progress_id    BIGINT NOT NULL AUTO_INCREMENT,
  project_id     BIGINT       NOT NULL,
  contract_id    BIGINT       NULL COMMENT '计量对应的合同',
  period         VARCHAR(10)  NOT NULL COMMENT '所属月份 2026-09',
  plan_value     DECIMAL(14,2) NULL COMMENT '本月计划产值',
  actual_value   DECIMAL(14,2) NOT NULL DEFAULT 0 COMMENT '本月完成产值(计量)',
  percent        DECIMAL(5,2)  NULL COMMENT '累计形象进度%',
  description    VARCHAR(1000) NULL COMMENT '形象进度说明',
  status         VARCHAR(20)  NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  process_id     BIGINT       NULL,
  create_by      BIGINT       NULL,
  create_time    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time    DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (progress_id),
  UNIQUE KEY uk_progress (project_id, period),
  KEY idx_progress_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='进度与计量报量';
