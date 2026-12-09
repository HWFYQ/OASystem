-- ============================================================
-- AI 发票识别 → 自动填报销单
--   1. 建 aoa_ai_invoice（识别记录，含发票图片）
--   2. 造 3 条报销单测试数据（form_json 带发票明细）
-- 幂等：可重复执行（按 process_name 前缀先清后插）
-- ============================================================

-- 1. 发票识别记录表 --------------------------------------------------
CREATE TABLE IF NOT EXISTS `aoa_ai_invoice` (
  `id`           BIGINT        NOT NULL AUTO_INCREMENT,
  `user_id`      BIGINT        NOT NULL,
  `process_id`   BIGINT        DEFAULT NULL COMMENT '关联的报销流程，识别后建单时回填',
  `file_name`    VARCHAR(255)  DEFAULT NULL,
  `image_data`   LONGTEXT      COMMENT '发票图片 base64（含 data:image/... 前缀）',
  `invoice_no`   VARCHAR(64)   DEFAULT NULL,
  `amount`       DECIMAL(12,2) DEFAULT NULL,
  `invoice_date` VARCHAR(20)   DEFAULT NULL,
  `seller`       VARCHAR(255)  DEFAULT NULL,
  `category`     VARCHAR(32)   DEFAULT NULL COMMENT '交通/住宿/餐饮/办公/招待/其他',
  `item_name`    VARCHAR(255)  DEFAULT NULL,
  `raw_text`     TEXT          COMMENT '模型原始输出，便于排查识别质量',
  `model`        VARCHAR(64)   DEFAULT NULL,
  `duration_ms`  INT           DEFAULT NULL,
  `create_time`  DATETIME      DEFAULT NULL,
  PRIMARY KEY (`id`),
  KEY `idx_inv_user`    (`user_id`),
  KEY `idx_inv_process` (`process_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='AI发票识别记录';

-- 2. 测试数据：报销单（明细里带发票号，模拟识别后自动填好的样子）------
DELETE FROM `aoa_process` WHERE `process_name` LIKE 'AI发票识别测试-%';

-- 2.1 张三：差旅报销（高铁票 + 住宿），待审批
INSERT INTO `aoa_process`
  (`process_type`, `def_id`, `process_name`, `user_id`, `dept_id`, `status_key`,
   `apply_time`, `total_money`, `form_json`)
VALUES
  ('bursement', 2, 'AI发票识别测试-差旅报销-张三', 2, 2, '1', NOW(), 1234.50,
   '{"subject":"差旅费","totalMoney":1234.50,"reimbursementDate":"2026-10-08","invoices":2,'
   '"paymentMethod":"银行转账","costCenter":"研发中心","payeeAccount":"6222021234567890",'
   '"details":['
   '{"expenseDate":"2026-10-05","expenseType":"交通","descript":"北京南-上海虹桥 高铁二等座","detailmoney":553.00,"invoiceNo":"02458891","invoices":1},'
   '{"expenseDate":"2026-10-06","expenseType":"住宿","descript":"如家酒店 上海静安店 2晚","detailmoney":681.50,"invoiceNo":"02461207","invoices":1}'
   '],"reason":"上海客户拜访差旅","processName":"费用报销-差旅费"}');

-- 2.2 李四：餐饮招待，审批中
INSERT INTO `aoa_process`
  (`process_type`, `def_id`, `process_name`, `user_id`, `dept_id`, `status_key`,
   `apply_time`, `total_money`, `form_json`)
VALUES
  ('bursement', 2, 'AI发票识别测试-客户招待-李四', 3, 2, '2', NOW(), 868.00,
   '{"subject":"业务招待费","totalMoney":868.00,"reimbursementDate":"2026-10-07","invoices":1,'
   '"paymentMethod":"银行转账","costCenter":"销售部","payeeAccount":"6228487654321000",'
   '"details":['
   '{"expenseDate":"2026-10-06","expenseType":"招待","descript":"海鲜酒楼 客户招待宴请","detailmoney":868.00,"invoiceNo":"03117742","invoices":1}'
   '],"reason":"重点客户商务宴请","processName":"费用报销-业务招待费"}');

-- 2.3 王五：办公用品 + 打车，已通过
INSERT INTO `aoa_process`
  (`process_type`, `def_id`, `process_name`, `user_id`, `dept_id`, `status_key`,
   `apply_time`, `end_time`, `total_money`, `form_json`)
VALUES
  ('bursement', 2, 'AI发票识别测试-办公采购-王五', 4, 3, '3', NOW(), NOW(), 456.80,
   '{"subject":"办公费","totalMoney":456.80,"reimbursementDate":"2026-10-03","invoices":2,'
   '"paymentMethod":"银行转账","costCenter":"行政部","payeeAccount":"6217009988001122",'
   '"details":['
   '{"expenseDate":"2026-10-02","expenseType":"办公","descript":"A4打印纸 10箱","detailmoney":328.00,"invoiceNo":"04529913","invoices":1},'
   '{"expenseDate":"2026-10-02","expenseType":"交通","descript":"市内打车 机场往返","detailmoney":128.80,"invoiceNo":"04529988","invoices":1}'
   '],"reason":"季度办公用品采购","processName":"费用报销-办公费"}');

-- 校验
SELECT process_id, process_name, user_id, status_key, total_money FROM aoa_process
WHERE process_name LIKE 'AI发票识别测试-%' ORDER BY process_id;
