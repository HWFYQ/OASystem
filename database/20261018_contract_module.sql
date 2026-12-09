-- =====================================================================
-- 20261018 合同模块（仿 RuoYi 合同台账/合同模板/合同起草）
--   1) 合同模板表 rdm_contract_tpl
--   2) 合同单据表 rdm_contract_doc（台账 + 起草，含明细/收付款/附件 JSON）
--   3) 演示数据：7 个模板 + 台账示例
--   4) 菜单：一级「合同管理」+ 合同台账/合同起草/合同模板
-- 可重复执行
-- =====================================================================
USE oasys;

-- ------------------------------------------------- 1) 合同模板
CREATE TABLE IF NOT EXISTS rdm_contract_tpl (
  tpl_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  tpl_code     VARCHAR(50)  NOT NULL COMMENT '模板编号 TPL-001',
  tpl_name     VARCHAR(100) NOT NULL COMMENT '模板名称',
  contract_type VARCHAR(30) NOT NULL COMMENT '合同类型 SALE/LABOR/SOFTWARE/FRAME/LEASE/EQUIP',
  category     VARCHAR(50)  NULL COMMENT '分类',
  version      INT NOT NULL DEFAULT 1 COMMENT '版本',
  content      MEDIUMTEXT   NULL COMMENT '合同正文(含 {{占位符}})',
  description  VARCHAR(500) NULL COMMENT '说明',
  ref_count    INT NOT NULL DEFAULT 0 COMMENT '被合同引用次数',
  status       VARCHAR(20)  NOT NULL DEFAULT 'ENABLED' COMMENT 'ENABLED/DISABLED',
  create_by    BIGINT NULL,
  create_time  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time  DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_tpl_code (tpl_code)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '合同模板';

-- ------------------------------------------------- 2) 合同单据（台账）
CREATE TABLE IF NOT EXISTS rdm_contract_doc (
  contract_id     BIGINT AUTO_INCREMENT PRIMARY KEY,
  contract_code   VARCHAR(50)  NOT NULL COMMENT '合同编号 HT2026...',
  contract_name   VARCHAR(200) NOT NULL,
  contract_type   VARCHAR(30)  NULL COMMENT '合同类型',
  contract_nature VARCHAR(30)  NULL COMMENT '合同性质',
  category        VARCHAR(50)  NULL COMMENT '合同分类',
  our_party       VARCHAR(100) NULL COMMENT '我方主体',
  our_role        VARCHAR(10)  NULL COMMENT '我方角色 A=单方/甲方 B=乙方',
  partner_id      BIGINT NULL,
  partner_name    VARCHAR(200) NULL COMMENT '对方单位快照',
  partner_type    VARCHAR(30)  NULL COMMENT '对方类型 客户/供应商',
  credit_code     VARCHAR(60)  NULL COMMENT '统一社会信用代码',
  contact_person  VARCHAR(50)  NULL,
  contact_phone   VARCHAR(30)  NULL,
  address         VARCHAR(255) NULL,
  amount          DECIMAL(14,2) NULL COMMENT '合同金额',
  currency        VARCHAR(20)  NOT NULL DEFAULT 'CNY',
  sign_date       DATE NULL,
  start_date      DATE NULL COMMENT '生效日期',
  end_date        DATE NULL COMMENT '截止日期',
  owner_id        BIGINT NULL COMMENT '负责人',
  remark          VARCHAR(500) NULL,
  source          VARCHAR(20)  NULL COMMENT '正文来源 TEMPLATE/UPLOAD',
  tpl_id          BIGINT NULL COMMENT '使用模板',
  content         MEDIUMTEXT NULL COMMENT '合同正文',
  status          VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
                  COMMENT 'DRAFT起草中/SIGNING签署中/EFFECT已生效/PERFORMING履约中/DONE已完成/TERMINATED已终止/ARCHIVED已归档/VOIDED已归销',
  progress        DECIMAL(5,2) NOT NULL DEFAULT 0 COMMENT '履约进度%',
  details_json    JSON NULL COMMENT '合同明细',
  plans_json      JSON NULL COMMENT '收付款计划',
  attachments_json JSON NULL COMMENT '附件',
  create_by       BIGINT NULL,
  create_time     DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time     DATETIME NULL ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_doc_code (contract_code),
  KEY idx_doc_status (status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '合同单据(台账)';

-- ------------------------------------------------- 3) 演示数据
SET @admin = 1;
INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-001', '劳动合同', 'LABOR', '劳动合同', 3,
'劳动合同\n\n甲方（用人单位）：{{我方主体}}\n乙方（劳动者）：{{对方单位}}\n\n一、合同期限\n本合同为固定期限劳动合同，自 {{生效日期}} 起至 {{截止日期}} 止。\n\n二、工作内容与地点\n乙方同意根据甲方工作需要，担任 {{合同名称}} 相关岗位工作。\n\n三、劳动报酬\n甲方每月以货币形式支付乙方工资，于次月 10 日前发放。\n\n四、其他约定\n本合同一式两份，甲乙双方各执一份，自双方签字盖章之日起生效。',
'适用于正式员工入职', 2, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-001');

INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-002', '软件销售合同', 'SOFTWARE', '软件销售', 3,
'软件产品销售合同\n\n甲方（买方）：{{我方主体}}\n乙方（卖方）：{{对方单位}}\n\n一、标的\n乙方向甲方销售 {{合同名称}} 所列软件产品，明细及价格见合同明细。\n\n二、合同金额\n合同总金额（含税）：人民币 {{合同金额}} 元。\n\n三、交付与验收\n乙方应于 {{生效日期}} 前完成交付，甲方应在收货后 7 个工作日内完成验收。\n\n四、付款方式\n按收付款计划执行，详见计划表。\n\n五、违约责任\n任何一方违约，应向守约方支付合同总额 5% 的违约金。',
'软件产品对外销售通用模板', 9, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-002');

INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-003', '采购框架协议', 'FRAME', '框架协议', 1,
'采购框架协议\n\n甲方：{{我方主体}}\n乙方：{{对方单位}}\n\n一、合作范围\n双方就 {{合同名称}} 项下货物采购建立长期合作关系。\n\n二、定价机制\n具体采购价格以每批次订单确认为准，不高于市场公允价格。\n\n三、结算方式\n按季度对账，对账后 30 日内付款。\n\n四、协议期限\n自 {{生效日期}} 至 {{截止日期}}。',
'集团采购框架合作', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-003');

INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-004', '房屋租赁合同', 'LEASE', '租赁合同', 1,
'房屋租赁合同\n\n出租方（甲方）：{{我方主体}}\n承租方（乙方）：{{对方单位}}\n\n一、租赁物\n甲方将位于 {{对方地址}} 的房屋出租给乙方使用。\n\n二、租期\n自 {{生效日期}} 起至 {{截止日期}} 止。\n\n三、租金及支付\n月租金人民币 {{合同金额}} 元，按季度支付。\n\n四、押金\n乙方应支付押金（相当于两个月租金），租期届满无违约情形的退还。',
'办公/经营用房租赁', 2, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-004');

INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-005', '销售合同标准模版', 'SALE', '销售合同', 1,
'销售合同\n\n卖方：{{我方主体}}\n买方：{{对方单位}}\n\n一、产品清单\n详见合同明细表。\n\n二、合同总价\n人民币（大写）{{合同金额}} 整。\n\n三、交货方式\n卖方送货至买方指定地点，运费由卖方承担。\n\n四、质量标准\n符合国家标准及行业规范，质保期 12 个月。',
'货物销售通用模板', 1, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-005');

INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-006', '设备采购合同', 'EQUIP', '设备采购', 5,
'设备采购合同\n\n采购方：{{我方主体}}\n供应方：{{对方单位}}\n\n一、采购内容\n设备名称、型号、数量详见合同明细。\n\n二、合同金额\n人民币 {{合同金额}} 元（含税、含运输安装调试费用）。\n\n三、验收标准\n设备安装调试完成后，按国家及行业标准组织验收。\n\n四、售后服务\n免费质保期 {{生效日期}} 起不少于 24 个月。',
'生产/办公设备采购', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-006');

INSERT INTO rdm_contract_tpl (tpl_code, tpl_name, contract_type, category, version, content, description, ref_count, create_by)
SELECT 'TPL-007', '销售合同', 'SALE', '销售合同', 1,
'销售合同\n\n甲方：{{我方主体}}\n乙方：{{对方单位}}\n\n一、销售标的\n{{合同名称}} 项下产品，规格、数量、单价见明细。\n\n二、付款\n预付款 30%，发货前付清余款。\n\n三、争议解决\n协商不成的，提交甲方所在地人民法院诉讼解决。',
'简易销售合同', 2, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_tpl WHERE tpl_code = 'TPL-007');

-- 台账演示数据
INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, credit_code, contact_person, contact_phone, address, amount, currency,
        sign_date, start_date, end_date, owner_id, source, tpl_id, content, status, progress, create_by)
SELECT 'HT202610157251', '杨测试', 'SALE', '销售', '销售合同', '江西总公司', 'A',
       '15测试', '客户', '91360100MA35XXXX00', '哈哈', '13800000001', '南昌市高新区', 12.00, 'CNY',
       '2026-10-16', '2026-10-16', '2026-10-29', 67, 'TEMPLATE', (SELECT tpl_id FROM rdm_contract_tpl WHERE tpl_code='TPL-007'),
       NULL, 'SIGNING', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202610157251');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, credit_code, contact_person, contact_phone, address, amount, currency,
        sign_date, start_date, end_date, owner_id, source, tpl_id, content, status, progress, create_by)
SELECT 'HT202610152810', '测试合同啊', 'SALE', '销售', '销售合同', '江西总公司', 'A',
       '15测试', '客户', '91360100MA35XXXX00', '哈哈', '13800000001', '南昌市高新区', 321321321.00, 'CNY',
       '2026-10-16', '2026-10-16', '2026-10-23', 67, 'TEMPLATE', (SELECT tpl_id FROM rdm_contract_tpl WHERE tpl_code='TPL-005'),
       NULL, 'SIGNING', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202610152810');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, amount, currency, start_date, end_date, owner_id, source, status, progress, create_by)
SELECT 'HT202610156609', ' ck哈儿无', 'SALE', '销售', '销售合同', '江西总公司', 'A',
       NULL, '客户', NULL, 'CNY', NULL, NULL, 74, 'TEMPLATE', 'DRAFT', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202610156609');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, amount, currency, start_date, end_date, owner_id, source, status, progress, create_by)
SELECT 'HT202601022165', '测试合同', 'SALE', '销售', '销售合同', '江西总公司', 'A',
       '北京坦阳科技有限公司', '客户', NULL, 'CNY', NULL, NULL, 74, 'TEMPLATE', 'DRAFT', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202601022165');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, amount, currency, start_date, end_date, owner_id, source, tpl_id, status, progress, create_by)
SELECT 'HT202606726661', '劳动合同v3', 'LABOR', '劳动', '劳动合同', '江西总公司', 'A',
       '王宁', '客户', NULL, 'CNY', NULL, NULL, 74, 'TEMPLATE',
       (SELECT tpl_id FROM rdm_contract_tpl WHERE tpl_code='TPL-001'), 'EFFECT', 100, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202606726661');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, credit_code, amount, currency, start_date, end_date, owner_id, source, status, progress, create_by)
SELECT 'HT202605281', '采购052801', 'EQUIP', '采购', '设备采购', '江西总公司', 'A',
       '济南尚创网络公司', '供应商', '91370100MA3YYYYY00', 3000.00, 'CNY', '2026-05-28', '2026-05-28', 74, 'TEMPLATE', 'PERFORMING', 60, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202605281');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, credit_code, amount, currency, start_date, end_date, owner_id, source, status, progress, create_by)
SELECT 'HT202605273813', '20260501采购', 'EQUIP', '采购', '设备采购', '江西总公司', 'A',
       '济南尚创网络公司', '供应商', '91370100MA3YYYYY00', 9000.00, 'CNY', '2026-05-27', '2026-05-28', 74, 'TEMPLATE', 'DONE', 100, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202605273813');

INSERT INTO rdm_contract_doc (contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role,
        partner_name, partner_type, amount, currency, start_date, end_date, owner_id, source, status, progress, create_by)
SELECT 'HT202605213130', '软件授权合同v5', 'SOFTWARE', '销售', '软件销售', '江西总公司', 'A',
       '滕州的手套厂', '客户', NULL, 'CNY', '2026-06-21', '2026-06-22', 74, 'TEMPLATE', 'EFFECT', 0, @admin
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code = 'HT202605213130');

-- ------------------------------------------------- 4) 菜单
-- 结构: 研发项目管理(73) -> 合同管理(二级 /contract) -> 合同台账/合同起草/合同模板(三级)
-- 替换原研发管理下的旧「合同管理」页面菜单(/rdm/contract)
DELETE FROM aoa_sys_menu WHERE menu_url = '/rdm/contract';

SET @p = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract' AND menu_grade = 2 LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '合同管理', 'Document', '/contract', 73, 5, 2, 'M', 'true', 'contract'
WHERE @p IS NULL;
SET @p = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract' AND menu_grade = 2 LIMIT 1);

SET @m1 = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract/list' LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '合同台账', 'Notebook', '/contract/list', @p, 1, 3, 'C', 'true', 'contract:list'
WHERE @m1 IS NULL;
SET @m1 = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract/list' LIMIT 1);

SET @m2 = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract/draft' LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '合同起草', 'EditPen', '/contract/draft', @p, 2, 3, 'C', 'true', 'contract:draft'
WHERE @m2 IS NULL;
SET @m2 = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract/draft' LIMIT 1);

SET @m3 = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract/templates' LIMIT 1);
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show, perm_code)
SELECT '合同模板', 'Files', '/contract/templates', @p, 3, 3, 'C', 'true', 'contract:tpl'
WHERE @m3 IS NULL;
SET @m3 = (SELECT menu_id FROM aoa_sys_menu WHERE menu_url = '/contract/templates' LIMIT 1);

-- 旧结构修正: 若三个页面此前挂在 73 或直接挂在临时顶级菜单下, 统一挂到二级「合同管理」
UPDATE aoa_sys_menu SET parent_id = @p, menu_grade = 3 WHERE menu_id = @m1 AND parent_id <> @p;
UPDATE aoa_sys_menu SET parent_id = @p, menu_grade = 3 WHERE menu_id = @m2 AND parent_id <> @p;
UPDATE aoa_sys_menu SET parent_id = @p, menu_grade = 3 WHERE menu_id = @m3 AND parent_id <> @p;

-- 授权: 拥有研发项目管理(73)的角色可见「合同管理」及其三个子页面
UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@p AS UNSIGNED))
WHERE JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), '73')
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@p AS CHAR));
UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@m1 AS UNSIGNED))
WHERE JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@p AS CHAR))
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@m1 AS CHAR));
UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@m2 AS UNSIGNED))
WHERE JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@p AS CHAR))
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@m2 AS CHAR));
UPDATE aoa_role_ r
SET r.menu_ids = JSON_ARRAY_APPEND(COALESCE(r.menu_ids, JSON_ARRAY()), '$', CAST(@m3 AS UNSIGNED))
WHERE JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@p AS CHAR))
  AND NOT JSON_CONTAINS(COALESCE(r.menu_ids, JSON_ARRAY()), CAST(@m3 AS CHAR));
