-- MySQL dump 10.13  Distrib 8.0.17, for Win64 (x86_64)
--
-- Host: localhost    Database: oasys
-- ------------------------------------------------------
-- Server version	8.0.17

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

--
-- Table structure for table `aoa_sys_menu`
--

DROP TABLE IF EXISTS `aoa_sys_menu`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `aoa_sys_menu` (
  `menu_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `menu_name` varchar(100) DEFAULT NULL,
  `menu_icon` varchar(255) DEFAULT NULL,
  `menu_url` varchar(255) DEFAULT NULL,
  `parent_id` bigint(20) DEFAULT '0',
  `sort_id` int(11) DEFAULT '0',
  `menu_grade` int(11) DEFAULT NULL,
  `menu_type` varchar(50) DEFAULT NULL,
  `is_show` varchar(10) DEFAULT 'true',
  `perm_code` varchar(100) DEFAULT NULL,
  PRIMARY KEY (`menu_id`),
  KEY `idx_menu_parent` (`parent_id`),
  KEY `idx_menu_sort` (`sort_id`),
  CONSTRAINT `fk_menu_parent` FOREIGN KEY (`parent_id`) REFERENCES `aoa_sys_menu` (`menu_id`) ON DELETE SET NULL ON UPDATE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=54 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='系统菜单';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `aoa_sys_menu`
--

LOCK TABLES `aoa_sys_menu` WRITE;
/*!40000 ALTER TABLE `aoa_sys_menu` DISABLE KEYS */;
INSERT INTO `aoa_sys_menu` VALUES (1,'首页','House','/dashboard',NULL,1,1,'C','true','dashboard'),(2,'系统管理','Setting','/system',NULL,15,1,'M','true','system'),(3,'考勤日程','Calendar','/attendance',NULL,5,1,'M','true','attendance'),(4,'流程中心','Tickets','/process',NULL,2,1,'M','true','process'),(5,'任务管理','List','/task',NULL,3,1,'M','true','task'),(6,'通知公告','Bell','/notice',NULL,4,1,'M','true','notice'),(7,'文件笔记','Folder','/file',NULL,10,1,'M','true','file'),(8,'邮件中心','Message','/mail',NULL,6,1,'M','true','mail'),(9,'讨论区','ChatDotRound','/discuss',NULL,8,1,'M','true','discuss'),(10,'通讯录','Phone','/address',NULL,9,1,'M','true','address'),(11,'用户管理','User','/system/user',44,1,3,'C','true','system:user'),(12,'部门管理','OfficeBuilding','/system/dept',2,2,2,'C','true','system:dept'),(13,'角色权限','Lock','/system/role',2,3,2,'C','true','system:role'),(14,'菜单管理','Menu','/system/menu',2,4,2,'C','true','system:menu'),(15,'考勤打卡','Clock','/attendance/index',3,1,2,'C','true','attend'),(16,'日程管理','Calendar','/attendance/schedule',3,2,2,'C','true','schedule'),(17,'工作计划','Document','/attendance/plan',3,3,2,'C','true','plan'),(18,'流程中心','Tickets','/process/index',4,2,2,'C','true','process:list'),(19,'新建流程','Plus','/process/new',4,2,2,'C','true','process:new'),(20,'发布任务','EditPen','/task/index',5,1,2,'C','true','task:publish'),(21,'接收任务','Files','/task/received',5,2,2,'C','true','task:received'),(22,'文件管理','Folder','/file/index',7,1,2,'C','true','file'),(23,'笔记','Notebook','/note/index',7,2,2,'C','true','note'),(24,'收件箱','Reading','/mail/index',8,1,2,'C','true','mail:inbox'),(25,'发件箱','Promotion','/mail/sent',8,2,2,'C','true','mail:sent'),(26,'邮件概览','DataAnalysis','/mail/overview',8,3,2,'C','true','mail:overview'),(27,'邮箱账号','Setting','/mail/accounts',8,4,2,'C','true','mail:accounts'),(29,'帖子列表','ChatLineRound','/discuss/index',9,1,2,'C','true','discuss:list'),(30,'发新帖','EditPen','/discuss/new',9,2,2,'C','true','discuss:new'),(31,'联系人','UserFilled','/address/index',10,1,2,'C','true','address:list'),(32,'分享记录','Share','/address/shared',10,2,2,'C','true','address:shared'),(33,'我发起的','DocumentAdd','/process/myStarted',4,3,2,'C','true','process:myStarted'),(34,'我待办的','Tickets','/process/myTodo',4,4,2,'C','true','process:myTodo'),(35,'注册审批','Postcard','/system/registration',44,2,3,'C','true','system:registration'),(36,'员工信息','Document','/system/employee',44,3,3,'C','true','system:employee'),(37,'AI智能助手','MagicStick','/ai/assistant',NULL,13,1,'C','true','ai:chat'),(38,'平台工作台','Monitor','/system/home',NULL,0,1,'C','true','system:home'),(39,'考勤设置','Timer','/system/attendance-setting',2,7,2,'C','true','system:attendance:setting'),(40,'系统设置','Tools','/system/setting',2,8,2,'C','true','system:setting'),(41,'审计日志','Document','/system/audit',2,9,2,'C','true','system:audit'),(42,'AI配置','MagicStick','/system/ai-setting',2,10,2,'C','true','system:ai'),(43,'权限测试管理','Key','/system/permission-test',2,11,2,'C','true','system:permission:test'),(44,'人员管理','UserFilled','/system/personnel',2,12,2,'M','true','system:personnel'),(45,'办公用品类别','Goods','system/office-supplies',2,8,2,'MENU','true','office:supply:read'),(46,'会议室信息','OfficeBuilding','system/meeting-rooms',2,11,2,'MENU','true','meeting:room:read'),(47,'打卡记录','Document','attendance/records',3,4,2,'C','true','attendance:record:read'),(48,'打卡统计','DataAnalysis','attendance/statistics',3,5,2,'C','true','attendance:statistics:read'),(50,'薪资管理','Money','/salary',NULL,14,1,'M','true','salary'),(51,'工资条管理','DocumentChecked','/salary/payslip',50,1,2,'C','true','salary:payslip:read'),(52,'跨部门协作','Connection','/system/dept-collaboration',2,98,2,'C','true','system:collab'),(53,'即时通讯','ChatDotRound','/im/index',NULL,7,1,'M','1','im');
/*!40000 ALTER TABLE `aoa_sys_menu` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `aoa_role_`
--

DROP TABLE IF EXISTS `aoa_role_`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `aoa_role_` (
  `role_id` bigint(20) NOT NULL AUTO_INCREMENT,
  `role_name` varchar(100) NOT NULL,
  `role_code` varchar(80) DEFAULT NULL,
  `role_type` varchar(20) NOT NULL DEFAULT 'FUNCTIONAL' COMMENT 'CORE/FUNCTIONAL/LEGACY',
  `role_value` int(11) DEFAULT NULL,
  `create_time` datetime DEFAULT NULL,
  `role_describe` varchar(255) DEFAULT NULL,
  `data_scope` varchar(20) NOT NULL DEFAULT 'SELF' COMMENT 'SELF/DEPT/DEPT_TREE/ALL',
  `menu_ids` json DEFAULT NULL,
  PRIMARY KEY (`role_id`),
  UNIQUE KEY `uk_role_code` (`role_code`)
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色（menu_ids JSON 替代独立权限表）';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `aoa_role_`
--

LOCK TABLES `aoa_role_` WRITE;
/*!40000 ALTER TABLE `aoa_role_` DISABLE KEYS */;
INSERT INTO `aoa_role_` VALUES (1,'系统管理员','SYS_ADMIN','CORE',1,'2026-09-01 02:00:46','平台治理：用户/角色/菜单/部门/参数/审计/AI与考勤配置，不参与业务流程','ALL','[38, 2, 11, 12, 13, 14, 35, 36, 39, 40, 41, 42, 43, 44, 46, 52, 53]'),(2,'部门经理','DEPT_MANAGER','CORE',2,'2026-09-01 02:00:46','本部门业务管理与一级审批','DEPT_TREE','[1, 3, 15, 16, 17, 4, 18, 19, 33, 34, 5, 20, 21, 6, 7, 22, 23, 8, 24, 25, 26, 27, 9, 29, 30, 10, 31, 32, 37, 46, 48, 53]'),(3,'普通员工','EMPLOYEE','CORE',3,'2026-09-01 02:00:46','个人日常办公','SELF','[1, 3, 15, 16, 17, 4, 18, 19, 33, 34, 5, 20, 21, 6, 7, 22, 23, 8, 24, 25, 26, 27, 9, 29, 30, 10, 31, 32, 37, 46, 53]'),(4,'人事专员','HR_SPECIALIST','FUNCTIONAL',4,'2026-09-09 22:10:04','员工档案、注册审核、人事类流程审批','ALL','[1, 3, 15, 16, 17, 4, 18, 19, 33, 34, 5, 20, 21, 6, 7, 22, 23, 8, 24, 25, 26, 27, 9, 29, 30, 10, 31, 32, 37, 2, 35, 36, 44, 46, 47, 48, 53]'),(5,'实习生（兼容）','INTERN','LEGACY',5,'2026-09-10 16:02:19','历史兼容角色；实际用工身份由 employment_type=INTERN 表示','SELF','[1, 3, 15, 16, 17, 4, 18, 33, 5, 21, 6, 7, 22, 23, 8, 24, 9, 29, 10, 31, 37, 53]'),(6,'财务专员','FINANCE','FUNCTIONAL',6,'2026-09-10 16:02:19','费用与报销流程复核','ALL','[1, 4, 18, 33, 34, 37, 46, 50, 51, 53]'),(7,'公司领导','COMPANY_LEADER','CORE',7,'2026-09-10 19:52:41','公司级业务审批与经营决策，流程终审','ALL','[1, 3, 15, 16, 17, 4, 18, 19, 33, 34, 5, 20, 21, 6, 7, 22, 23, 8, 24, 25, 26, 27, 9, 29, 30, 10, 31, 32, 37, 46, 48, 52, 53]'),(8,'行政专员','ADMIN_SPECIALIST','FUNCTIONAL',8,'2026-09-12 22:16:15','办公用品、会议室等行政类流程复核','ALL','[1, 4, 18, 33, 34, 37, 45, 46, 53]');
/*!40000 ALTER TABLE `aoa_role_` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `aoa_role_permission`
--

DROP TABLE IF EXISTS `aoa_role_permission`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `aoa_role_permission` (
  `role_id` bigint(20) NOT NULL,
  `permission_id` bigint(20) NOT NULL,
  PRIMARY KEY (`role_id`,`permission_id`),
  KEY `idx_role_permission_permission` (`permission_id`),
  CONSTRAINT `fk_role_permission_permission` FOREIGN KEY (`permission_id`) REFERENCES `aoa_permission` (`permission_id`) ON DELETE CASCADE ON UPDATE CASCADE,
  CONSTRAINT `fk_role_permission_role` FOREIGN KEY (`role_id`) REFERENCES `aoa_role_` (`role_id`) ON DELETE CASCADE ON UPDATE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='角色操作权限';
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `aoa_role_permission`
--

LOCK TABLES `aoa_role_permission` WRITE;
/*!40000 ALTER TABLE `aoa_role_permission` DISABLE KEYS */;
INSERT INTO `aoa_role_permission` VALUES (1,1),(4,1),(6,1),(1,2),(1,3),(1,4),(1,5),(4,5),(4,6),(1,7),(4,7),(1,8),(2,8),(3,8),(4,8),(5,8),(6,8),(7,8),(8,8),(2,9),(4,9),(6,9),(7,9),(8,9),(2,10),(4,10),(6,10),(7,10),(8,10),(2,11),(3,11),(4,11),(7,11),(2,12),(3,12),(4,12),(5,12),(7,12),(8,12),(2,13),(4,13),(7,13),(2,14),(3,14),(4,14),(7,14),(8,14),(2,15),(3,15),(4,15),(5,15),(6,15),(7,15),(8,15),(2,16),(3,16),(4,16),(5,16),(6,16),(7,16),(8,16),(2,17),(3,17),(4,17),(6,17),(7,17),(8,17),(2,18),(4,18),(7,18),(1,19),(1,20),(1,21),(1,22),(1,23),(2,24),(3,24),(4,24),(5,24),(6,24),(7,24),(8,24),(1,31),(1,32),(4,32),(8,33),(8,34),(8,35),(8,36),(8,37),(8,38),(8,39),(8,40),(1,41),(2,41),(3,41),(4,41),(6,41),(7,41),(8,41),(8,42),(8,43),(8,44),(8,45),(4,46),(4,47),(4,48),(4,49),(4,50),(4,51),(2,52),(4,52),(7,52),(2,53),(4,53),(7,53),(2,54),(4,54),(7,54),(6,55),(6,56),(6,57),(1,58),(7,58),(1,60),(2,60),(3,60),(4,60),(5,60),(6,60),(7,60),(8,60);
/*!40000 ALTER TABLE `aoa_role_permission` ENABLE KEYS */;
UNLOCK TABLES;
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-10-05  0:28:26
