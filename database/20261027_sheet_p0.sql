-- ============================================================================
-- 智能表格 P0：元数据底座 + 任务表（rdm_project_task）注册 + 菜单权限
-- 口径：能力基线 = 飞书免费版 ∪ 钉钉免费版，预算 0
-- 约定：
--   1) MAPPED 模式：sheet_table.config.from 定义 FROM/JOIN 子句，sheet_field.source_column
--      是 SQL 片段（可带表别名），写入只允许「纯列名 + is_writable=1」的字段；
--   2) source_column 里的表达式一律只读（is_writable=0），不参与写操作；
--   3) 行级可见复用 RdmScope.visibleProjectIds（scope_type=RDM_PROJECT）。
-- 幂等：可重复执行
-- ============================================================================

-- ------------------------------------------------ 1) 表（数据源）注册
CREATE TABLE IF NOT EXISTS sheet_table (
  table_id      BIGINT NOT NULL AUTO_INCREMENT,
  table_code    VARCHAR(64)  NOT NULL COMMENT 'PLAN/TASK/MINE/自定义',
  table_name    VARCHAR(120) NOT NULL,
  source_type   VARCHAR(20)  NOT NULL DEFAULT 'MAPPED' COMMENT 'MAPPED=映射业务表 NATIVE=自建',
  source_table  VARCHAR(64)  DEFAULT NULL COMMENT 'MAPPED 时的真实表名',
  adapter_bean  VARCHAR(64)  DEFAULT NULL COMMENT 'Adapter 实现名，如 rdmTaskAdapter',
  scope_type    VARCHAR(32)  DEFAULT NULL COMMENT '行级可见策略，如 RDM_PROJECT',
  config        JSON         DEFAULT NULL COMMENT '{"from":"... JOIN ...","pk":"t.task_id"}',
  icon          VARCHAR(40)  DEFAULT NULL,
  status        VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
  is_deleted    TINYINT      NOT NULL DEFAULT 0,
  create_by     BIGINT       DEFAULT NULL,
  create_time   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME     NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (table_id),
  UNIQUE KEY uk_table_code (table_code)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能表格-表注册';

-- ------------------------------------------------ 2) 字段定义
CREATE TABLE IF NOT EXISTS sheet_field (
  field_id      BIGINT NOT NULL AUTO_INCREMENT,
  table_id      BIGINT NOT NULL,
  field_key     VARCHAR(64)   NOT NULL COMMENT '列标识',
  field_name    VARCHAR(120)  NOT NULL COMMENT '列显示名',
  group_name    VARCHAR(120)  DEFAULT NULL COMMENT '列分组（多级表头），如 一、任务规划',
  group_sort    INT NOT NULL DEFAULT 0,
  field_type    VARCHAR(32)   NOT NULL COMMENT 'TEXT/NUMBER/DATE/SELECT/MULTI/USER/PROGRESS/FILE/AUTONO/LINK/LOOKUP/ROLLUP/FORMULA/AI',
  source_column VARCHAR(500)  DEFAULT NULL COMMENT 'MAPPED 时 SQL 片段（可带别名；表达式只读）',
  config        JSON          DEFAULT NULL COMMENT '类型配置：options/displayExpr/segments/format 等',
  expression    VARCHAR(1000) DEFAULT NULL COMMENT 'FORMULA 表达式（白名单校验后落库）',
  depends       VARCHAR(500)  DEFAULT NULL COMMENT '依赖字段 key 列表，逗号分隔',
  sort          INT NOT NULL DEFAULT 0,
  is_primary    TINYINT NOT NULL DEFAULT 0 COMMENT '主列（不可删除）',
  is_required   TINYINT NOT NULL DEFAULT 0,
  is_writable   TINYINT NOT NULL DEFAULT 1 COMMENT '0=只读（表达式/系统列）',
  perm_codes    VARCHAR(300)  DEFAULT NULL COMMENT '列级权限：有该 perm_code 才可见，空=所有人',
  is_deleted    TINYINT NOT NULL DEFAULT 0,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (field_id),
  UNIQUE KEY uk_field (table_id, field_key),
  KEY idx_field_table (table_id, sort)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能表格-字段定义';

-- ------------------------------------------------ 3) 视图
CREATE TABLE IF NOT EXISTS sheet_view (
  view_id     BIGINT NOT NULL AUTO_INCREMENT,
  table_id    BIGINT NOT NULL,
  view_type   VARCHAR(20)  NOT NULL COMMENT 'GRID/KANBAN/GANTT/CALENDAR/GALLERY/FORM',
  view_name   VARCHAR(120) NOT NULL,
  config      JSON DEFAULT NULL COMMENT '{filters,sorts,group_by,row_color,row_height,columns:[{key,visible,width,order}],gantt:{...},kanban:{group_field}}',
  is_personal TINYINT NOT NULL DEFAULT 0 COMMENT '1=个人视图',
  owner_id    BIGINT DEFAULT NULL,
  is_default  TINYINT NOT NULL DEFAULT 0,
  sort        INT NOT NULL DEFAULT 0,
  is_deleted  TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (view_id),
  KEY idx_view_table (table_id, is_personal, owner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='智能表格-视图';

-- ------------------------------------------------ 4) 注册「任务视图」= rdm_project_task
INSERT IGNORE INTO sheet_table
  (table_code, table_name, source_type, source_table, adapter_bean, scope_type, config, icon, status, create_by)
VALUES
  ('TASK', '项目任务', 'MAPPED', 'rdm_project_task', 'rdmTaskAdapter', 'RDM_PROJECT',
   JSON_OBJECT(
     'from', 'rdm_project_task t LEFT JOIN rdm_project p ON p.project_id = t.project_id LEFT JOIN aoa_user uo ON uo.user_id = t.owner_id LEFT JOIN aoa_user ua ON ua.user_id = t.assigner_id',
     'pk', 't.task_id',
     'projectFilter', 't.project_id'
   ),
   'Grid', 'ACTIVE', 1);

-- ------------------------------------------------ 5) 字段（列分组 = 多级表头）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'task_name', '任务名称', '一、基本信息', 1, 'TEXT', 't.task_name', NULL, 1, 1, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'task_type', '任务类型', '一、基本信息', 1, 'SELECT', 't.task_type',
       JSON_OBJECT('options', JSON_ARRAY(
         JSON_OBJECT('value','STAGE','label','阶段','colorToken','primary'),
         JSON_OBJECT('value','TASK','label','任务','colorToken','info'),
         JSON_OBJECT('value','MILESTONE','label','里程碑','colorToken','warning')
       )), 2, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'project_name', '所属项目', '一、基本信息', 1, 'TEXT', 'p.project_name', NULL, 3, 0, 0 FROM sheet_table WHERE table_code='TASK';

INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'status', '状态', '二、计划与进度', 2, 'SELECT', 't.status',
       JSON_OBJECT('options', JSON_ARRAY(
         JSON_OBJECT('value','NOT_STARTED','label','未开始','colorToken','info'),
         JSON_OBJECT('value','IN_PROGRESS','label','进行中','colorToken','primary'),
         JSON_OBJECT('value','SUSPENDED','label','已挂起','colorToken','warning'),
         JSON_OBJECT('value','DONE','label','已完成','colorToken','success')
       )), 10, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'progress', '进度', '二、计划与进度', 2, 'PROGRESS', 't.progress',
       JSON_OBJECT('segments', JSON_ARRAY(
         JSON_OBJECT('key','done','label','已完成','colorToken','success'),
         JSON_OBJECT('key','doing','label','进行中','colorToken','primary')
       )), 11, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'plan_start', '计划开始', '二、计划与进度', 2, 'DATE', 't.plan_start', NULL, 12, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'plan_end', '计划完成', '二、计划与进度', 2, 'DATE', 't.plan_end', NULL, 13, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'is_overdue', '逾期', '二、计划与进度', 2, 'SELECT',
       '(CASE WHEN t.status <> ''DONE'' AND t.plan_end IS NOT NULL AND t.plan_end < CURDATE() THEN 1 ELSE 0 END)',
       JSON_OBJECT('options', JSON_ARRAY(
         JSON_OBJECT('value','0','label','正常','colorToken','success'),
         JSON_OBJECT('value','1','label','已逾期','colorToken','danger')
       )), 14, 0, 0 FROM sheet_table WHERE table_code='TASK';

INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'owner_id', '负责人', '三、责任人', 3, 'USER', 't.owner_id',
       JSON_OBJECT('displayExpr','uo.user_realname'), 20, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'assigner_id', '指派人', '三、责任人', 3, 'USER', 't.assigner_id',
       JSON_OBJECT('displayExpr','ua.user_realname'), 21, 0, 1 FROM sheet_table WHERE table_code='TASK';

INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'estimated_hours', '预估工时(h)', '四、工作量', 4, 'NUMBER', 't.estimated_hours', NULL, 30, 0, 1 FROM sheet_table WHERE table_code='TASK';
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'consumed_hours', '已耗工时(h)', '四、工作量', 4, 'NUMBER',
       '(SELECT IFNULL(SUM(h.hours),0) FROM rdm_biz_log h WHERE h.biz_type = ''TASK'' AND h.log_type = ''PROGRESS'' AND h.biz_id = t.task_id)',
       NULL, 31, 0, 0 FROM sheet_table WHERE table_code='TASK';

-- ------------------------------------------------ 6) 默认视图（表格 + 看板）
INSERT INTO sheet_view (table_id, view_type, view_name, config, is_personal, is_default, sort)
SELECT t.table_id, v.view_type, v.view_name, v.config, 0, v.is_default, v.sort
FROM sheet_table t
JOIN (SELECT 'GRID' view_type, '全部任务' view_name, 1 is_default, 1 sort,
             JSON_OBJECT('row_height','medium',
                         'sorts', JSON_ARRAY(JSON_OBJECT('field','plan_end','order','asc')),
                         'row_color', JSON_OBJECT('field','is_overdue','rules',
                            JSON_ARRAY(JSON_OBJECT('value','1','colorToken','danger'))),
                         'columns', JSON_ARRAY()) config
      UNION ALL
      SELECT 'KANBAN', '看板（按状态）', 0, 2,
             JSON_OBJECT('group_field','status',
                         'columns', JSON_ARRAY('task_name','owner_id','plan_end','progress'))) v
WHERE t.table_code = 'TASK'
  AND NOT EXISTS (SELECT 1 FROM sheet_view x WHERE x.table_id = t.table_id AND x.view_type = v.view_type AND x.is_personal = 0);

-- ------------------------------------------------ 6a) 甘特需要的父任务字段（同时用于看板/甘特的层级）
INSERT IGNORE INTO sheet_field
  (table_id, field_key, field_name, group_name, group_sort, field_type, source_column, config, sort, is_primary, is_writable)
SELECT table_id, 'parent_id', '父任务', '一、基本信息', 1, 'NUMBER', 't.parent_id',
       JSON_OBJECT('ref', 'TASK.self'), 4, 0, 1 FROM sheet_table WHERE table_code='TASK';

-- ------------------------------------------------ 6b) 甘特视图：开始/结束/进度/父任务 + 卡片字段
INSERT INTO sheet_view (table_id, view_type, view_name, config, is_personal, is_default, sort)
SELECT t.table_id, 'GANTT', '甘特（计划）',
       JSON_OBJECT(
         'gantt', JSON_OBJECT('label','task_name','start','plan_start','end','plan_end',
                              'progress','progress','parent','parent_id'),
         'row_color', JSON_OBJECT('field','is_overdue','rules',
                            JSON_ARRAY(JSON_OBJECT('value','1','colorToken','danger'))),
         'columns', JSON_ARRAY('task_name','status','owner_id','plan_start','plan_end','progress','parent_id'),
         'sorts', JSON_ARRAY(JSON_OBJECT('field','plan_start','order','asc'))
       ),
       0, 0, 4
FROM sheet_table t
WHERE t.table_code = 'TASK'
  AND NOT EXISTS (SELECT 1 FROM (SELECT table_id, view_name FROM sheet_view) x
                  WHERE x.table_id = t.table_id AND x.view_name = '甘特（计划）');

-- 表格视图里不显示父任务列（演示"字段隐藏"：白名单为空 = 不过滤）
UPDATE sheet_view v JOIN sheet_table t ON t.table_id = v.table_id
SET v.config = JSON_SET(
      v.config,
      '$.columns',
      JSON_ARRAY(JSON_OBJECT('key','task_name','visible',1),
                 JSON_OBJECT('key','task_type','visible',1),
                 JSON_OBJECT('key','project_name','visible',1),
                 JSON_OBJECT('key','status','visible',1),
                 JSON_OBJECT('key','progress','visible',1),
                 JSON_OBJECT('key','plan_start','visible',1),
                 JSON_OBJECT('key','plan_end','visible',1),
                 JSON_OBJECT('key','is_overdue','visible',1),
                 JSON_OBJECT('key','owner_id','visible',1),
                 JSON_OBJECT('key','assigner_id','visible',1),
                 JSON_OBJECT('key','estimated_hours','visible',1),
                 JSON_OBJECT('key','consumed_hours','visible',1),
                 JSON_OBJECT('key','parent_id','visible',0)))
WHERE t.table_code = 'TASK' AND v.view_type = 'GRID';

-- ------------------------------------------------ 6b2) 分组视图：表格按负责人分组（组头计数为全量）
INSERT INTO sheet_view (table_id, view_type, view_name, config, is_personal, is_default, sort)
SELECT t.table_id, 'GRID', '按负责人分组',
       JSON_OBJECT('group_by', JSON_OBJECT('field', 'owner_id'),
                   'row_height', 'medium',
                   'sorts', JSON_ARRAY(JSON_OBJECT('field', 'plan_end', 'order', 'asc'))),
       0, 0, 3
FROM sheet_table t
WHERE t.table_code = 'TASK'
  AND NOT EXISTS (SELECT 1 FROM (SELECT table_id, view_name FROM sheet_view) x
                  WHERE x.table_id = t.table_id AND x.view_name = '按负责人分组');

-- ------------------------------------------------ 6c) 状态选项对齐真实数据
-- 注意：rdm_project_task.status 里同时存在 IN_PROGRESS(新) 与 DOING(历史) 两种"进行中"取值，
--       这里两个都收录（后者标"历史口径"），保证看板分组与筛选不漏数据；
--       数据口径统一请由业务方确认后统一刷成 IN_PROGRESS，表格侧不擅自改业务数据。
UPDATE sheet_field f JOIN sheet_table t ON t.table_id = f.table_id
SET f.config = JSON_OBJECT('options', JSON_ARRAY(
      JSON_OBJECT('value','NOT_STARTED','label','未开始','colorToken','info'),
      JSON_OBJECT('value','IN_PROGRESS','label','进行中','colorToken','primary'),
      JSON_OBJECT('value','DOING','label','进行中(历史口径)','colorToken','primary'),
      JSON_OBJECT('value','SUSPENDED','label','已挂起','colorToken','warning'),
      JSON_OBJECT('value','DONE','label','已完成','colorToken','success')))
WHERE t.table_code = 'TASK' AND f.field_key = 'status';

-- ------------------------------------------------ 7) 权限点
INSERT INTO `aoa_permission` (`permission_code`,`permission_name`,`module`,`description`) VALUES
  ('sheet:view:read','查看智能表格','sheet','查看计划/任务/我的工作台视图'),
  ('sheet:view:manage','管理视图','sheet','创建/编辑/删除共享视图'),
  ('sheet:record:write','编辑表格记录','sheet','新增/修改/删除记录（经业务校验）'),
  ('sheet:field:manage','管理字段','sheet','配置字段、公式与列分组'),
  ('sheet:rule:manage','管理表格自动化','sheet','配置表格相关的自动化流程')
ON DUPLICATE KEY UPDATE `permission_name`=VALUES(`permission_name`), `module`=VALUES(`module`), `description`=VALUES(`description`);

-- 全员可读
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('EMPLOYEE','DEPT_MANAGER','COMPANY_LEADER','ADMIN_SPECIALIST','SYS_ADMIN')
  AND p.permission_code = 'sheet:view:read';

-- 研发三角色：读写 + 视图管理 + 字段配置
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_id IN (14,15,16)
  AND p.permission_code IN ('sheet:view:read','sheet:record:write','sheet:view:manage','sheet:field:manage');

-- 管理员：全量
INSERT IGNORE INTO `aoa_role_permission` (`role_id`,`permission_id`)
SELECT r.role_id, p.permission_id
FROM `aoa_role_` r JOIN `aoa_permission` p
WHERE r.role_code IN ('SYS_ADMIN','ADMIN_SPECIALIST')
  AND p.permission_code IN ('sheet:view:read','sheet:record:write','sheet:view:manage','sheet:field:manage','sheet:rule:manage');

-- ------------------------------------------------ 8) 菜单：研发项目管理(73) 下挂「任务视图」
INSERT INTO `aoa_sys_menu` (`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`)
SELECT '任务视图', 'Grid', '/sheet/task', 73, 13, 2, 'C', 1, 'sheet:view:read'
WHERE NOT EXISTS (SELECT 1 FROM (SELECT menu_id FROM `aoa_sys_menu` WHERE menu_url = '/sheet/task') x);
