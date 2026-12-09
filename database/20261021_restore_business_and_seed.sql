-- =====================================================================
-- 恢复商务/立项功能 + 造软件研发场景的经营数据（2026-10-21）
--
-- 背景：上一轮清房建工程数据时把范围扩过头了——立项跟着一起下线，
-- 线索/投标/立项/合同/合作方/资金 六张表的业务数据也全清空了。
-- 权限码那条线倒是没动（rdm:setup / rdm:contract / rdm:lead / rdm:bid /
-- rdm:fund 都还在），所以这次只补菜单和数据，权限不用重配。
--
-- 保留下线的（房建工程专属）：目标成本 79、签证变更 80、计量结算 81
-- =====================================================================
USE oasys;

-- ---------- 1) 恢复商务/立项/资金/看板菜单 ----------
UPDATE aoa_sys_menu SET is_show = 'true'
WHERE menu_id IN (100, 75, 76, 77, 82, 85) AND is_show <> 'true';

-- ---------- 2) 角色加回菜单（按职责，不是按权限全给） ----------
-- 商务线：线索→投标→立项→合同→资金 全链路
UPDATE aoa_role_
SET menu_ids = (SELECT JSON_ARRAYAGG(j.id) FROM (
        SELECT x.id FROM JSON_TABLE(aoa_role_.menu_ids, '$[*]' COLUMNS (id BIGINT PATH '$')) x
        UNION SELECT 75 UNION SELECT 76 UNION SELECT 77 UNION SELECT 82 UNION SELECT 85 UNION SELECT 100
    ) j)
WHERE role_id IN (20, 21) AND NOT JSON_CONTAINS(menu_ids, '77');

-- 财务：立项 + 资金 + 看板（不做线索投标）
UPDATE aoa_role_
SET menu_ids = (SELECT JSON_ARRAYAGG(j.id) FROM (
        SELECT x.id FROM JSON_TABLE(aoa_role_.menu_ids, '$[*]' COLUMNS (id BIGINT PATH '$')) x
        UNION SELECT 77 UNION SELECT 82 UNION SELECT 85 UNION SELECT 100
    ) j)
WHERE role_id = 6 AND NOT JSON_CONTAINS(menu_ids, '77');

-- 公司领导：全看
UPDATE aoa_role_
SET menu_ids = (SELECT JSON_ARRAYAGG(j.id) FROM (
        SELECT x.id FROM JSON_TABLE(aoa_role_.menu_ids, '$[*]' COLUMNS (id BIGINT PATH '$')) x
        UNION SELECT 75 UNION SELECT 76 UNION SELECT 77 UNION SELECT 82 UNION SELECT 85 UNION SELECT 100
    ) j)
WHERE role_id = 7 AND NOT JSON_CONTAINS(menu_ids, '77');

-- 研发线：立项 + 看板（不做线索投标）
UPDATE aoa_role_
SET menu_ids = (SELECT JSON_ARRAYAGG(j.id) FROM (
        SELECT x.id FROM JSON_TABLE(aoa_role_.menu_ids, '$[*]' COLUMNS (id BIGINT PATH '$')) x
        UNION SELECT 77 UNION SELECT 85 UNION SELECT 100
    ) j)
WHERE role_id IN (14, 15) AND NOT JSON_CONTAINS(menu_ids, '77');

-- 产品需求主管：只看立项
UPDATE aoa_role_
SET menu_ids = (SELECT JSON_ARRAYAGG(j.id) FROM (
        SELECT x.id FROM JSON_TABLE(aoa_role_.menu_ids, '$[*]' COLUMNS (id BIGINT PATH '$')) x
        UNION SELECT 77 UNION SELECT 100
    ) j)
WHERE role_id = 16 AND NOT JSON_CONTAINS(menu_ids, '77');

-- ---------- 3) 造数据：客户 ----------
-- partner_type 沿用库里已有的 OWNER 枚举值（换值会让下拉筛选失效），
-- 名字全部换成软件公司的客户
INSERT INTO rdm_partner (partner_code, partner_name, partner_type, credit_code, contact, phone, address, status, remark, create_by, create_time)
SELECT 'PT2026-001','恒信数字科技有限公司','OWNER','91330100MA2C1001X1','张经理','0571-88010001','杭州市滨江区江南大道 288 号',1,'协同办公平台客户',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code = 'PT2026-001');
INSERT INTO rdm_partner (partner_code, partner_name, partner_type, credit_code, contact, phone, address, status, remark, create_by, create_time)
SELECT 'PT2026-002','云启信息技术有限公司','OWNER','91330100MA2C1002X2','李经理','0571-88020002','杭州市西湖区文三路 96 号',1,'移动办公 APP 客户',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code = 'PT2026-002');
INSERT INTO rdm_partner (partner_code, partner_name, partner_type, credit_code, contact, phone, address, status, remark, create_by, create_time)
SELECT 'PT2026-003','智慧城市研究院','OWNER','91330100MA2C1003X3','王主任','0571-88030003','杭州市余杭区未来科技城 8 号',1,'AI 能力中台客户',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code = 'PT2026-003');
INSERT INTO rdm_partner (partner_code, partner_name, partner_type, credit_code, contact, phone, address, status, remark, create_by, create_time)
SELECT 'PT2026-004','中科软件服务集团','OWNER','91330100MA2C1004X4','陈经理','0571-88040004','杭州市拱墅区环城北路 60 号',1,'意向客户',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_partner WHERE partner_code = 'PT2026-004');

-- ---------- 4) 线索 ----------
INSERT INTO rdm_project_lead (lead_code, project_name, owner_name, source, region, estimated_amount, follow_user_id, follow_note, status, create_by, create_time)
SELECT 'XS2026-001','协同办公平台 V3.0 升级','恒信数字科技有限公司','招标公告','浙江省',3000000.00,80,'客户公开招标，已提交资质与技术方案','CONVERTED',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_lead WHERE lead_code = 'XS2026-001');
INSERT INTO rdm_project_lead (lead_code, project_name, owner_name, source, region, estimated_amount, follow_user_id, follow_note, status, create_by, create_time)
SELECT 'XS2026-002','移动办公 APP 开发','云启信息技术有限公司','客户推荐','浙江省',1800000.00,80,'老客户推荐，需求已现场调研','CONVERTED',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_lead WHERE lead_code = 'XS2026-002');
INSERT INTO rdm_project_lead (lead_code, project_name, owner_name, source, region, estimated_amount, follow_user_id, follow_note, status, create_by, create_time)
SELECT 'XS2026-003','AI 能力中台建设','智慧城市研究院','招标公告','浙江省',2200000.00,80,'政企单位公开招标，技术标要求高','CONVERTED',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_lead WHERE lead_code = 'XS2026-003');
INSERT INTO rdm_project_lead (lead_code, project_name, owner_name, source, region, estimated_amount, follow_user_id, follow_note, status, create_by, create_time)
SELECT 'XS2026-004','数据中台二期建设','中科软件服务集团','客户推荐','浙江省',1500000.00,80,'一期合作良好，二期需求沟通中','FOLLOWING',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_lead WHERE lead_code = 'XS2026-004');

-- ---------- 5) 投标 ----------
INSERT INTO rdm_project_bid (bid_code, project_name, lead_id, owner_name, bid_amount, bond_amount, bond_status, bond_paid_date, bond_due_date, bid_date, result, win_amount, remark, create_by, create_time)
SELECT 'TB2026-001','协同办公平台 V3.0 升级',(SELECT lead_id FROM rdm_project_lead WHERE lead_code='XS2026-001'),'恒信数字科技有限公司',2880000.00,20000.00,'RETURNED','2026-07-15','2026-09-15','2026-08-05','WON',2850000.00,'技术方案评分第一',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_bid WHERE bid_code = 'TB2026-001');
INSERT INTO rdm_project_bid (bid_code, project_name, lead_id, owner_name, bid_amount, bond_amount, bond_status, bond_paid_date, bond_due_date, bid_date, result, win_amount, remark, create_by, create_time)
SELECT 'TB2026-002','移动办公 APP 开发',(SELECT lead_id FROM rdm_project_lead WHERE lead_code='XS2026-002'),'云启信息技术有限公司',1700000.00,15000.00,'RETURNED','2026-08-01','2026-10-01','2026-08-18','WON',1680000.00,'客户直委议标',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_bid WHERE bid_code = 'TB2026-002');
INSERT INTO rdm_project_bid (bid_code, project_name, lead_id, owner_name, bid_amount, bond_amount, bond_status, bond_paid_date, bond_due_date, bid_date, result, win_amount, remark, create_by, create_time)
SELECT 'TB2026-003','AI 能力中台建设',(SELECT lead_id FROM rdm_project_lead WHERE lead_code='XS2026-003'),'智慧城市研究院',2100000.00,20000.00,'RETURNED','2026-08-10','2026-10-10','2026-08-25','WON',2050000.00,'三轮答辩后中标',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_bid WHERE bid_code = 'TB2026-003');

-- ---------- 6) 立项（项目类型换成 WEB/APP/AI，不再是 HOUSE_BUILD） ----------
INSERT INTO rdm_project_setup (setup_code, project_id, bid_id, project_name, project_type, team_id, owner_partner_id, contract_amount, manager_user_id, plan_start_date, plan_end_date, status, priority, description, create_by, create_time)
SELECT 'LX2026-001',1,(SELECT bid_id FROM rdm_project_bid WHERE bid_code='TB2026-001'),'协同办公平台 V3.0 研发','WEB',
       (SELECT team_id FROM rdm_project WHERE project_id=1),(SELECT partner_id FROM rdm_partner WHERE partner_code='PT2026-001'),
       2850000.00,(SELECT manager_user_id FROM rdm_project WHERE project_id=1),'2026-09-01','2027-01-31','APPROVED','HIGH',
       '自研协同办公平台 V3.0，重构流程引擎并适配移动端',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_setup WHERE setup_code = 'LX2026-001');
INSERT INTO rdm_project_setup (setup_code, project_id, bid_id, project_name, project_type, team_id, owner_partner_id, contract_amount, manager_user_id, plan_start_date, plan_end_date, status, priority, description, create_by, create_time)
SELECT 'LX2026-002',2,(SELECT bid_id FROM rdm_project_bid WHERE bid_code='TB2026-002'),'移动办公 APP 研发','APP',
       (SELECT team_id FROM rdm_project WHERE project_id=2),(SELECT partner_id FROM rdm_partner WHERE partner_code='PT2026-002'),
       1680000.00,(SELECT manager_user_id FROM rdm_project WHERE project_id=2),'2026-09-10','2027-03-31','APPROVED','MEDIUM',
       'iOS/Android 双端移动办公客户端，与 V3.0 服务端联调',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_setup WHERE setup_code = 'LX2026-002');
INSERT INTO rdm_project_setup (setup_code, project_id, bid_id, project_name, project_type, team_id, owner_partner_id, contract_amount, manager_user_id, plan_start_date, plan_end_date, status, priority, description, create_by, create_time)
SELECT 'LX2026-003',3,(SELECT bid_id FROM rdm_project_bid WHERE bid_code='TB2026-003'),'AI 能力中台建设','AI',
       (SELECT team_id FROM rdm_project WHERE project_id=3),(SELECT partner_id FROM rdm_partner WHERE partner_code='PT2026-003'),
       2050000.00,(SELECT manager_user_id FROM rdm_project WHERE project_id=3),'2026-09-20','2027-05-31','APPROVED','HIGH',
       '统一 AI 能力中台，承载知识问答、表单识别与流程智能推荐',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_setup WHERE setup_code = 'LX2026-003');

-- ---------- 7) 把上一轮置空的研发项目关联接回来 ----------
UPDATE rdm_project
SET setup_id          = (SELECT setup_id FROM rdm_project_setup WHERE setup_code='LX2026-001'),
    bid_id            = (SELECT bid_id   FROM rdm_project_bid   WHERE bid_code='TB2026-001'),
    owner_partner_id  = (SELECT partner_id FROM rdm_partner     WHERE partner_code='PT2026-001'),
    contract_amount   = 2850000.00
WHERE project_id = 1;
UPDATE rdm_project
SET setup_id          = (SELECT setup_id FROM rdm_project_setup WHERE setup_code='LX2026-002'),
    bid_id            = (SELECT bid_id   FROM rdm_project_bid   WHERE bid_code='TB2026-002'),
    owner_partner_id  = (SELECT partner_id FROM rdm_partner     WHERE partner_code='PT2026-002'),
    contract_amount   = 1680000.00
WHERE project_id = 2;
UPDATE rdm_project
SET setup_id          = (SELECT setup_id FROM rdm_project_setup WHERE setup_code='LX2026-003'),
    bid_id            = (SELECT bid_id   FROM rdm_project_bid   WHERE bid_code='TB2026-003'),
    owner_partner_id  = (SELECT partner_id FROM rdm_partner     WHERE partner_code='PT2026-003'),
    contract_amount   = 2050000.00
WHERE project_id = 3;

-- ---------- 8) 合同（类型 SOFTWARE，不再有施工总承包/分包/采购） ----------
INSERT INTO rdm_contract (contract_code, contract_name, contract_type, project_id, partner_id, amount, sign_date, start_date, end_date, payment_terms, status, create_by, create_time)
SELECT 'HT2026-R-001','协同办公平台 V3.0 开发合同','SOFTWARE',1,(SELECT partner_id FROM rdm_partner WHERE partner_code='PT2026-001'),
       2850000.00,'2026-08-28','2026-09-01','2027-01-31','预付 20%，需求评审通过付 30%，上线验收付 45%，质保金 5% 满一年返还','ACTIVE',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract WHERE contract_code = 'HT2026-R-001');
INSERT INTO rdm_contract (contract_code, contract_name, contract_type, project_id, partner_id, amount, sign_date, start_date, end_date, payment_terms, status, create_by, create_time)
SELECT 'HT2026-R-002','移动办公 APP 开发合同','SOFTWARE',2,(SELECT partner_id FROM rdm_partner WHERE partner_code='PT2026-002'),
       1680000.00,'2026-09-05','2026-09-10','2027-03-31','预付 20%，双端内测通过付 40%，上架验收付 35%，质保金 5%','ACTIVE',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract WHERE contract_code = 'HT2026-R-002');
INSERT INTO rdm_contract (contract_code, contract_name, contract_type, project_id, partner_id, amount, sign_date, start_date, end_date, payment_terms, status, create_by, create_time)
SELECT 'HT2026-R-003','AI 能力中台建设合同','SOFTWARE',3,(SELECT partner_id FROM rdm_partner WHERE partner_code='PT2026-003'),
       2050000.00,'2026-09-18','2026-09-20','2027-05-31','预付 20%，POC 验收付 30%，全量上线付 45%，质保金 5%','ACTIVE',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract WHERE contract_code = 'HT2026-R-003');

-- ---------- 9) 资金收付 ----------
-- 项目一：预付 57 万 + 需求评审款 85.5 万 已收；上线验收 128.25 万 + 质保金 14.25 万 未收
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-001',1,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-001'),'IN','ADVANCE',570000.00,'2026-09-05','2026-09-03','RECEIVED','合同签订预付款 20%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-001');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-002',1,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-001'),'IN','PROGRESS',855000.00,'2026-10-15','2026-10-14','RECEIVED','需求评审通过款 30%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-002');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-003',1,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-001'),'IN','PROGRESS',1282500.00,'2027-02-10',NULL,'PLANNED','上线验收款 45%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-003');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-004',1,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-001'),'IN','RETENTION',142500.00,'2027-08-10',NULL,'PLANNED','质保金 5%，上线满一年返还',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-004');
-- 项目二：预付 33.6 万已收，内测款与验收款未收
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-005',2,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-002'),'IN','ADVANCE',336000.00,'2026-09-20','2026-09-18','RECEIVED','合同签订预付款 20%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-005');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-006',2,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-002'),'IN','PROGRESS',672000.00,'2026-12-20',NULL,'PLANNED','双端内测通过款 40%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-006');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-007',2,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-002'),'IN','PROGRESS',588000.00,'2027-03-20',NULL,'PLANNED','上架验收款 35%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-007');
-- 项目三：预付 41 万已收，POC 与上线款未收
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-008',3,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-003'),'IN','ADVANCE',410000.00,'2026-09-30','2026-09-29','RECEIVED','合同签订预付款 20%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-008');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-009',3,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-003'),'IN','PROGRESS',615000.00,'2026-12-31',NULL,'PLANNED','POC 验收款 30%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-009');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-010',3,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-003'),'IN','PROGRESS',922500.00,'2027-05-20',NULL,'PLANNED','全量上线款 45%',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-010');

-- 项目二、三的质保金（补齐后 已收+应收 = 合同额，看板口径才一致）
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-011',2,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-002'),'IN','RETENTION',84000.00,'2027-09-20',NULL,'PLANNED','质保金 5%，上架满一年返还',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-011');
INSERT INTO rdm_fund (fund_code, project_id, contract_id, direction, fund_type, amount, planned_date, actual_date, status, remark, create_by, create_time)
SELECT 'ZJ2026-012',3,(SELECT contract_id FROM rdm_contract WHERE contract_code='HT2026-R-003'),'IN','RETENTION',102500.00,'2027-11-20',NULL,'PLANNED','质保金 5%，全量上线满一年返还',80,NOW()
WHERE NOT EXISTS (SELECT 1 FROM rdm_fund WHERE fund_code = 'ZJ2026-012');

-- ---------- 10) 校验 ----------
SELECT '--- 菜单现状 ---' AS t;
SELECT menu_id, menu_name, parent_id, is_show
FROM aoa_sys_menu
WHERE menu_id IN (100, 74, 75, 76, 77, 79, 80, 81, 82, 85, 98)
ORDER BY is_show DESC, menu_id;

SELECT '--- 业务数据 ---' AS t;
SELECT '客户' 项, COUNT(*) 条数 FROM rdm_partner
UNION ALL SELECT '线索',   COUNT(*) FROM rdm_project_lead
UNION ALL SELECT '投标',   COUNT(*) FROM rdm_project_bid
UNION ALL SELECT '立项',   COUNT(*) FROM rdm_project_setup
UNION ALL SELECT '合同',   COUNT(*) FROM rdm_contract
UNION ALL SELECT '合同模板', COUNT(*) FROM rdm_contract_tpl
UNION ALL SELECT '资金',   COUNT(*) FROM rdm_fund
UNION ALL SELECT '目标成本(应0)', COUNT(*) FROM rdm_budget
UNION ALL SELECT '签证变更(应0)', COUNT(*) FROM rdm_change
UNION ALL SELECT '计量结算(应0)', COUNT(*) FROM rdm_settlement;

SELECT '--- 研发项目关联已接回 ---' AS t;
SELECT p.project_id, p.project_name, p.project_type 类型, s.setup_code 立项, b.bid_code 投标,
       pa.partner_name 客户, p.contract_amount 合同额
FROM rdm_project p
LEFT JOIN rdm_project_setup s ON s.setup_id = p.setup_id
LEFT JOIN rdm_project_bid   b ON b.bid_id   = p.bid_id
LEFT JOIN rdm_partner       pa ON pa.partner_id = p.owner_partner_id
ORDER BY p.project_id;

SELECT '--- 角色菜单 ---' AS t;
SELECT r.role_name, JSON_LENGTH(r.menu_ids) 菜单数,
       JSON_CONTAINS(r.menu_ids,'75') 线索, JSON_CONTAINS(r.menu_ids,'76') 投标,
       JSON_CONTAINS(r.menu_ids,'77') 立项, JSON_CONTAINS(r.menu_ids,'82') 资金,
       JSON_CONTAINS(r.menu_ids,'85') 看板, JSON_CONTAINS(r.menu_ids,'98') 合同
FROM aoa_role_ r
WHERE r.role_id IN (6, 7, 14, 15, 16, 20, 21)
ORDER BY r.role_id;
