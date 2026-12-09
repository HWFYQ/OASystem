-- 按企业 SDLC 惯例补齐各阶段标准任务（2026-11-02）
-- 每阶段 3 条：调研/方案/评审，内容对应该阶段门禁检查项；
-- 状态按阶段真实进度定：阶段 PASSED -> 全部 DONE；阶段已开工 -> 首条 DONE 其余进行中/未开始；阶段未开工 -> 全部 NOT_STARTED。
-- 可重复执行：按 project_id + task_name 判重。
USE oasys;

-- ==================== 项目1 协同办公平台 V3.0 ====================
-- 需求分析(stage 4, 状态受阻未开工 0%) -> 全部未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,4,'TASK','业务需求调研与需求清单梳理','HIGH','NOT_STARTED',0,0,'MANUAL',66,16.0,'2026-06-22','2026-07-11',10,'走访各处室梳理现有流程痛点，输出需求清单并排定优先级',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='业务需求调研与需求清单梳理');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,4,'TASK','编写需求规格说明书（SRS）','HIGH','NOT_STARTED',0,0,'MANUAL',66,24.0,'2026-07-14','2026-08-01',11,'功能与非功能需求逐条成文，作为后续设计与验收的依据',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='编写需求规格说明书（SRS）');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,4,'TASK','组织需求评审并冻结需求基线','MEDIUM','NOT_STARTED',0,0,'MANUAL',66,8.0,'2026-08-04','2026-08-12',12,'评审通过后需求基线冻结，后续变更走变更流程',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='组织需求评审并冻结需求基线');

-- 设计(stage 7, 受阻未开工 0%) -> 全部未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,7,'TASK','系统架构与概要设计','HIGH','NOT_STARTED',0,0,'MANUAL',66,24.0,'2026-08-13','2026-09-01',20,'确定微服务划分、技术选型与模块边界，输出概要设计文档',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='系统架构与概要设计');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,7,'TASK','数据库与接口详细设计','HIGH','NOT_STARTED',0,0,'MANUAL',66,24.0,'2026-09-02','2026-09-21',21,'表结构、索引与接口契约成文，接口先行便于前后端并行',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='数据库与接口详细设计');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,7,'TASK','组织设计评审并确认设计基线','MEDIUM','NOT_STARTED',0,0,'MANUAL',66,8.0,'2026-09-22','2026-10-03',22,'阻塞项闭环后评审通过，设计基线确认方可进入编码',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='组织设计评审并确认设计基线');

-- 测试(stage 13, 受阻但进度 100%) -> 首条已完成，其余进行中
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 1,13,'TASK','编写测试计划与测试用例','HIGH','DONE',100.00,100.00,'MANUAL',74,16.0,'2026-11-25','2026-12-14','2026-12-12',30,'覆盖功能、边界与异常流，用例与需求条目双向可追溯',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='编写测试计划与测试用例');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,13,'TASK','执行功能测试并跟踪缺陷闭环','HIGH','IN_PROGRESS',50.00,50.00,'MANUAL',74,24.0,'2026-12-15','2027-01-03',31,'按用例执行并登记缺陷，阻塞级缺陷全部闭环才可回归',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='执行功能测试并跟踪缺陷闭环');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,13,'TASK','回归测试并输出测试报告','MEDIUM','IN_PROGRESS',50.00,50.00,'MANUAL',74,16.0,'2027-01-04','2027-01-15',32,'修复后全量回归，测试报告作为准出门禁的依据',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='回归测试并输出测试报告');

-- 部署与运维(stage 16, 受阻进度 17%) -> 方案类已完成，其余未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 1,16,'TASK','编写部署方案并准备生产环境','HIGH','DONE',100.00,100.00,'MANUAL',75,16.0,'2027-01-18','2027-02-05','2027-02-03',40,'环境清单、发布步骤与回滚预案成文，生产环境就绪',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='编写部署方案并准备生产环境');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,16,'TASK','执行版本上线发布与上线验证','HIGH','NOT_STARTED',0,0,'MANUAL',75,8.0,'2027-02-08','2027-02-26',41,'按发布单执行上线并做冒烟验证，回滚窗口内确认稳定',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='执行版本上线发布与上线验证');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 1,16,'TASK','接入监控告警并完成运维交接','MEDIUM','NOT_STARTED',0,0,'MANUAL',75,8.0,'2027-03-01','2027-03-08',42,'关键指标接入监控，告警认领与处置流程交接运维值班',66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=1 AND t.task_name='接入监控告警并完成运维交接');

-- ==================== 项目2 移动办公 APP 研发 ====================
-- 需求分析(stage 5, PASSED 100%) -> 全部已完成
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 2,5,'TASK','业务需求调研与需求清单梳理','HIGH','DONE',100.00,100.00,'MANUAL',68,16.0,'2026-09-22','2026-10-11','2026-10-10',10,'覆盖移动办公各使用场景，输出需求清单并排定优先级',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='业务需求调研与需求清单梳理');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 2,5,'TASK','编写需求规格说明书（SRS）','HIGH','DONE',100.00,100.00,'MANUAL',68,24.0,'2026-10-12','2026-10-31','2026-10-29',11,'功能与非功能需求逐条成文，作为后续设计与验收的依据',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='编写需求规格说明书（SRS）');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 2,5,'TASK','组织需求评审并冻结需求基线','MEDIUM','DONE',100.00,100.00,'MANUAL',68,8.0,'2026-11-02','2026-11-12','2026-11-11',12,'评审通过后需求基线冻结，后续变更走变更流程',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='组织需求评审并冻结需求基线');

-- 设计(stage 8, 受阻未开工 0%) -> 全部未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,8,'TASK','系统架构与概要设计','HIGH','NOT_STARTED',0,0,'MANUAL',68,24.0,'2026-11-13','2026-12-02',20,'确定客户端架构与端到端模块边界，输出概要设计文档',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='系统架构与概要设计');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,8,'TASK','数据库与接口详细设计','HIGH','NOT_STARTED',0,0,'MANUAL',68,24.0,'2026-12-03','2026-12-22',21,'服务端接口契约与数据结构成文，覆盖离线与弱网场景',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='数据库与接口详细设计');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,8,'TASK','组织设计评审并确认设计基线','MEDIUM','NOT_STARTED',0,0,'MANUAL',68,8.0,'2026-12-23','2027-01-03',22,'阻塞项闭环后评审通过，设计基线确认方可进入编码',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='组织设计评审并确认设计基线');

-- 测试(stage 14, 受阻进度 67%) -> 首条已完成，其余进行中
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 2,14,'TASK','编写测试计划与测试用例','HIGH','DONE',100.00,100.00,'MANUAL',76,16.0,'2027-02-25','2027-03-16','2027-03-14',30,'覆盖功能、兼容性与弱网场景，用例与需求条目双向可追溯',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='编写测试计划与测试用例');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,14,'TASK','执行功能测试并跟踪缺陷闭环','HIGH','IN_PROGRESS',50.00,50.00,'MANUAL',76,24.0,'2027-03-17','2027-04-05',31,'按用例执行并登记缺陷，阻塞级缺陷全部闭环才可回归',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='执行功能测试并跟踪缺陷闭环');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,14,'TASK','回归测试并输出测试报告','MEDIUM','IN_PROGRESS',50.00,50.00,'MANUAL',76,16.0,'2027-04-06','2027-04-17',32,'修复后全量回归，测试报告作为准出门禁的依据',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='回归测试并输出测试报告');

-- 部署与运维(stage 17, 受阻进度 17%) -> 方案类已完成，其余未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 2,17,'TASK','编写部署方案并准备生产环境','HIGH','DONE',100.00,100.00,'MANUAL',77,16.0,'2027-04-19','2027-05-07','2027-05-06',40,'渠道包发布配置、灰度方案与回滚预案成文',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='编写部署方案并准备生产环境');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,17,'TASK','执行版本上线发布与上线验证','HIGH','NOT_STARTED',0,0,'MANUAL',77,8.0,'2027-05-10','2027-05-28',41,'灰度放量至全量，上线后做核心链路验证',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='执行版本上线发布与上线验证');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 2,17,'TASK','接入监控告警并完成运维交接','MEDIUM','NOT_STARTED',0,0,'MANUAL',77,8.0,'2027-05-31','2027-06-08',42,'崩溃率、性能指标接入监控，告警处置流程交接值班',68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=2 AND t.task_name='接入监控告警并完成运维交接');

-- ==================== 项目3 AI 能力中台建设 ====================
-- 需求分析(stage 6, PASSED 100%) -> 全部已完成
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 3,6,'TASK','业务需求调研与需求清单梳理','HIGH','DONE',100.00,100.00,'MANUAL',67,16.0,'2026-07-01','2026-07-10','2026-07-09',10,'梳理检索、问答、知识库等 AI 能力接入场景与优先级',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='业务需求调研与需求清单梳理');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 3,6,'TASK','编写需求规格说明书（SRS）','HIGH','DONE',100.00,100.00,'MANUAL',67,24.0,'2026-07-13','2026-07-22','2026-07-21',11,'能力指标（召回率、响应时延等）量化成文，作为验收依据',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='编写需求规格说明书（SRS）');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 3,6,'TASK','组织需求评审并冻结需求基线','MEDIUM','DONE',100.00,100.00,'MANUAL',67,8.0,'2026-07-23','2026-07-30','2026-07-29',12,'评审通过后需求基线冻结，后续变更走变更流程',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='组织需求评审并冻结需求基线');

-- 设计(stage 9, 受阻未开工 0%) -> 全部未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,9,'TASK','系统架构与概要设计','HIGH','NOT_STARTED',0,0,'MANUAL',67,24.0,'2026-07-31','2026-08-10',20,'确定模型服务、向量库与业务网关的整体架构',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='系统架构与概要设计');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,9,'TASK','数据库与接口详细设计','HIGH','NOT_STARTED',0,0,'MANUAL',67,24.0,'2026-08-11','2026-08-20',21,'知识库schema、向量索引结构与开放接口契约成文',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='数据库与接口详细设计');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,9,'TASK','组织设计评审并确认设计基线','MEDIUM','NOT_STARTED',0,0,'MANUAL',67,8.0,'2026-08-21','2026-08-30',22,'阻塞项闭环后评审通过，设计基线确认方可进入编码',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='组织设计评审并确认设计基线');

-- 测试(stage 15, 受阻进度 35%) -> 用例类已完成，其余未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,actual_end,sort_no,description,create_by)
SELECT 3,15,'TASK','编写测试计划与测试用例','HIGH','DONE',100.00,100.00,'MANUAL',78,16.0,'2026-09-30','2026-10-09','2026-10-08',30,'覆盖检索精度、问答质量与并发时延，用例可追溯',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='编写测试计划与测试用例');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,15,'TASK','执行功能测试并跟踪缺陷闭环','HIGH','NOT_STARTED',0,0,'MANUAL',78,24.0,'2026-10-12','2026-10-20',31,'按用例执行评测并登记缺陷，阻塞级缺陷全部闭环',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='执行功能测试并跟踪缺陷闭环');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,15,'TASK','回归测试并输出测试报告','MEDIUM','NOT_STARTED',0,0,'MANUAL',78,16.0,'2026-10-21','2026-10-30',32,'效果指标全量回归，测试报告作为准出门禁的依据',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='回归测试并输出测试报告');

-- 部署与运维(stage 18, 未开工 0%) -> 全部未开始
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,18,'TASK','编写部署方案并准备生产环境','HIGH','NOT_STARTED',0,0,'MANUAL',79,16.0,'2026-10-31','2026-11-10',40,'GPU 资源与模型服务部署方案成文，生产环境就绪',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='编写部署方案并准备生产环境');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,18,'TASK','执行版本上线发布与上线验证','HIGH','NOT_STARTED',0,0,'MANUAL',79,8.0,'2026-11-11','2026-11-20',41,'按发布单上线并验证核心链路，回滚窗口内确认稳定',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='执行版本上线发布与上线验证');
INSERT INTO rdm_project_task (project_id,stage_id,task_type,task_name,priority,status,progress,manual_progress,progress_source,owner_id,estimated_hours,plan_start,plan_end,sort_no,description,create_by)
SELECT 3,18,'TASK','接入监控告警并完成运维交接','MEDIUM','NOT_STARTED',0,0,'MANUAL',79,8.0,'2026-11-23','2026-11-29',42,'时延与调用量接入监控，告警处置流程交接值班',67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id=3 AND t.task_name='接入监控告警并完成运维交接');
