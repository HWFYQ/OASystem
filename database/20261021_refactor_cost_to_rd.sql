-- =====================================================================
-- 成本/采购 四张表改造为软件研发语义（2026-10-21）
--
-- 目标成本  →  项目预算（按成本科目拆分）
-- 成本台账  →  实际成本台账（人力/云资源/软件工具/外包/其他）
-- 成本科目  →  研发成本科目（原：人工费、材料费、机械费、分包费）
-- 材料采购  →  研发采购（服务器、云资源、软件授权、外包）
--
-- 不动的三张（与现有研发功能重复，保持空表）：
--   rdm_change（vs 需求变更）、rdm_progress（vs 迭代进度）
--   rdm_settlement（vs 资金里程碑，且被 rdm_fund 外键引用）
--
-- 口径：合同额 = 预算总额 = rdm_project.target_cost_total
-- 幂等：按业务编码/主键做 NOT EXISTS 判定
-- =====================================================================
USE oasys;

-- ---------- 1) 供应商（3 条，供采购单引用，现有客户 ID 1-4） ----------
INSERT INTO rdm_partner (partner_id, partner_code, partner_name, partner_type, credit_code, contact, phone, address, bank_info, status, remark, create_by, create_time, update_time)
SELECT 5,'SUP-001','阿里云计算有限公司','SUPPLIER','91330100MA2AB1CD2E','云服务客户经理','400-800-1234','杭州市余杭区云谷路 1 号','招商银行杭州分行 5719****0321',1,'云服务器与 GPU 算力供应商',1,'2026-06-20 10:00:00','2026-06-20 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code='SUP-001');
INSERT INTO rdm_partner (partner_id, partner_code, partner_name, partner_type, credit_code, contact, phone, address, bank_info, status, remark, create_by, create_time, update_time)
SELECT 6,'SUP-002','北京智软科技有限公司','SUPPLIER','91110000MA1CD2EF3G','软件授权专员','400-800-5678','北京市海淀区知春路 8 号','中国银行北京分行 6217****8890',1,'开发工具与第三方组件供应商',1,'2026-06-20 10:10:00','2026-06-20 10:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code='SUP-002');
INSERT INTO rdm_partner (partner_id, partner_code, partner_name, partner_type, credit_code, contact, phone, address, bank_info, status, remark, create_by, create_time, update_time)
SELECT 7,'SUP-003','浪潮集团有限公司','SUPPLIER','91370100MA2DE3FG4H','硬件销售经理','400-800-9012','济南市高新区浪潮路 1036 号','工商银行济南分行 6222****4455',1,'服务器与测试设备供应商',1,'2026-06-20 10:20:00','2026-06-20 10:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code='SUP-003');

-- ---------- 2) 研发成本科目（5 个一级 + 12 个二级） ----------
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 1,'HR','人力成本',NULL,1,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='HR');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 2,'HR-DEV','开发人力',1,1,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='HR-DEV');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 3,'HR-TEST','测试人力',1,2,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='HR-TEST');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 4,'HR-PM','产品设计人力',1,3,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='HR-PM');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 5,'CLOUD','云资源费',NULL,2,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='CLOUD');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 6,'CLOUD-SRV','云服务器',5,1,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='CLOUD-SRV');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 7,'CLOUD-DB','数据库与存储',5,2,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='CLOUD-DB');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 8,'CLOUD-CDN','CDN与带宽',5,3,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='CLOUD-CDN');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 9,'TOOL','软件与工具',NULL,3,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='TOOL');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 10,'TOOL-IDE','开发工具授权',9,1,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='TOOL-IDE');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 11,'TOOL-COMP','第三方组件',9,2,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='TOOL-COMP');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 12,'OUTS','外包服务费',NULL,4,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='OUTS');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 13,'OUTS-DEV','外包开发',12,1,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='OUTS-DEV');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 14,'OUTS-PRO','专业服务',12,2,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='OUTS-PRO');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 15,'OTHER','其他费用',NULL,5,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='OTHER');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 16,'OTHER-TR','差旅',15,1,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='OTHER-TR');
INSERT INTO rdm_cost_subject (subject_id, subject_code, subject_name, parent_id, sort_order, status)
SELECT 17,'OTHER-EDU','培训',15,2,1 WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_subject WHERE subject_code='OTHER-EDU');

-- ---------- 3) 项目预算（15 条：3 个项目 × 5 个一级科目） ----------
-- 项目 1：协同办公平台，合同 285 万
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 1,1,1,1800000.00,'开发+测试+产品共 6 人，周期 10 个月',1,'2026-06-25 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=1);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 2,1,5,250000.00,'ECS+OSS+RDS 年度资源包',1,'2026-06-25 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=2);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 3,1,9,150000.00,'IDE 授权 20 席 + 第三方组件',1,'2026-06-25 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=3);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 4,1,12,450000.00,'前端外包与安全测评服务',1,'2026-06-25 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=4);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 5,1,15,200000.00,'差旅与团队培训',1,'2026-06-25 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=5);
-- 项目 2：移动办公 APP，合同 168 万
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 6,2,1,1100000.00,'双端开发 4 人，周期 8 个月',1,'2026-07-15 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=6);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 7,2,5,150000.00,'推送与移动端监控云服务',1,'2026-07-15 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=7);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 8,2,9,80000.00,'移动开发工具与第三方 SDK',1,'2026-07-15 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=8);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 9,2,12,250000.00,'iOS 适配外包',1,'2026-07-15 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=9);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 10,2,15,100000.00,'差旅与培训',1,'2026-07-15 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=10);
-- 项目 3：AI 能力中台，合同 205 万
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 11,3,1,1200000.00,'算法+工程 5 人，周期 10 个月',1,'2026-08-28 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=11);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 12,3,5,400000.00,'GPU 算力与向量数据库云服务',1,'2026-08-28 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=12);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 13,3,9,200000.00,'向量库企业版与模型 API',1,'2026-08-28 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=13);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 14,3,12,150000.00,'数据标注外包',1,'2026-08-28 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=14);
INSERT INTO rdm_budget (budget_id, project_id, subject_id, amount, remark, create_by, create_time)
SELECT 15,3,15,100000.00,'差旅与培训',1,'2026-08-28 10:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_budget WHERE budget_id=15);

-- ---------- 4) 成本台账（24 条：实际发生，逐月归集） ----------
-- 项目 1：累计 193 万，执行率 67.7%
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 1,1,1,400000.00,'MANUAL',NULL,'2026-08-31',1,'8 月人力成本（6 人）',1,'2026-08-31 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=1);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 2,1,1,400000.00,'MANUAL',NULL,'2026-09-30',1,'9 月人力成本（6 人）',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=2);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 3,1,1,400000.00,'MANUAL',NULL,'2026-10-15',1,'10 月上半月人力成本',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=3);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 4,1,5,40000.00,'PURCHASE',1,'2026-08-31',1,'8 月云资源账单',1,'2026-08-31 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=4);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 5,1,5,40000.00,'PURCHASE',1,'2026-09-30',1,'9 月云资源账单',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=5);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 6,1,5,20000.00,'PURCHASE',1,'2026-10-15',1,'10 月上半月云资源账单',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=6);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 7,1,9,150000.00,'PURCHASE',2,'2026-07-31',1,'IDE 授权 20 席一次性采购',1,'2026-07-31 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=7);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 8,1,12,250000.00,'PURCHASE',4,'2026-08-31',1,'前端外包第一阶段付款',1,'2026-08-31 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=8);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 9,1,12,150000.00,'MANUAL',NULL,'2026-09-30',1,'安全测评服务费',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=9);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 10,1,15,30000.00,'MANUAL',NULL,'2026-08-31',1,'客户现场差旅',1,'2026-08-31 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=10);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 11,1,15,30000.00,'MANUAL',NULL,'2026-09-30',1,'技术培训',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=11);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 12,1,15,20000.00,'MANUAL',NULL,'2026-10-15',1,'10 月差旅',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=12);
-- 项目 2：累计 71 万，执行率 42.3%
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 13,2,1,300000.00,'MANUAL',NULL,'2026-09-30',1,'9 月人力成本（4 人）',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=13);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 14,2,1,300000.00,'MANUAL',NULL,'2026-10-15',1,'10 月上半月人力成本',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=14);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 15,2,5,20000.00,'PURCHASE',4,'2026-09-30',1,'9 月云服务账单',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=15);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 16,2,5,20000.00,'PURCHASE',4,'2026-10-15',1,'10 月上半月云服务账单',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=16);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 17,2,9,50000.00,'PURCHASE',5,'2026-08-31',1,'第三方 SDK 授权',1,'2026-08-31 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=17);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 18,2,12,100000.00,'PURCHASE',6,'2026-09-30',1,'iOS 适配外包首付款',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=18);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 19,2,15,20000.00,'MANUAL',NULL,'2026-09-30',1,'差旅',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=19);
-- 项目 3：累计 64 万，执行率 31.2%
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 20,3,1,250000.00,'MANUAL',NULL,'2026-09-30',1,'9 月人力成本（5 人）',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=20);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 21,3,1,250000.00,'MANUAL',NULL,'2026-10-15',1,'10 月上半月人力成本',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=21);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 22,3,5,60000.00,'PURCHASE',6,'2026-09-30',1,'9 月 GPU 算力账单',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=22);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 23,3,5,60000.00,'PURCHASE',6,'2026-10-15',1,'10 月上半月 GPU 算力账单',1,'2026-10-15 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=23);
INSERT INTO rdm_cost_ledger (ledger_id, project_id, subject_id, amount, source_type, source_id, occur_date, is_allocated, remark, create_by, create_time)
SELECT 24,3,9,20000.00,'PURCHASE',7,'2026-09-30',1,'向量库企业版授权首付',1,'2026-09-30 18:00:00' WHERE NOT EXISTS (SELECT 1 FROM rdm_cost_ledger WHERE ledger_id=24);

-- ---------- 5) 研发采购单（7 条） ----------
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 1,'CG2026-001',1,5,NULL,'云服务器与存储资源采购',2,120000.00,'APPROVED',NULL,'ECS 计算型 2 台 + OSS 存储包',1,'2026-07-05 10:00:00','2026-07-10 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-001');
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 2,'CG2026-002',1,6,NULL,'开发工具授权采购',20,80000.00,'APPROVED',NULL,'IDE 全家桶 20 席，年度授权',1,'2026-07-20 10:00:00','2026-07-25 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-002');
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 3,'CG2026-003',1,5,NULL,'第三方组件服务采购',1,30000.00,'APPROVED',NULL,'短信与邮件推送服务包',1,'2026-08-12 10:00:00','2026-08-15 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-003');
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 4,'CG2026-004',2,7,NULL,'移动端测试设备采购',10,60000.00,'APPROVED',NULL,'主流品牌手机 10 台用于兼容性测试',1,'2026-08-18 10:00:00','2026-08-22 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-004');
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 5,'CG2026-005',2,6,NULL,'推送服务采购',1,20000.00,'APPROVED',NULL,'移动端推送 SDK 年度授权',1,'2026-08-25 10:00:00','2026-08-28 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-005');
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 6,'CG2026-006',3,5,NULL,'GPU 算力资源采购',2,250000.00,'APPROVED',NULL,'A100 GPU 实例 2 台，用于模型训练',1,'2026-09-10 10:00:00','2026-09-15 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-006');
INSERT INTO rdm_purchase (purchase_id, purchase_code, project_id, partner_id, material_id, title, quantity, amount, status, process_id, remark, create_by, create_time, update_time)
SELECT 7,'CG2026-007',3,6,NULL,'向量数据库企业版采购',1,180000.00,'APPROVED',NULL,'Milvus 企业版年度授权',1,'2026-09-20 10:00:00','2026-09-25 16:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_purchase WHERE purchase_code='CG2026-007');

-- ---------- 6) 同步项目目标成本总额（合同额 = 预算总额） ----------
UPDATE rdm_project p SET p.target_cost_total = (SELECT IFNULL(SUM(b.amount),0) FROM rdm_budget b WHERE b.project_id = p.project_id)
WHERE p.project_id IN (1,2,3);

-- ---------- 7) 校验 ----------
SELECT '--- 成本科目 ---' AS t;
SELECT '一级科目' 层级, COUNT(*) 数量 FROM rdm_cost_subject WHERE parent_id IS NULL
UNION ALL SELECT '二级科目', COUNT(*) FROM rdm_cost_subject WHERE parent_id IS NOT NULL;

SELECT '--- 合同额 vs 预算 vs 实际（万元/百分比）---' AS t;
SELECT p.project_name 项目,
       p.contract_amount/10000 合同额万,
       p.target_cost_total/10000 项目预算万,
       (SELECT IFNULL(SUM(b.amount),0)/10000 FROM rdm_budget b WHERE b.project_id=p.project_id) 预算合计万,
       (SELECT IFNULL(SUM(l.amount),0)/10000 FROM rdm_cost_ledger l WHERE l.project_id=p.project_id) 实际成本万,
       CONCAT(ROUND((SELECT IFNULL(SUM(l.amount),0) FROM rdm_cost_ledger l WHERE l.project_id=p.project_id)
             / NULLIF(p.target_cost_total,0) * 100, 1), '%') 预算执行率
FROM rdm_project p WHERE p.project_id IN (1,2,3);

SELECT '--- 各表行数 ---' AS t;
SELECT 'rdm_partner(供应商)' 表, COUNT(*) 行数 FROM rdm_partner WHERE partner_type='SUPPLIER'
UNION ALL SELECT 'rdm_cost_subject', COUNT(*) FROM rdm_cost_subject
UNION ALL SELECT 'rdm_budget', COUNT(*) FROM rdm_budget
UNION ALL SELECT 'rdm_cost_ledger', COUNT(*) FROM rdm_cost_ledger
UNION ALL SELECT 'rdm_purchase', COUNT(*) FROM rdm_purchase
UNION ALL SELECT 'rdm_change(不动)', COUNT(*) FROM rdm_change
UNION ALL SELECT 'rdm_progress(不动)', COUNT(*) FROM rdm_progress
UNION ALL SELECT 'rdm_settlement(不动)', COUNT(*) FROM rdm_settlement;
