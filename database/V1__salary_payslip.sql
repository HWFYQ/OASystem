-- ============================================================
-- 工资条（Salary / Payslip）模块初始化脚本
-- 在已有 OA 数据库上执行一次即可
-- ============================================================

-- 1. 工资条主表
CREATE TABLE IF NOT EXISTS `aoa_payslip` (
    `payslip_id`        BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '工资条ID',
    `user_id`           BIGINT          NOT NULL COMMENT '员工用户ID',
    `employee_no`       VARCHAR(30)              COMMENT '员工工号',
    `employee_name`     VARCHAR(50)              COMMENT '员工姓名',
    `year`              INT             NOT NULL COMMENT '年份',
    `month`             INT             NOT NULL COMMENT '月份',
    `title`             VARCHAR(100)    NOT NULL COMMENT '工资条标题',
    `gross_amount`      DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '应发合计',
    `deduction_amount`  DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '应扣合计',
    `net_amount`        DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '实发合计',
    `published`         TINYINT         NOT NULL DEFAULT 0 COMMENT '是否已发布：0未发布 1已发布',
    `read_flag`         TINYINT         NOT NULL DEFAULT 0 COMMENT '员工是否已读：0未读 1已读',
    `read_time`         DATETIME                 COMMENT '已读时间',
    `create_by`         BIGINT                   COMMENT '创建人ID',
    `create_time`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    `update_time`       DATETIME                 COMMENT '更新时间',
    UNIQUE KEY `uk_user_year_month` (`user_id`, `year`, `month`),
    KEY `idx_year_month` (`year`, `month`),
    KEY `idx_user_id` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工资条主表';

-- 2. 工资条薪酬项目明细表
CREATE TABLE IF NOT EXISTS `aoa_payslip_item` (
    `item_id`       BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '明细ID',
    `payslip_id`    BIGINT          NOT NULL COMMENT '工资条ID',
    `item_name`     VARCHAR(50)     NOT NULL COMMENT '项目名称',
    `item_code`     VARCHAR(50)              COMMENT '项目编码',
    `item_type`     VARCHAR(10)     NOT NULL COMMENT '类型：EARN应发 / DEDUCT应扣',
    `amount`        DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '金额',
    `remark`        VARCHAR(200)             COMMENT '说明/取数配置',
    `sort_order`    INT             NOT NULL DEFAULT 0 COMMENT '排序号',
    KEY `idx_payslip_id` (`payslip_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='工资条薪酬项目明细';

-- 3. 菜单：一级“薪资管理” + 二级“工资条管理”
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`) VALUES
(50,'薪资管理','Money','/salary',              0, 12, 1, 'M','true','salary'),
(51,'工资条管理','DocumentChecked','/salary/payslip', 50, 1, 2, 'C','true','salary:payslip:read')
ON DUPLICATE KEY UPDATE `menu_name` = VALUES(`menu_name`), `menu_url` = VALUES(`menu_url`), `is_show` = 'true';

-- 4. 操作权限点
INSERT INTO `aoa_permission` (`permission_code`, `permission_name`, `module`, `description`) VALUES
('salary:payslip:read',  '查看工资条', 'salary', '查看工资条列表与详情'),
('salary:payslip:write', '维护工资条', 'salary', '新增、修改、删除、发布工资条'),
('salary:payslip:send',  '发送工资条', 'salary', '批量发送工资条到员工邮箱')
ON DUPLICATE KEY UPDATE `permission_name` = VALUES(`permission_name`), `description` = VALUES(`description`);

-- 5. 给财务专员角色授权权限点
INSERT INTO `aoa_role_permission` (`role_id`, `permission_id`)
SELECT 6, `permission_id` FROM `aoa_permission`
WHERE `permission_code` IN ('salary:payslip:read', 'salary:payslip:write', 'salary:payslip:send')
ON DUPLICATE KEY UPDATE `role_id` = `role_id`;

-- 6. 给财务专员角色追加菜单
UPDATE `aoa_role_` SET `menu_ids` = '[1,3,15,16,17,4,18,19,33,34,5,20,21,6,7,22,23,8,24,25,26,27,9,29,30,10,31,32,37,50,51]' WHERE `role_id` = 6;
