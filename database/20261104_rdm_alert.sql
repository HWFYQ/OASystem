-- =====================================================================
-- 经营预警：台账 + 处理闭环
-- 日期：2026-11-04
--
-- 为什么不用 IM 消息推送：
--   1) aoa_im_message 必须挂在 conversation 上，机器人生成消息要么污染群聊、
--      要么给每人单独开一个"系统通知"会话，两种都不干净；
--   2) 聊天消息没有状态机。预警的价值在于"这件事有人认领了吗"，
--      发出去就沉底的消息做不到闭环；
--   3) 消息服务是独立微服务，跨库直插等于绕过它的业务逻辑。
--
--   所以自建台账，配 status（PENDING/HANDLED/IGNORED）+ 处理人 + 处理意见。
--   要接 IM 时实现一个 AlertPushChannel 即可，台账是事实来源，IM 只是通知渠道。
--
-- 幂等：uk(biz_date, alert_type, target_id, receiver_id)。
--   同一天同一件事不会重复生成——定时任务重跑、手点"立即生成"都安全。
-- =====================================================================

/*
 * 注意表名：rdm_alert 已经被运维监控告警占用（Prometheus/Zabbix/ELK、工单、认领）。
 * 那是"服务器炸了"的告警，这里是"这单钱要不上来了"的预警，两者受众和生命周期都不同，
 * 不能挤在一张表里。用 rdm_risk_alert 明确区分。
 */
CREATE TABLE IF NOT EXISTS rdm_risk_alert (
  alert_id      BIGINT AUTO_INCREMENT PRIMARY KEY,
  biz_date      DATE NOT NULL COMMENT '批次日期，一天一批',
  alert_type    VARCHAR(40) NOT NULL COMMENT 'UNBILLED/OVERDUE/OVERSPEND/PAYMENT_PENDING/RETENTION_DUE',
  alert_level   VARCHAR(10) NOT NULL DEFAULT 'WARN' COMMENT 'BLOCK 必须处理 / WARN 知情即可',
  title         VARCHAR(200) NOT NULL,
  content       VARCHAR(500) NOT NULL,
  amount        DECIMAL(14,2) NOT NULL DEFAULT 0,
  project_id    BIGINT DEFAULT NULL,
  target_type   VARCHAR(30) NOT NULL DEFAULT 'PROJECT',
  target_id     BIGINT NOT NULL DEFAULT 0,
  receiver_id   BIGINT NOT NULL DEFAULT 0 COMMENT '责任人，0 表示未指派',
  receiver_name VARCHAR(50) DEFAULT NULL,
  receiver_role VARCHAR(30) DEFAULT NULL COMMENT 'MANAGER 项目经理',
  route         VARCHAR(200) DEFAULT NULL COMMENT '前端跳转路径',
  status        VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/HANDLED/IGNORED',
  handle_by     BIGINT DEFAULT NULL,
  handle_time   DATETIME DEFAULT NULL,
  handle_remark VARCHAR(300) DEFAULT NULL,
  push_channel  VARCHAR(20) NOT NULL DEFAULT 'INBOX' COMMENT 'INBOX 站内台账',
  push_time     DATETIME DEFAULT NULL,
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_risk_alert (biz_date, alert_type, target_id, receiver_id),
  KEY idx_risk_receiver (receiver_id, status),
  KEY idx_risk_date (biz_date, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='经营预警台账';

-- ---------------------------------------------------------------------
-- 权限 + 菜单
-- ---------------------------------------------------------------------
INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:alert:read', '经营预警查看', 'rdm', '查看自己或全部的预警提醒'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:alert:read');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:alert:handle', '经营预警处理', 'rdm', '认领、处理、忽略预警'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:alert:handle');

INSERT INTO aoa_permission (permission_code, permission_name, module, description)
SELECT 'rdm:alert:generate', '经营预警生成', 'rdm', '手动触发预警生成（定时任务同源）'
WHERE NOT EXISTS (SELECT 1 FROM aoa_permission WHERE permission_code = 'rdm:alert:generate');

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT r.role_id, p.permission_id
FROM aoa_role_ r CROSS JOIN aoa_permission p
WHERE p.permission_code LIKE 'rdm:alert:%'
  AND (r.role_id = 1
       OR (r.role_id IN (14, 15, 16) AND p.permission_code = 'rdm:alert:read')
       OR (r.role_id IN (14, 15) AND p.permission_code = 'rdm:alert:handle')
       OR (r.role_id = 14 AND p.permission_code = 'rdm:alert:generate'))
  AND NOT EXISTS (SELECT 1 FROM aoa_role_permission rp
                  WHERE rp.role_id = r.role_id AND rp.permission_id = p.permission_id);

INSERT INTO aoa_sys_menu (menu_id, menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT 125, '经营预警', 'Bell', '/rdm/alert', 100, 14, 2, 'C', '1', 'rdm:alert:read'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_id = 125);

UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(menu_ids, '$', 125)
WHERE role_id IN (1, 14, 15, 16) AND JSON_CONTAINS(menu_ids, '100') AND NOT JSON_CONTAINS(menu_ids, '125');

-- ---------------------------------------------------------------------
-- 验证
-- ---------------------------------------------------------------------
SELECT role_id, JSON_CONTAINS(menu_ids, '125') AS has_alert_menu FROM aoa_role_ WHERE role_id IN (1, 14, 15, 16);
SELECT p.project_id, p.project_name, p.manager_user_id, u.user_realname,
       (p.contract_amount + p.change_amount) - IFNULL(r.total, 0) AS unbilled
FROM rdm_project p
LEFT JOIN aoa_user u ON u.user_id = p.manager_user_id
LEFT JOIN (SELECT project_id, SUM(amount) AS total FROM rdm_receivable
           WHERE status <> 'CANCELLED' GROUP BY project_id) r ON r.project_id = p.project_id
WHERE p.status <> 'CLOSED';
