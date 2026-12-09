-- ============================================================
-- 工资条自动结算：薪酬档案 + 企业缴费参数 + 个税税率表 + 菜单
-- 在已有 OA 数据库上执行一次即可
-- 口径（2026-11-06 定稿）：
--   社保个人 = 社保缴费基数 × 个人比例合计（养老+医疗+失业）
--   公积金个人 = 公积金缴费基数 × 公积金个人比例
--   个税 = (当月应发合计 - 起征点 - 社保个人 - 公积金个人 - 专项附加扣除) × 税率 - 速算扣除数
-- ============================================================

-- 1. 员工薪酬档案（版本化：调薪插新记录，结算取生效日期最新的记录）
CREATE TABLE IF NOT EXISTS `aoa_salary_profile` (
    `profile_id`        BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '档案ID',
    `user_id`           BIGINT          NOT NULL COMMENT '员工用户ID',
    `basic_salary`      DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '基本工资',
    `post_salary`       DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '岗位工资',
    `social_base`       DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '社保缴费基数',
    `fund_base`         DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '公积金缴费基数',
    `special_deduction` DECIMAL(10,2)   NOT NULL DEFAULT 0 COMMENT '专项附加扣除（每月）',
    `effective_from`    DATE            NOT NULL COMMENT '生效日期',
    `remark`            VARCHAR(200)             COMMENT '备注（如调薪原因）',
    `create_by`         BIGINT                   COMMENT '创建人ID',
    `create_time`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    KEY `idx_user_effective` (`user_id`, `effective_from`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='员工薪酬档案';

-- 2. 企业缴费参数（键值式，财务专员可在页面查看口径）
CREATE TABLE IF NOT EXISTS `aoa_salary_param` (
    `param_id`      BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '参数ID',
    `param_code`    VARCHAR(50)     NOT NULL COMMENT '参数编码',
    `param_name`    VARCHAR(50)     NOT NULL COMMENT '参数名称',
    `param_value`   DECIMAL(10,6)   NOT NULL COMMENT '参数值（比例或金额）',
    `remark`        VARCHAR(200)             COMMENT '说明',
    UNIQUE KEY `uk_param_code` (`param_code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='薪酬缴费参数';

INSERT INTO `aoa_salary_param` (`param_code`, `param_name`, `param_value`, `remark`) VALUES
('SOCIAL_PENSION_RATE',      '养老保险个人比例', 0.080000, '社保缴费基数 × 比例，个人承担部分'),
('SOCIAL_MEDICAL_RATE',      '医疗保险个人比例', 0.020000, '社保缴费基数 × 比例，个人承担部分'),
('SOCIAL_UNEMPLOYMENT_RATE', '失业保险个人比例', 0.005000, '社保缴费基数 × 比例，个人承担部分'),
('FUND_RATE',                '公积金个人比例',   0.070000, '公积金缴费基数 × 比例，个人承担部分'),
('TAX_THRESHOLD',            '个税起征点',       5000.000000, '每月减除费用标准')
ON DUPLICATE KEY UPDATE `param_name` = VALUES(`param_name`), `remark` = VALUES(`remark`);

-- 3. 个税税率表（按月度应纳税所得额，超额累进）
CREATE TABLE IF NOT EXISTS `aoa_salary_tax_bracket` (
    `bracket_id`       BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '档位ID',
    `bracket_order`    INT             NOT NULL COMMENT '档位序号',
    `min_amount`       DECIMAL(12,2)   NOT NULL COMMENT '下限（不含）',
    `max_amount`       DECIMAL(12,2)            COMMENT '上限（含），NULL 为不封顶',
    `rate`             DECIMAL(6,4)    NOT NULL COMMENT '税率',
    `quick_deduction`  DECIMAL(12,2)   NOT NULL DEFAULT 0 COMMENT '速算扣除数',
    UNIQUE KEY `uk_bracket_order` (`bracket_order`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='个税税率表（月度）';

INSERT INTO `aoa_salary_tax_bracket` (`bracket_order`, `min_amount`, `max_amount`, `rate`, `quick_deduction`) VALUES
(1, 0.00,     3000.00,     0.0300, 0.00),
(2, 3000.00,  12000.00,    0.1000, 210.00),
(3, 12000.00, 25000.00,    0.2000, 1410.00),
(4, 25000.00, 35000.00,    0.2500, 2660.00),
(5, 35000.00, 55000.00,    0.3000, 4410.00),
(6, 55000.00, 80000.00,    0.3500, 7160.00),
(7, 80000.00, NULL,        0.4500, 15160.00)
ON DUPLICATE KEY UPDATE `min_amount` = VALUES(`min_amount`), `max_amount` = VALUES(`max_amount`),
                        `rate` = VALUES(`rate`), `quick_deduction` = VALUES(`quick_deduction`);

-- 4. 菜单：薪资管理下新增“薪酬档案”
INSERT INTO `aoa_sys_menu` (`menu_id`,`menu_name`,`menu_icon`,`menu_url`,`parent_id`,`sort_id`,`menu_grade`,`menu_type`,`is_show`,`perm_code`) VALUES
(126,'薪酬档案','Postcard','/salary/profile', 50, 2, 2, 'C','true','salary:payslip:read')
ON DUPLICATE KEY UPDATE `menu_name` = VALUES(`menu_name`), `menu_url` = VALUES(`menu_url`), `is_show` = 'true';

-- 5. 财务专员角色追加菜单（幂等：已含 126 则不动）
UPDATE `aoa_role_`
SET `menu_ids` = JSON_ARRAY_APPEND(`menu_ids`, '$', CAST(126 AS UNSIGNED))
WHERE `role_id` = 6 AND `menu_ids` IS NOT NULL
  AND JSON_CONTAINS(`menu_ids`, '126') = 0;
