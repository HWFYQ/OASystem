
/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `rdm_project_lead`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_lead` (
  `lead_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `lead_code` varchar(50) NOT NULL COMMENT 'XS2026-001',
  `project_name` varchar(200) NOT NULL COMMENT '拟跟踪项目/工程名称',
  `owner_name` varchar(200) DEFAULT NULL COMMENT '业主名称',
  `source` varchar(50) DEFAULT NULL COMMENT '渠道: 招标公告/业主直委/合作介绍',
  `region` varchar(64) DEFAULT NULL,
  `estimated_amount` decimal(14,2) DEFAULT NULL COMMENT '预计投资额',
  `follow_user_id` bigint(20) DEFAULT NULL COMMENT '跟进人',
  `follow_note` varchar(1000) DEFAULT NULL COMMENT '跟进记录',
  `status` varchar(20) NOT NULL DEFAULT 'FOLLOWING' COMMENT 'FOLLOWING/GIVEN_UP/CONVERTED',
  `bid_id` bigint(20) DEFAULT NULL COMMENT '转投标后的 bid_id',
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`lead_id`),
  UNIQUE KEY `uk_lead_code` (`lead_code`),
  KEY `idx_lead_status` (`status`),
  KEY `fk_lead_bid` (`bid_id`),
  CONSTRAINT `fk_lead_bid` FOREIGN KEY (`bid_id`) REFERENCES `rdm_project_bid` (`bid_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目线索';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_lead` DISABLE KEYS */;
INSERT INTO `rdm_project_lead` VALUES (1,'XS2026-001','滨江花园一期房建工程','滨江置业有限公司','招标公告','浙江省',13000000.00,64,'4月挂网公告，资格预审已通过','CONVERTED',1,64,'2026-10-17 00:51:09','2026-10-17 00:51:09'),(2,'XS2026-002','城东安置房二期工程','城东城投发展集团','业主直委','浙江省',9000000.00,64,'城投框架合作单位邀标','CONVERTED',2,64,'2026-10-17 00:51:09','2026-10-17 00:51:09'),(3,'XS2026-003','沿河路市政道路改造工程','沿河路建设指挥部','招标公告','浙江省',5500000.00,64,'湖州代建项目','CONVERTED',3,64,'2026-10-17 00:51:09','2026-10-17 00:51:09'),(4,'XS2026-004','青山湖科创中心机电总包','青山湖科技城开发','招标公告','浙江省',6800000.00,64,'预计11月开标，跟踪中','FOLLOWING',NULL,64,'2026-10-17 00:51:09',NULL);
/*!40000 ALTER TABLE `rdm_project_lead` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_project_bid`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_bid` (
  `bid_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `bid_code` varchar(50) NOT NULL COMMENT 'TB2026-001',
  `project_name` varchar(200) NOT NULL,
  `lead_id` bigint(20) DEFAULT NULL COMMENT '来源线索',
  `owner_name` varchar(200) DEFAULT NULL,
  `bid_amount` decimal(14,2) DEFAULT NULL COMMENT '投标报价',
  `bond_amount` decimal(14,2) DEFAULT '0.00' COMMENT '投标保证金',
  `bond_status` varchar(20) DEFAULT 'NONE' COMMENT 'NONE/PAID/RETURNED',
  `bond_paid_date` date DEFAULT NULL,
  `bond_due_date` date DEFAULT NULL COMMENT '保证金到期应退日期',
  `bid_date` date DEFAULT NULL COMMENT '开标日期',
  `result` varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/WON/LOST',
  `win_amount` decimal(14,2) DEFAULT NULL COMMENT '中标金额',
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`bid_id`),
  UNIQUE KEY `uk_bid_code` (`bid_code`),
  KEY `idx_bid_result` (`result`),
  KEY `idx_bid_bond` (`bond_status`,`bond_due_date`),
  KEY `fk_bid_lead` (`lead_id`),
  CONSTRAINT `fk_bid_lead` FOREIGN KEY (`lead_id`) REFERENCES `rdm_project_lead` (`lead_id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='投标与保证金台账';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_bid` DISABLE KEYS */;
INSERT INTO `rdm_project_bid` VALUES (1,'TB2026-001','滨江花园一期房建工程',1,'滨江置业有限公司',11800000.00,200000.00,'RETURNED','2026-03-20','2026-05-20','2026-04-15','WON',12000000.00,'第一中标候选人',64,'2026-10-17 00:51:09',NULL),(2,'TB2026-002','城东安置房二期工程',2,'城东城投发展集团',8580000.00,150000.00,'RETURNED','2026-06-25','2026-08-25','2026-07-20','WON',8600000.00,'邀标中标',64,'2026-10-17 00:51:09',NULL),(3,'TB2026-003','沿河路市政道路改造工程',3,'沿河路建设指挥部',5180000.00,100000.00,'RETURNED','2026-04-28','2026-06-28','2026-05-26','WON',5200000.00,'低价中标策略',64,'2026-10-17 00:51:09',NULL);
/*!40000 ALTER TABLE `rdm_project_bid` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_project_setup`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_setup` (
  `setup_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `setup_code` varchar(50) NOT NULL COMMENT '立项单号 LX2026-001',
  `project_id` bigint(20) DEFAULT NULL COMMENT '审批通过后回填 pm_project',
  `bid_id` bigint(20) DEFAULT NULL,
  `project_name` varchar(200) NOT NULL,
  `project_type` varchar(30) NOT NULL,
  `project_category` varchar(50) DEFAULT NULL COMMENT '项目分类',
  `portfolio_id` varchar(50) DEFAULT NULL COMMENT '所属项目集',
  `contract_id` bigint(20) DEFAULT NULL COMMENT '关联合同 rdm_contract',
  `team_id` bigint(20) NOT NULL COMMENT '承担小组 dept_id',
  `owner_partner_id` bigint(20) DEFAULT NULL,
  `contract_amount` decimal(14,2) NOT NULL DEFAULT '0.00',
  `budget_amount` decimal(14,2) DEFAULT NULL COMMENT '预算金额',
  `manager_user_id` bigint(20) DEFAULT NULL COMMENT '拟定项目经理',
  `contact_person` varchar(50) DEFAULT NULL COMMENT '对方联系人',
  `contact_phone` varchar(30) DEFAULT NULL COMMENT '对方电话',
  `target_cost_total` decimal(14,2) NOT NULL DEFAULT '0.00' COMMENT '目标成本合计',
  `plan_start_date` date DEFAULT NULL,
  `plan_end_date` date DEFAULT NULL,
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED',
  `priority` varchar(10) DEFAULT 'MEDIUM' COMMENT '优先级 HIGH/MEDIUM/LOW',
  `process_id` bigint(20) DEFAULT NULL,
  `members` json DEFAULT NULL COMMENT '拟定项目成员快照 [{userId,roleCode}]',
  `budget_json` json DEFAULT NULL COMMENT '目标成本明细',
  `description` varchar(1000) DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `wbs_json` text COMMENT '项目计划WBS(JSON)',
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`setup_id`),
  UNIQUE KEY `uk_setup_code` (`setup_code`),
  KEY `idx_setup_status` (`status`),
  KEY `fk_setup_project` (`project_id`),
  KEY `fk_setup_bid` (`bid_id`),
  KEY `fk_setup_partner` (`owner_partner_id`),
  CONSTRAINT `fk_setup_bid` FOREIGN KEY (`bid_id`) REFERENCES `rdm_project_bid` (`bid_id`),
  CONSTRAINT `fk_setup_partner` FOREIGN KEY (`owner_partner_id`) REFERENCES `rdm_partner` (`partner_id`),
  CONSTRAINT `fk_setup_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目立项单';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_setup` DISABLE KEYS */;
INSERT INTO `rdm_project_setup` VALUES (1,'LX2026-001',1,1,'滨江花园一期房建工程','HOUSE_BUILD',NULL,NULL,NULL,12,1,12000000.00,NULL,NULL,NULL,NULL,11300000.00,'2026-05-01','2027-04-30','APPROVED','MEDIUM',NULL,NULL,NULL,'责任成本已下达',NULL,NULL,64,'2026-10-17 00:51:09',NULL),(2,'LX2026-002',2,2,'城东安置房二期工程','HOUSE_BUILD',NULL,NULL,NULL,12,2,8600000.00,NULL,NULL,NULL,NULL,8100000.00,'2026-08-01','2027-07-31','APPROVED','MEDIUM',NULL,NULL,NULL,'责任成本已下达',NULL,NULL,64,'2026-10-17 00:51:09',NULL),(3,'LX2026-003',3,3,'沿河路市政道路改造工程','MUNICIPAL',NULL,NULL,NULL,13,3,5200000.00,NULL,NULL,NULL,NULL,4900000.00,'2026-06-01','2026-12-31','APPROVED','MEDIUM',NULL,NULL,NULL,'现已停工待复工',NULL,NULL,64,'2026-10-17 00:51:09',NULL);
/*!40000 ALTER TABLE `rdm_project_setup` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_partner`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_partner` (
  `partner_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `partner_code` varchar(30) NOT NULL COMMENT '编码 PT001',
  `partner_name` varchar(200) NOT NULL COMMENT '单位名称',
  `partner_type` varchar(30) NOT NULL COMMENT 'OWNER/SUBCONTRACTOR/SUPPLIER/LESSOR',
  `credit_code` varchar(50) DEFAULT NULL COMMENT '统一社会信用代码',
  `contact` varchar(50) DEFAULT NULL COMMENT '联系人',
  `phone` varchar(30) DEFAULT NULL,
  `address` varchar(255) DEFAULT NULL,
  `bank_info` varchar(255) DEFAULT NULL COMMENT '开户行及账号',
  `status` tinyint(4) NOT NULL DEFAULT '1' COMMENT '1有效 0停用',
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`partner_id`),
  UNIQUE KEY `uk_partner_code` (`partner_code`),
  KEY `idx_partner_type` (`partner_type`)
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='往来单位(业主/分包/供应商/租赁商)';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_partner` DISABLE KEYS */;
INSERT INTO `rdm_partner` VALUES (1,'PT001','滨江置业有限公司','OWNER','91330100MA2B1001X1','吴总','0571-88880001','杭州市滨江区江南大道100号',NULL,1,NULL,NULL,'2026-10-17 00:51:09',NULL),(2,'PT002','城东城投发展集团','OWNER','91330100MA2B1002X2','郑总','0571-88880002','杭州市城东新区府前路2号',NULL,1,NULL,NULL,'2026-10-17 00:51:09',NULL),(3,'PT003','沿河路建设指挥部','OWNER','91330100MA2B1003X3','何主任','0571-88880003','湖州市沿河路1号',NULL,1,NULL,NULL,'2026-10-17 00:51:09',NULL),(4,'PT004','华建劳务有限公司','SUBCONTRACTOR','91330100MA2B1004X4','刘经理','0571-88880004','杭州市萧山区劳务产业园6号',NULL,1,NULL,NULL,'2026-10-17 00:51:09',NULL),(5,'PT005','恒信建材有限公司','SUPPLIER','91330100MA2B1005X5','王经理','0571-88880005','杭州市余杭区建材市场18号',NULL,1,NULL,NULL,'2026-10-17 00:51:09',NULL),(6,'PT006','宏宇机械租赁有限公司','LESSOR','91330100MA2B1006X6','陈老板','0571-88880006','杭州市西湖区机械园9号',NULL,1,NULL,NULL,'2026-10-17 00:51:09',NULL),(7,'PT007','云启信息技术有限公司','OWNER','91330100MA2B1007X4','沈总','0571-88990001','杭州市滨江区江虹路456号云启大厦8层',NULL,1,NULL,NULL,'2026-10-18 13:24:30',NULL),(8,'PT008','星联软件服务有限公司','OWNER','91330100MA2B1008X5','顾经理','0571-88990002','杭州市余杭区数智产业园3幢',NULL,1,NULL,NULL,'2026-10-18 13:24:30',NULL),(9,'PT009','灵犀智能科技有限公司','OWNER','91330100MA2B1009X6','程总监','0571-88990003','杭州市西湖区云栖小镇12号',NULL,1,NULL,NULL,'2026-10-18 13:24:30',NULL);
/*!40000 ALTER TABLE `rdm_partner` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_budget`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_budget` (
  `budget_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `project_id` bigint(20) NOT NULL,
  `subject_id` bigint(20) NOT NULL,
  `amount` decimal(14,2) NOT NULL DEFAULT '0.00' COMMENT '责任成本金额',
  `remark` varchar(255) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`budget_id`),
  UNIQUE KEY `uk_budget` (`project_id`,`subject_id`),
  KEY `fk_budget_subject` (`subject_id`),
  CONSTRAINT `fk_budget_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_budget_subject` FOREIGN KEY (`subject_id`) REFERENCES `rdm_cost_subject` (`subject_id`)
) ENGINE=InnoDB AUTO_INCREMENT=201 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目目标成本';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_budget` DISABLE KEYS */;
INSERT INTO `rdm_budget` VALUES (183,1,1,3200000.00,'研发/测试/产品团队工资摊销',1,'2026-10-19 11:09:47'),(184,1,2,800000.00,'短信网关、地图/OCR接口采购',1,'2026-10-19 11:09:47'),(185,1,3,400000.00,'云主机、带宽、CDN、对象存储',1,'2026-10-19 11:09:47'),(186,1,4,250000.00,'IDE、正版组件与商业库授权',1,'2026-10-19 11:09:47'),(187,1,5,150000.00,'客户现场实施与驻场差旅',1,'2026-10-19 11:09:47'),(188,1,6,250000.00,'办公场地水电分摊',1,'2026-10-19 11:09:47'),(189,2,1,2400000.00,'移动端研发团队工资摊销',1,'2026-10-19 11:09:47'),(190,2,2,600000.00,'推送/IM云服务采购',1,'2026-10-19 11:09:47'),(191,2,3,300000.00,'移动网关与云资源',1,'2026-10-19 11:09:47'),(192,2,4,150000.00,'开发工具与SDK授权',1,'2026-10-19 11:09:47'),(193,2,5,80000.00,'应用上架与实施差旅',1,'2026-10-19 11:09:47'),(194,2,6,200000.00,'间接费用分摊',1,'2026-10-19 11:09:47'),(195,3,1,2800000.00,'算法/平台研发团队工资摊销',1,'2026-10-19 11:09:47'),(196,3,2,1000000.00,'数据标注与语料采购',1,'2026-10-19 11:09:47'),(197,3,3,600000.00,'GPU算力与推理云资源',1,'2026-10-19 11:09:47'),(198,3,4,300000.00,'大模型API与商业组件授权',1,'2026-10-19 11:09:47'),(199,3,5,100000.00,'交付实施差旅',1,'2026-10-19 11:09:47'),(200,3,6,180000.00,'间接费用分摊',1,'2026-10-19 11:09:47');
/*!40000 ALTER TABLE `rdm_budget` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_cost_ledger`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_cost_ledger` (
  `ledger_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `project_id` bigint(20) NOT NULL,
  `subject_id` bigint(20) NOT NULL COMMENT '成本科目',
  `amount` decimal(14,2) NOT NULL COMMENT '金额(成本恒为正)',
  `source_type` varchar(30) NOT NULL COMMENT 'MATERIAL_OUT/SUBCONTRACT_SETTLE/LABOR/EQUIPMENT/EXPENSE/ALLOCATE/OTHER',
  `source_id` bigint(20) DEFAULT NULL COMMENT '来源单据ID',
  `occur_date` date NOT NULL COMMENT '费用发生日期',
  `is_allocated` tinyint(4) NOT NULL DEFAULT '0' COMMENT '0实际发生 1间接费分摊',
  `remark` varchar(255) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`ledger_id`),
  KEY `idx_ledger_project` (`project_id`,`subject_id`),
  KEY `idx_ledger_source` (`source_type`,`source_id`),
  KEY `idx_ledger_date` (`occur_date`),
  KEY `fk_ledger_subject` (`subject_id`),
  CONSTRAINT `fk_ledger_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`),
  CONSTRAINT `fk_ledger_subject` FOREIGN KEY (`subject_id`) REFERENCES `rdm_cost_subject` (`subject_id`)
) ENGINE=InnoDB AUTO_INCREMENT=329 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目成本归集流水';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_cost_ledger` DISABLE KEYS */;
INSERT INTO `rdm_cost_ledger` VALUES (308,1,1,1200000.00,'LABOR',NULL,'2026-07-31',0,'研发团队5-7月工资归集',67,'2026-10-19 11:09:47'),(309,1,1,700000.00,'LABOR',NULL,'2026-09-30',0,'研发团队8-9月工资归集',67,'2026-10-19 11:09:47'),(310,1,2,520000.00,'OUTSOURCE',NULL,'2026-08-15',0,'短信网关与OCR接口年费采购',67,'2026-10-19 11:09:47'),(311,1,3,260000.00,'CLOUD',NULL,'2026-09-30',0,'云主机/带宽/CDN累计费用',67,'2026-10-19 11:09:47'),(312,1,4,180000.00,'LICENSE',NULL,'2026-07-10',0,'IDE全家桶与正版组件授权',67,'2026-10-19 11:09:47'),(313,1,5,90000.00,'TRAVEL',NULL,'2026-09-20',0,'客户现场实施与验收差旅',67,'2026-10-19 11:09:47'),(314,1,6,130000.00,'ALLOCATE',NULL,'2026-09-30',1,'公司期间费用分摊',67,'2026-10-19 11:09:47'),(315,2,1,900000.00,'LABOR',NULL,'2026-07-31',0,'移动端团队5-7月工资归集',67,'2026-10-19 11:09:47'),(316,2,1,550000.00,'LABOR',NULL,'2026-09-30',0,'移动端团队8-9月工资归集',67,'2026-10-19 11:09:47'),(317,2,2,310000.00,'OUTSOURCE',NULL,'2026-08-20',0,'推送与IM云服务年费',67,'2026-10-19 11:09:47'),(318,2,3,190000.00,'CLOUD',NULL,'2026-09-30',0,'移动网关与云资源累计费用',67,'2026-10-19 11:09:47'),(319,2,4,95000.00,'LICENSE',NULL,'2026-06-30',0,'开发工具与SDK授权',67,'2026-10-19 11:09:47'),(320,2,5,40000.00,'TRAVEL',NULL,'2026-08-28',0,'应用上架与驻场实施',67,'2026-10-19 11:09:47'),(321,2,6,110000.00,'ALLOCATE',NULL,'2026-09-30',1,'公司期间费用分摊',67,'2026-10-19 11:09:47'),(322,3,1,1050000.00,'LABOR',NULL,'2026-07-31',0,'算法团队5-7月工资归集',67,'2026-10-19 11:09:47'),(323,3,1,650000.00,'LABOR',NULL,'2026-09-30',0,'算法团队8-9月工资归集',67,'2026-10-19 11:09:47'),(324,3,2,620000.00,'OUTSOURCE',NULL,'2026-08-31',0,'数据标注与语料采购结算',67,'2026-10-19 11:09:47'),(325,3,3,410000.00,'CLOUD',NULL,'2026-09-30',0,'GPU算力租用与推理服务费用',67,'2026-10-19 11:09:47'),(326,3,4,210000.00,'LICENSE',NULL,'2026-07-15',0,'大模型API调用与组件授权',67,'2026-10-19 11:09:47'),(327,3,5,55000.00,'TRAVEL',NULL,'2026-09-10',0,'中台交付实施差旅',67,'2026-10-19 11:09:47'),(328,3,6,90000.00,'ALLOCATE',NULL,'2026-09-30',1,'公司期间费用分摊',67,'2026-10-19 11:09:47');
/*!40000 ALTER TABLE `rdm_cost_ledger` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_cost_subject`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_cost_subject` (
  `subject_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `subject_code` varchar(30) NOT NULL,
  `subject_name` varchar(100) NOT NULL,
  `parent_id` bigint(20) DEFAULT NULL COMMENT '父科目, NULL为一级',
  `sort_order` int(11) NOT NULL DEFAULT '1',
  `status` tinyint(4) NOT NULL DEFAULT '1',
  PRIMARY KEY (`subject_id`),
  UNIQUE KEY `uk_subject_code` (`subject_code`),
  KEY `fk_subject_parent` (`parent_id`),
  CONSTRAINT `fk_subject_parent` FOREIGN KEY (`parent_id`) REFERENCES `rdm_cost_subject` (`subject_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='成本科目树';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_cost_subject` DISABLE KEYS */;
INSERT INTO `rdm_cost_subject` VALUES (1,'LABOR','人力成本',NULL,1,1),(2,'OUTSOURCE','外包与采购',NULL,2,1),(3,'CLOUD','云资源费用',NULL,3,1),(4,'LICENSE','软件许可',NULL,4,1),(5,'TRAVEL','差旅与实施',NULL,5,1),(6,'INDIRECT','间接费用',NULL,6,1);
/*!40000 ALTER TABLE `rdm_cost_subject` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_settlement`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_settlement` (
  `settlement_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `settlement_code` varchar(50) NOT NULL COMMENT 'JS2026-IN-001',
  `project_id` bigint(20) NOT NULL,
  `contract_id` bigint(20) NOT NULL,
  `direction` varchar(10) NOT NULL COMMENT 'IN对业主结算/OUT对分包结算',
  `period` varchar(10) DEFAULT NULL COMMENT '结算期间',
  `amount` decimal(14,2) NOT NULL DEFAULT '0.00' COMMENT '申报金额',
  `confirmed_amount` decimal(14,2) DEFAULT NULL COMMENT '审定金额',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  `process_id` bigint(20) DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`settlement_id`),
  UNIQUE KEY `uk_settlement_code` (`settlement_code`),
  KEY `idx_settlement_project` (`project_id`),
  KEY `idx_settlement_status` (`status`),
  KEY `fk_settle_contract` (`contract_id`),
  CONSTRAINT `fk_settle_contract` FOREIGN KEY (`contract_id`) REFERENCES `rdm_contract` (`contract_id`),
  CONSTRAINT `fk_settle_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='结算管理';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_settlement` DISABLE KEYS */;
INSERT INTO `rdm_settlement` VALUES (1,'JS2026-IN-001',1,1,'IN','2026-06',1420000.00,1420000.00,'CONFIRMED',NULL,'6月进度款结算，已开票',68,'2026-10-17 00:51:09',NULL),(2,'JS2026-IN-002',1,1,'IN','2026-07',1800000.00,1800000.00,'CONFIRMED',NULL,'7月进度款结算',68,'2026-10-17 00:51:09',NULL),(3,'JS2026-IN-003',1,1,'IN','2026-08',1980000.00,1980000.00,'CONFIRMED',NULL,'8月进度款结算',68,'2026-10-17 00:51:09',NULL),(4,'JS2026-OUT-001',1,2,'OUT','2026-06',560000.00,560000.00,'CONFIRMED',NULL,'劳务分包6月计量',68,'2026-10-17 00:51:09',NULL),(5,'JS2026-OUT-002',1,2,'OUT','2026-07',620000.00,620000.00,'CONFIRMED',NULL,'劳务分包7月计量',68,'2026-10-17 00:51:09',NULL),(6,'JS2026-IN-004',1,1,'IN','2026-08',1800000.00,1760000.00,'CONFIRMED',NULL,'2026-08 月度产值确认',67,'2026-10-19 00:33:33',NULL),(7,'JS2026-OUT-003',1,2,'OUT','2026-08',600000.00,585000.00,'APPROVING',NULL,'主体劳务 8 月进度款结算',67,'2026-10-19 00:33:33',NULL);
/*!40000 ALTER TABLE `rdm_settlement` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_fund`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_fund` (
  `fund_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `fund_code` varchar(50) NOT NULL COMMENT 'ZJ2026-001',
  `project_id` bigint(20) NOT NULL,
  `contract_id` bigint(20) DEFAULT NULL,
  `settlement_id` bigint(20) DEFAULT NULL COMMENT '关联结算单 pm_settlement.settlement_id',
  `direction` varchar(10) NOT NULL COMMENT 'IN收款/OUT付款',
  `fund_type` varchar(20) NOT NULL COMMENT 'ADVANCE预付/PROGRESS进度/SETTLE结算款/RETENTION质保金/BOND保证金保函',
  `amount` decimal(14,2) NOT NULL DEFAULT '0.00',
  `planned_date` date DEFAULT NULL COMMENT '计划收付日期',
  `actual_date` date DEFAULT NULL COMMENT '实际收付日期',
  `status` varchar(20) NOT NULL DEFAULT 'PLANNED' COMMENT 'PLANNED/APPROVING/RECEIVED/PAID/CANCELLED',
  `process_id` bigint(20) DEFAULT NULL,
  `bank_account` varchar(100) DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`fund_id`),
  UNIQUE KEY `uk_fund_code` (`fund_code`),
  KEY `idx_fund_project` (`project_id`),
  KEY `idx_fund_status` (`status`),
  KEY `idx_fund_planned` (`planned_date`),
  KEY `fk_fund_contract` (`contract_id`),
  KEY `fk_fund_settlement` (`settlement_id`),
  CONSTRAINT `fk_fund_contract` FOREIGN KEY (`contract_id`) REFERENCES `rdm_contract` (`contract_id`),
  CONSTRAINT `fk_fund_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`),
  CONSTRAINT `fk_fund_settlement` FOREIGN KEY (`settlement_id`) REFERENCES `rdm_settlement` (`settlement_id`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='资金收付与保证金';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_fund` DISABLE KEYS */;
INSERT INTO `rdm_fund` VALUES (1,'ZJ2026-001',1,1,NULL,'IN','ADVANCE',2400000.00,'2026-05-10','2026-05-12','RECEIVED',NULL,NULL,'预付款20%',70,'2026-10-17 00:51:09',NULL),(2,'ZJ2026-002',1,1,1,'IN','PROGRESS',1136000.00,'2026-07-10','2026-07-11','RECEIVED',NULL,NULL,'6月进度款80%(核销6月结算)',70,'2026-10-17 00:51:09',NULL),(3,'ZJ2026-003',1,1,2,'IN','PROGRESS',1440000.00,'2026-08-10','2026-08-12','RECEIVED',NULL,NULL,'7月进度款80%(核销7月结算)',70,'2026-10-17 00:51:09',NULL),(4,'ZJ2026-004',1,1,3,'IN','PROGRESS',1584000.00,'2026-09-10',NULL,'PLANNED',NULL,NULL,'8月进度款80%，待业主支付',70,'2026-10-17 00:51:09',NULL),(5,'ZJ2026-005',1,1,NULL,'IN','RETENTION',360000.00,'2027-07-01',NULL,'PLANNED',NULL,NULL,'质保金3%(合同额计)',70,'2026-10-17 00:51:09',NULL),(6,'ZJ2026-006',1,2,4,'OUT','PROGRESS',504000.00,'2026-07-20','2026-07-22','PAID',NULL,NULL,'劳务分包6月90%(核销分包结算1)',70,'2026-10-17 00:51:09',NULL),(7,'ZJ2026-007',1,2,5,'OUT','PROGRESS',558000.00,'2026-08-20','2026-08-21','PAID',NULL,NULL,'劳务分包7月90%(核销分包结算2)',70,'2026-10-17 00:51:09',NULL),(8,'ZJ2026-008',2,4,NULL,'IN','ADVANCE',1720000.00,'2026-08-05','2026-08-06','RECEIVED',NULL,NULL,'预付款20%',70,'2026-10-17 00:51:09',NULL),(9,'ZJ2026-009',3,5,NULL,'IN','ADVANCE',780000.00,'2026-06-10','2026-06-15','RECEIVED',NULL,NULL,'预付款15%',70,'2026-10-17 00:51:09',NULL),(10,'ZJ2026-010',1,1,NULL,'IN','PROGRESS',1760000.00,'2026-09-15','2026-09-20','RECEIVED',NULL,NULL,'2026-08 月度进度款到账',67,'2026-10-19 00:33:33',NULL),(11,'ZJ2026-011',1,2,NULL,'OUT','PROGRESS',585000.00,'2026-10-10',NULL,'APPROVING',NULL,NULL,'主体劳务 8 月进度款付款申请',67,'2026-10-19 00:33:33',NULL);
/*!40000 ALTER TABLE `rdm_fund` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_change`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_change` (
  `change_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `change_code` varchar(50) NOT NULL COMMENT 'QZ2026-001',
  `project_id` bigint(20) NOT NULL,
  `contract_id` bigint(20) DEFAULT NULL COMMENT '关联合同',
  `change_type` varchar(20) NOT NULL COMMENT 'DESIGN_CHANGE设计变更/SITE_VISA现场签证/CLAIM索赔',
  `title` varchar(200) NOT NULL,
  `amount` decimal(14,2) NOT NULL DEFAULT '0.00' COMMENT '申报金额',
  `confirmed_amount` decimal(14,2) DEFAULT NULL COMMENT '确认金额(业主确认后)',
  `cause` varchar(1000) DEFAULT NULL COMMENT '变更原因及依据',
  `impact` varchar(1000) DEFAULT NULL COMMENT '影响分析',
  `remark` varchar(500) DEFAULT NULL COMMENT '备注',
  `items_json` text COMMENT '结构化变更明细(JSON)',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  `confirmed_date` date DEFAULT NULL,
  `settlement_id` bigint(20) DEFAULT NULL COMMENT '进入哪次结算 pm_settlement.settlement_id',
  `process_id` bigint(20) DEFAULT NULL,
  `file_ids` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`change_id`),
  UNIQUE KEY `uk_change_code` (`change_code`),
  KEY `idx_change_project` (`project_id`),
  KEY `idx_change_status` (`status`),
  KEY `fk_change_contract` (`contract_id`),
  KEY `fk_change_settlement` (`settlement_id`),
  CONSTRAINT `fk_change_contract` FOREIGN KEY (`contract_id`) REFERENCES `rdm_contract` (`contract_id`),
  CONSTRAINT `fk_change_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`),
  CONSTRAINT `fk_change_settlement` FOREIGN KEY (`settlement_id`) REFERENCES `rdm_settlement` (`settlement_id`)
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='签证变更';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_change` DISABLE KEYS */;
INSERT INTO `rdm_change` VALUES (1,'QZ2026-001',1,1,'SITE_VISA','地下室底标高加深增加土方及垫层',80000.00,80000.00,'设计变更单D-005，业主代表现场确认',NULL,NULL,NULL,'CONFIRMED','2026-08-15',2,NULL,NULL,68,'2026-10-17 00:51:09','2026-10-17 00:51:09'),(2,'QZ2026-002',3,5,'DESIGN_CHANGE','雨污水管材由Ⅱ级升Ⅰ级',150000.00,NULL,'设计变更单D-011，已报监理待业主确认',NULL,NULL,NULL,'APPROVING',NULL,NULL,NULL,NULL,68,'2026-10-17 00:51:09',NULL),(3,'QZ2026-003',1,1,'DESIGN_CHANGE','外立面造型调整增加铝板幕墙',260000.00,NULL,'建设单位下发设计变更通知单 LS-2026-08','工期顺延 12 天，幕墙深化图重新报审',NULL,NULL,'APPROVING',NULL,NULL,NULL,NULL,67,'2026-10-19 00:33:33',NULL),(4,'QZ2026-004',2,4,'SITE_VISA','基坑排水方案变更增加降水台班',45000.00,42000.00,'连续降雨导致地下水位高于方案预期','增加降水台班 45 个',NULL,NULL,'CONFIRMED','2026-09-28',NULL,NULL,NULL,67,'2026-10-19 00:33:33',NULL),(5,'QZ2026-005',3,5,'CLAIM','管线迁改费用索赔',120000.00,NULL,'现状燃气管线迁改由建设单位负责，实际由我方垫资实施','索赔成立后冲减项目成本',NULL,NULL,'DRAFT',NULL,NULL,NULL,NULL,67,'2026-10-19 00:33:33',NULL),(6,'QZ2026-006',1,2,'CLAIM','劳务班组窝工索赔',30000.00,NULL,'混凝土供应中断导致班组停工 3 天','按合同条款补偿窝工费用',NULL,NULL,'DRAFT',NULL,NULL,NULL,NULL,67,'2026-10-19 00:33:33',NULL);
/*!40000 ALTER TABLE `rdm_change` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_purchase`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_purchase` (
  `purchase_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `purchase_code` varchar(50) NOT NULL COMMENT 'CG2026-001',
  `project_id` bigint(20) NOT NULL,
  `partner_id` bigint(20) DEFAULT NULL COMMENT '拟供应商',
  `material_id` bigint(20) DEFAULT NULL COMMENT '主材(多物料可走明细JSON)',
  `title` varchar(200) NOT NULL,
  `quantity` decimal(12,2) DEFAULT NULL,
  `amount` decimal(14,2) NOT NULL DEFAULT '0.00' COMMENT '预计金额',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/APPROVED/REJECTED/RECEIVED',
  `process_id` bigint(20) DEFAULT NULL,
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`purchase_id`),
  UNIQUE KEY `uk_purchase_code` (`purchase_code`),
  KEY `idx_purchase_project` (`project_id`),
  KEY `idx_purchase_status` (`status`),
  KEY `fk_purchase_partner` (`partner_id`),
  KEY `fk_purchase_material` (`material_id`),
  CONSTRAINT `fk_purchase_material` FOREIGN KEY (`material_id`) REFERENCES `pm_material` (`material_id`),
  CONSTRAINT `fk_purchase_partner` FOREIGN KEY (`partner_id`) REFERENCES `rdm_partner` (`partner_id`),
  CONSTRAINT `fk_purchase_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='采购申请';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_purchase` DISABLE KEYS */;
/*!40000 ALTER TABLE `rdm_purchase` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_project_acceptance`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_acceptance` (
  `accept_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id` bigint(20) NOT NULL COMMENT '项目 pm_project',
  `name` varchar(200) NOT NULL COMMENT '验收事项',
  `category` varchar(20) NOT NULL DEFAULT 'STAGE' COMMENT 'STAGE分部验收/COMPLETION竣工验收/DELIVERY交付',
  `accept_date` date DEFAULT NULL COMMENT '验收日期',
  `result` varchar(20) NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING待验收/PASS通过/CONDITIONAL整改后通过/FAIL不通过',
  `participants` varchar(500) DEFAULT NULL COMMENT '参与单位/人员',
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`accept_id`),
  KEY `idx_accept_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目验收交付';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_acceptance` DISABLE KEYS */;
INSERT INTO `rdm_project_acceptance` VALUES (1,1,'桩基子分部工程验收','STAGE','2026-07-20','PASS','建设/监理/设计/施工四方','一次验收通过',66,'2026-10-16 23:52:39'),(2,1,'地下室结构验收','STAGE','2026-08-15','CONDITIONAL','建设/监理/施工','局部蜂窝麻面整改后复验通过',66,'2026-10-16 23:52:39'),(3,1,'主体结构分部验收','STAGE',NULL,'PENDING','待定','预计2026-11月初',66,'2026-10-16 23:52:39'),(4,1,'竣工验收','COMPLETION',NULL,'PENDING','待定',NULL,66,'2026-10-16 23:52:39');
/*!40000 ALTER TABLE `rdm_project_acceptance` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_progress`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_progress` (
  `progress_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `project_id` bigint(20) NOT NULL,
  `contract_id` bigint(20) DEFAULT NULL COMMENT '计量对应的合同',
  `period` varchar(10) NOT NULL COMMENT '所属月份 2026-09',
  `plan_value` decimal(14,2) DEFAULT NULL COMMENT '本月计划产值',
  `actual_value` decimal(14,2) NOT NULL DEFAULT '0.00' COMMENT '本月完成产值(计量)',
  `percent` decimal(5,2) DEFAULT NULL COMMENT '累计形象进度%',
  `description` varchar(1000) DEFAULT NULL COMMENT '形象进度说明',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/CONFIRMED/REJECTED',
  `process_id` bigint(20) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`progress_id`),
  UNIQUE KEY `uk_progress` (`project_id`,`period`),
  KEY `idx_progress_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=16 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='进度与计量报量';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_progress` DISABLE KEYS */;
INSERT INTO `rdm_progress` VALUES (1,1,1,'2026-05',1800000.00,1720000.00,15.20,'基础土方与垫层完成，主体验收前准备','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(2,1,1,'2026-06',2600000.00,2540000.00,37.80,'主体结构施工至 8 层','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(3,1,1,'2026-07',3000000.00,2890000.00,62.50,'主体结构封顶，二次结构插入','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(4,1,1,'2026-08',2800000.00,2755000.00,86.10,'砌体与机电预埋同步推进','APPROVING',NULL,67,'2026-10-19 00:33:33',NULL),(5,2,4,'2026-08',1500000.00,1460000.00,18.00,'桩基完成 60%，现场道路硬化','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(6,2,4,'2026-09',2200000.00,2180000.00,44.50,'地下室结构完成 70%','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(7,2,4,'2026-10',2600000.00,2490000.00,74.20,'主体施工至 5 层','APPROVING',NULL,67,'2026-10-19 00:33:33',NULL),(8,3,5,'2026-06',900000.00,880000.00,16.50,'路基清表与雨污水管道开挖','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(9,3,5,'2026-07',1300000.00,1265000.00,40.80,'管道铺设完成 2.4km','CONFIRMED',NULL,67,'2026-10-19 00:33:33',NULL),(10,3,5,'2026-08',1500000.00,1420000.00,68.30,'水稳层摊铺过半','APPROVING',NULL,67,'2026-10-19 00:33:33',NULL),(11,3,2,'2026-09',800000.00,760000.00,82.60,'沥青面层备料，照明预埋','DRAFT',NULL,67,'2026-10-19 00:33:33',NULL);
/*!40000 ALTER TABLE `rdm_progress` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_project_doc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_doc` (
  `doc_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id` bigint(20) NOT NULL COMMENT '项目 pm_project',
  `doc_name` varchar(200) NOT NULL COMMENT '文档名称',
  `file_id` bigint(20) DEFAULT NULL COMMENT '关联 aoa_file_list.file_id',
  `category` varchar(20) NOT NULL DEFAULT 'OTHER' COMMENT 'PLAN方案/DRAWING图纸/REPORT报告/CONTRACT合同/OTHER其他',
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`doc_id`),
  KEY `idx_doc_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目文档';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_doc` DISABLE KEYS */;
INSERT INTO `rdm_project_doc` VALUES (1,1,'施工组织设计(总)',NULL,'PLAN','已审批执行版',66,'2026-10-16 23:52:39'),(2,1,'桩基检测报告(三类桩处理完成)',NULL,'REPORT','检测结果合格',66,'2026-10-16 23:52:39'),(3,1,'图纸会审纪要(第3期)',NULL,'DRAWING','结构专业问题闭环',75,'2026-10-16 23:52:39'),(4,1,'监理周报(第18期)',NULL,'REPORT','本周进度/安全汇总',75,'2026-10-16 23:52:39'),(5,2,'二次结构施工方案',NULL,'PLAN','报监理审批中',68,'2026-10-16 23:52:39'),(6,3,'znt-main-202610190936.zip',1069,'CODE','源码归档 golden-weave/znt@main',67,'2026-10-19 09:36:17');
/*!40000 ALTER TABLE `rdm_project_doc` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_project_issue`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_issue` (
  `issue_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id` bigint(20) NOT NULL COMMENT '项目 pm_project',
  `issue_type` varchar(10) NOT NULL DEFAULT 'ISSUE' COMMENT 'RISK风险/ISSUE问题',
  `title` varchar(200) NOT NULL COMMENT '标题',
  `level` varchar(10) NOT NULL DEFAULT 'MEDIUM' COMMENT '级别 HIGH/MEDIUM/LOW',
  `status` varchar(20) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/HANDLING/RESOLVED',
  `owner_id` bigint(20) DEFAULT NULL COMMENT '责任人 aoa_user',
  `plan_resolve_date` date DEFAULT NULL COMMENT '计划解决日期',
  `resolved_date` date DEFAULT NULL COMMENT '实际解决日期',
  `description` varchar(1000) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`issue_id`),
  KEY `idx_issue_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目风险/问题';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_issue` DISABLE KEYS */;
INSERT INTO `rdm_project_issue` VALUES (1,1,'RISK','南侧高压线迁移可能滞后影响塔吊布置','HIGH','HANDLING',66,'2026-11-15',NULL,'电力公司迁移计划未最终确认, 需每周跟进',66,'2026-10-16 23:52:39'),(2,1,'ISSUE','混凝土供应紧张导致夜间浇筑','MEDIUM','RESOLVED',74,'2026-09-20','2026-09-18','已协调第二家搅拌站备用供应',66,'2026-10-16 23:52:39'),(3,3,'ISSUE','K1+000段管线迁改滞后导致停工','HIGH','OPEN',67,'2026-11-30',NULL,'燃气与电力迁改未完成, 已停工, 待业主协调',67,'2026-10-16 23:52:39'),(4,2,'RISK','冬季施工混凝土强度增长缓慢','MEDIUM','HANDLING',68,'2026-12-15',NULL,'需提前编制冬施方案并储备保温材料',68,'2026-10-16 23:52:39');
/*!40000 ALTER TABLE `rdm_project_issue` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_project_log`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_project_log` (
  `log_id` bigint(20) NOT NULL AUTO_INCREMENT COMMENT '主键',
  `project_id` bigint(20) NOT NULL COMMENT '项目 pm_project',
  `action` varchar(30) NOT NULL COMMENT '动作: STATUS/TASK/MEMBER/EDIT',
  `detail` varchar(500) NOT NULL COMMENT '动态描述',
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`log_id`),
  KEY `idx_log_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='项目动态';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_project_log` DISABLE KEYS */;
INSERT INTO `rdm_project_log` VALUES (1,1,'STATUS','项目由立项审批通过后正式开工',68,'2026-10-16 23:33:15'),(2,3,'STATUS','因管线拆迁问题暂停施工, 待复工',67,'2026-10-16 23:33:15'),(3,1,'STATUS','暂停',67,'2026-10-18 13:25:56');
/*!40000 ALTER TABLE `rdm_project_log` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_contract`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_contract` (
  `contract_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `contract_code` varchar(50) NOT NULL COMMENT 'HT2026-S-001',
  `contract_name` varchar(200) NOT NULL,
  `contract_type` varchar(20) NOT NULL COMMENT 'OWNER收入/SUBCONTRACT分包/PURCHASE采购/LEASE租赁',
  `project_id` bigint(20) NOT NULL,
  `partner_id` bigint(20) NOT NULL COMMENT '签约对方 pm_partner',
  `amount` decimal(14,2) NOT NULL DEFAULT '0.00',
  `sign_date` date DEFAULT NULL,
  `start_date` date DEFAULT NULL,
  `end_date` date DEFAULT NULL COMMENT '履行截止(到期预警)',
  `payment_terms` varchar(500) DEFAULT NULL COMMENT '付款/收款条款',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/APPROVING/ACTIVE/FINISHED/TERMINATED',
  `process_id` bigint(20) DEFAULT NULL,
  `file_ids` varchar(500) DEFAULT NULL COMMENT '合同附件 file_id 逗号分隔',
  `remark` varchar(500) DEFAULT NULL,
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`contract_id`),
  UNIQUE KEY `uk_contract_code` (`contract_code`),
  KEY `idx_contract_project` (`project_id`),
  KEY `idx_contract_status` (`status`),
  KEY `idx_contract_end` (`end_date`),
  KEY `fk_contract_partner` (`partner_id`),
  CONSTRAINT `fk_contract_partner` FOREIGN KEY (`partner_id`) REFERENCES `rdm_partner` (`partner_id`),
  CONSTRAINT `fk_contract_project` FOREIGN KEY (`project_id`) REFERENCES `rdm_project` (`project_id`)
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同台账';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_contract` DISABLE KEYS */;
INSERT INTO `rdm_contract` VALUES (1,'HT2026-S-001','滨江花园一期施工总承包合同','OWNER',1,1,12000000.00,'2026-04-20','2026-05-01','2027-04-30','按月计量支付至80%，竣工结算后付至97%，3%质保金一年后返还','ACTIVE',NULL,NULL,NULL,64,'2026-10-17 00:51:09',NULL),(2,'HT2026-F-001','滨江花园主体劳务分包合同','SUBCONTRACT',1,4,2600000.00,'2026-04-28','2026-05-10','2027-03-31','按进度计量支付90%，结算后付清','ACTIVE',NULL,NULL,NULL,68,'2026-10-17 00:51:09',NULL),(3,'HT2026-C-001','滨江花园主材采购合同(钢筋/混凝土)','PURCHASE',1,5,1200000.00,'2026-04-30','2026-05-01','2026-12-31','按批结算，货到付款95%','ACTIVE',NULL,NULL,NULL,71,'2026-10-17 00:51:09',NULL),(4,'HT2026-S-002','城东安置房二期施工总承包合同','OWNER',2,2,8600000.00,'2026-07-25','2026-08-01','2027-07-31','按月计量支付至80%，竣工结算后付至97%，3%质保金一年后返还','ACTIVE',NULL,NULL,NULL,64,'2026-10-17 00:51:09',NULL),(5,'HT2026-S-003','沿河路市政道路改造施工合同','OWNER',3,3,5200000.00,'2026-05-28','2026-06-01','2026-12-31','按月计量支付至75%','ACTIVE',NULL,NULL,NULL,64,'2026-10-17 00:51:09',NULL);
/*!40000 ALTER TABLE `rdm_contract` ENABLE KEYS */;
DROP TABLE IF EXISTS `rdm_contract_doc`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `rdm_contract_doc` (
  `contract_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `contract_code` varchar(50) NOT NULL COMMENT '合同编号 HT2026...',
  `contract_name` varchar(200) NOT NULL,
  `contract_type` varchar(30) DEFAULT NULL COMMENT '合同类型',
  `contract_nature` varchar(30) DEFAULT NULL COMMENT '合同性质',
  `category` varchar(50) DEFAULT NULL COMMENT '合同分类',
  `our_party` varchar(100) DEFAULT NULL COMMENT '我方主体',
  `our_role` varchar(10) DEFAULT NULL COMMENT '我方角色 A=单方/甲方 B=乙方',
  `partner_id` bigint(20) DEFAULT NULL,
  `partner_name` varchar(200) DEFAULT NULL COMMENT '对方单位快照',
  `partner_type` varchar(30) DEFAULT NULL COMMENT '对方类型 客户/供应商',
  `credit_code` varchar(60) DEFAULT NULL COMMENT '统一社会信用代码',
  `contact_person` varchar(50) DEFAULT NULL,
  `contact_phone` varchar(30) DEFAULT NULL,
  `address` varchar(255) DEFAULT NULL,
  `amount` decimal(14,2) DEFAULT NULL COMMENT '合同金额',
  `currency` varchar(20) NOT NULL DEFAULT 'CNY',
  `sign_date` date DEFAULT NULL,
  `start_date` date DEFAULT NULL COMMENT '生效日期',
  `end_date` date DEFAULT NULL COMMENT '截止日期',
  `owner_id` bigint(20) DEFAULT NULL COMMENT '负责人',
  `remark` varchar(500) DEFAULT NULL,
  `source` varchar(20) DEFAULT NULL COMMENT '正文来源 TEMPLATE/UPLOAD',
  `tpl_id` bigint(20) DEFAULT NULL COMMENT '使用模板',
  `content` mediumtext COMMENT '合同正文',
  `status` varchar(20) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT起草中/SIGNING签署中/EFFECT已生效/PERFORMING履约中/DONE已完成/TERMINATED已终止/ARCHIVED已归档/VOIDED已归销',
  `progress` decimal(5,2) NOT NULL DEFAULT '0.00' COMMENT '履约进度%',
  `details_json` json DEFAULT NULL COMMENT '合同明细',
  `plans_json` json DEFAULT NULL COMMENT '收付款计划',
  `attachments_json` json DEFAULT NULL COMMENT '附件',
  `create_by` bigint(20) DEFAULT NULL,
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time` datetime DEFAULT NULL ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`contract_id`),
  UNIQUE KEY `uk_doc_code` (`contract_code`),
  KEY `idx_doc_status` (`status`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='合同单据(台账)';
/*!40101 SET character_set_client = @saved_cs_client */;

/*!40000 ALTER TABLE `rdm_contract_doc` DISABLE KEYS */;
INSERT INTO `rdm_contract_doc` VALUES (1,'HT202610157251','杨测试','SALE','销售','销售合同','江西总公司','A',NULL,'15测试','客户','91360100MA35XXXX00','哈哈','13800000001','南昌市高新区',12.00,'CNY','2026-10-16','2026-10-16','2026-10-29',67,NULL,'TEMPLATE',7,NULL,'SIGNING',0.00,NULL,NULL,NULL,1,'2026-10-18 15:12:27',NULL),(2,'HT202610152810','测试合同啊','SALE','销售','销售合同','江西总公司','A',NULL,'15测试','客户','91360100MA35XXXX00','哈哈','13800000001','南昌市高新区',321321321.00,'CNY','2026-10-16','2026-10-16','2026-10-23',67,NULL,'TEMPLATE',5,NULL,'SIGNING',0.00,NULL,NULL,NULL,1,'2026-10-18 15:12:27',NULL),(3,'HT202610156609',' ck哈儿无','SALE','销售','销售合同','江西总公司','A',NULL,NULL,'客户',NULL,NULL,NULL,NULL,NULL,'CNY',NULL,NULL,NULL,74,NULL,'TEMPLATE',NULL,NULL,'DRAFT',0.00,NULL,NULL,NULL,1,'2026-10-18 15:12:27',NULL),(4,'HT202601022165','测试合同','SALE','销售','销售合同','江西总公司','A',NULL,'北京坦阳科技有限公司','客户',NULL,NULL,NULL,NULL,NULL,'CNY',NULL,NULL,NULL,74,NULL,'TEMPLATE',NULL,NULL,'DRAFT',0.00,NULL,NULL,NULL,1,'2026-10-18 15:12:27',NULL),(5,'HT202606726661','劳动合同v3','LABOR','劳动','劳动合同','江西总公司','A',NULL,'王宁','客户',NULL,NULL,NULL,NULL,NULL,'CNY',NULL,NULL,NULL,74,NULL,'TEMPLATE',1,NULL,'EFFECT',100.00,NULL,NULL,NULL,1,'2026-10-18 15:12:44',NULL),(6,'HT202605281','采购052801','EQUIP','采购','设备采购','江西总公司','A',NULL,'济南尚创网络公司','供应商','91370100MA3YYYYY00',NULL,NULL,NULL,3000.00,'CNY',NULL,'2026-05-28','2026-05-28',74,NULL,'TEMPLATE',NULL,NULL,'PERFORMING',60.00,NULL,NULL,NULL,1,'2026-10-18 15:12:44',NULL),(7,'HT202605273813','20260501采购','EQUIP','采购','设备采购','江西总公司','A',NULL,'济南尚创网络公司','供应商','91370100MA3YYYYY00',NULL,NULL,NULL,9000.00,'CNY',NULL,'2026-05-27','2026-05-28',74,NULL,'TEMPLATE',NULL,NULL,'DONE',100.00,NULL,NULL,NULL,1,'2026-10-18 15:12:44',NULL),(8,'HT202605213130','软件授权合同v5','SOFTWARE','销售','软件销售','江西总公司','A',NULL,'滕州的手套厂','客户',NULL,NULL,NULL,NULL,NULL,'CNY',NULL,'2026-06-21','2026-06-22',74,NULL,'TEMPLATE',NULL,NULL,'EFFECT',0.00,NULL,NULL,NULL,1,'2026-10-18 15:12:44',NULL);
/*!40000 ALTER TABLE `rdm_contract_doc` ENABLE KEYS */;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

