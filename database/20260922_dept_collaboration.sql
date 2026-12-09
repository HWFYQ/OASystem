-- 跨部门协作授权（临时项目组等场景）
-- 场景：研发部经理默认只能给本部门/子部门派活；经授权后，可给指定协作部门的员工派发任务。
-- 语义：from_dept_id 部门的经理，可查看并下发任务给 to_dept_id 部门（含其子孙部门）的员工。

CREATE TABLE IF NOT EXISTS aoa_dept_collaboration (
  collab_id     BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
  from_dept_id  BIGINT      NOT NULL COMMENT '被授权部门（获得可见/下发权限的部门）',
  to_dept_id    BIGINT      NOT NULL COMMENT '授权可见的目标部门',
  biz_type      VARCHAR(30) NOT NULL DEFAULT 'TASK' COMMENT '业务类型：TASK 任务派发',
  direction     VARCHAR(10) NOT NULL DEFAULT 'ONE_WAY' COMMENT 'ONE_WAY 单向授权 / BOTH 双向互派',
  start_date    DATE        NULL     COMMENT '生效日期，NULL 表示立即生效',
  end_date      DATE        NULL     COMMENT '失效日期，NULL 表示长期有效',
  status        TINYINT     NOT NULL DEFAULT 1 COMMENT '1 启用 0 停用',
  remark        VARCHAR(255) NULL    COMMENT '备注，如项目组名称',
  create_by     BIGINT      NULL,
  create_time   DATETIME    NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME    NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_from_to_biz (from_dept_id, to_dept_id, biz_type),
  KEY idx_from_dept (from_dept_id),
  KEY idx_to_dept (to_dept_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='跨部门协作授权';

-- 权限码：管理跨部门协作授权
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'system:collab:manage', '跨部门协作授权', 'system', '配置部门之间的协作可见范围，用于跨部门任务派发'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'system:collab:manage');

-- 授权给系统管理员(1) 与公司领导(7)
INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r
JOIN aoa_permission p ON p.permission_code = 'system:collab:manage'
WHERE r.role_id IN (1, 7)
  AND NOT EXISTS (
    SELECT 1 FROM aoa_role_permission rp
    WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id
  );

-- 菜单：系统管理 > 跨部门协作
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '跨部门协作', 'Connection', '/system/dept-collaboration', 2, 98, 2, 'C', 'true', 'system:collab'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_url = '/system/dept-collaboration');
