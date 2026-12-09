-- =====================================================================
-- 空表补数据：软件研发场景（2026-10-21）
--
-- 补 21 张：研发 6 + 项目通用 4 + 商务合同起草 1 + OA 10
-- 不补 7 张纯工程表：rdm_budget / rdm_cost_ledger / rdm_cost_subject
--                   rdm_change / rdm_progress / rdm_settlement / rdm_purchase
--   （这 7 张服务于目标成本、成本台账、签证变更、计量结算，与研发定位冲突，
--     页面与菜单已下线，保持空表）
--
-- 全部显式指定主键（子表要引用父表 ID），用业务编码做 NOT EXISTS 判定，幂等。
-- =====================================================================
USE oasys;

-- ---------- 1) 需求基线（2 条，挂 Sprint 12 / Sprint 5） ----------
INSERT INTO rdm_requirement_baseline (baseline_id, baseline_code, project_id, iteration_id, name, remark, req_count, create_by, create_time)
SELECT 1,'BL2026-R1-001',1,5,'协同办公平台 V3.0 需求基线 R1','Sprint 12 交付范围冻结，共 6 条需求',6,1,'2026-07-31 18:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline WHERE baseline_code='BL2026-R1-001');
INSERT INTO rdm_requirement_baseline (baseline_id, baseline_code, project_id, iteration_id, name, remark, req_count, create_by, create_time)
SELECT 2,'BL2026-R1-002',2,7,'移动办公 APP 需求基线 R1','Sprint 5 交付范围冻结，共 3 条需求',3,1,'2026-08-15 18:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline WHERE baseline_code='BL2026-R1-002');

-- ---------- 2) 基线明细（9 条：基线1 需求13-18，基线2 需求19-21） ----------
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 1,1,13,'REQ-2026-0013','统一待办中心','FEATURE','HIGH','DONE',9,'2026-08-31','待办聚合接口响应 ≤1s，支持四类来源'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=1);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 2,1,14,'REQ-2026-0014','流程引擎性能优化','FEATURE','HIGH','DONE',18,'2026-08-31','审批提交 P95 ≤800ms'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=2);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 3,1,15,'REQ-2026-0015','文档在线预览','FEATURE','MEDIUM','DONE',54,'2026-08-31','支持 Office/PDF 在线预览'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=3);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 4,1,16,'REQ-2026-0016','消息推送通道整合','FEATURE','MEDIUM','DONE',60,'2026-08-31','站内信/邮件/App 三通道可达'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=4);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 5,1,17,'REQ-2026-0017','数据看板自定义','FEATURE','MEDIUM','DONE',63,'2026-08-31','支持拖拽布局与图表配置'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=5);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 6,1,18,'REQ-2026-0018','单点登录对接','FEATURE','LOW','DONE',68,'2026-08-31','对接企业 LDAP/OAuth2'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=6);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 7,2,19,'REQ-2026-0019','扫码登录','FEATURE','HIGH','DONE',82,'2026-09-15','扫码到登录完成 ≤3s'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=7);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 8,2,20,'REQ-2026-0020','离线表单缓存','FEATURE','MEDIUM','DONE',83,'2026-09-15','断网可填，联网自动提交'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=8);
INSERT INTO rdm_requirement_baseline_item (item_id, baseline_id, requirement_id, req_code, title, req_type, priority, status, owner_id, plan_finish, criteria)
SELECT 9,2,21,'REQ-2026-0021','消息推送触达','FEATURE','MEDIUM','DONE',52,'2026-09-15','推送到达率 ≥95%'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_baseline_item WHERE item_id=9);

-- ---------- 3) 需求变更（3 条） ----------
INSERT INTO rdm_requirement_change (change_id, change_code, requirement_id, project_id, change_type, reason, impact_scope, impact_schedule, old_content, new_content, status, process_id, apply_by, approved_by, approve_time, create_time, update_time)
SELECT 1,'CHG2026-0001',13,1,'SCOPE','客户希望把邮件待办也纳入统一待办中心','需求 13 待办来源范围扩大','延期 3 个工作日','待办来源：OA 流程、任务协作、日程提醒','待办来源：OA 流程、任务协作、日程提醒、邮件','APPROVED',NULL,9,10,'2026-08-12 10:30:00','2026-08-10 09:20:00','2026-08-12 10:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_change WHERE change_code='CHG2026-0001');
INSERT INTO rdm_requirement_change (change_id, change_code, requirement_id, project_id, change_type, reason, impact_scope, impact_schedule, old_content, new_content, status, process_id, apply_by, approved_by, approve_time, create_time, update_time)
SELECT 2,'CHG2026-0002',14,1,'SCHEDULE','压测发现审批高峰响应超时，需提前交付','需求 14 排期提前','由 9 月提前至 8 月','计划完成：2026-09-15','计划完成：2026-08-28','APPROVED',NULL,18,10,'2026-08-14 16:10:00','2026-08-13 14:05:00','2026-08-14 16:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_change WHERE change_code='CHG2026-0002');
INSERT INTO rdm_requirement_change (change_id, change_code, requirement_id, project_id, change_type, reason, impact_scope, impact_schedule, old_content, new_content, status, process_id, apply_by, approved_by, approve_time, create_time, update_time)
SELECT 3,'CHG2026-0003',22,3,'SCOPE','向量检索改用 Milvus 替代原 ES 方案','需求 22 技术方案替换','延期 5 个工作日','检索方案：Elasticsearch 全文检索','检索方案：Milvus 向量检索 + 重排序','APPROVED',NULL,52,10,'2026-09-18 11:00:00','2026-09-16 15:40:00','2026-09-18 11:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_change WHERE change_code='CHG2026-0003');

-- ---------- 4) 需求评论（6 条） ----------
INSERT INTO rdm_requirement_comment (comment_id, requirement_id, content, at_user_ids, create_by, create_time)
SELECT 1,13,'邮箱待办的同步频率建议做成可配置，不同客户 IT 环境差异较大。','[9]',10,'2026-08-05 09:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_comment WHERE comment_id=1);
INSERT INTO rdm_requirement_comment (comment_id, requirement_id, content, at_user_ids, create_by, create_time)
SELECT 2,13,'已确认按 5 分钟轮询，配置项放进系统参数表。','[10]',9,'2026-08-05 14:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_comment WHERE comment_id=2);
INSERT INTO rdm_requirement_comment (comment_id, requirement_id, content, at_user_ids, create_by, create_time)
SELECT 3,14,'流程实例表数据量到百万级后查询会变慢，建议加索引并做读写分离。','[18]',68,'2026-08-11 10:15:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_comment WHERE comment_id=3);
INSERT INTO rdm_requirement_comment (comment_id, requirement_id, content, at_user_ids, create_by, create_time)
SELECT 4,19,'二维码有效期暂定 120 秒，到期自动刷新。','[82]',83,'2026-09-02 11:40:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_comment WHERE comment_id=4);
INSERT INTO rdm_requirement_comment (comment_id, requirement_id, content, at_user_ids, create_by, create_time)
SELECT 5,22,'Milvus 集群资源申请已提交，等运维批复后再动工。','[52]',52,'2026-09-17 09:05:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_comment WHERE comment_id=5);
INSERT INTO rdm_requirement_comment (comment_id, requirement_id, content, at_user_ids, create_by, create_time)
SELECT 6,23,'智能问答的提示词模板单独存一份，方便后续按客户定制。','[61]',61,'2026-09-20 16:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_comment WHERE comment_id=6);

-- ---------- 5) 需求附件（4 条） ----------
INSERT INTO rdm_requirement_file (id, requirement_id, file_id, file_name, category, upload_by, create_time)
SELECT 1,13,1001,'统一待办中心-原型图 v1.2.png','DOC',9,'2026-08-01 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_file WHERE id=1);
INSERT INTO rdm_requirement_file (id, requirement_id, file_id, file_name, category, upload_by, create_time)
SELECT 2,14,1002,'流程引擎压测报告.pdf','DOC',18,'2026-08-12 15:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_file WHERE id=2);
INSERT INTO rdm_requirement_file (id, requirement_id, file_id, file_name, category, upload_by, create_time)
SELECT 3,22,1003,'知识库检索接口设计.md','DOC',52,'2026-09-16 14:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_file WHERE id=3);
INSERT INTO rdm_requirement_file (id, requirement_id, file_id, file_name, category, upload_by, create_time)
SELECT 4,23,1004,'智能问答提示词模板.xlsx','DOC',61,'2026-09-20 16:35:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_requirement_file WHERE id=4);

-- ---------- 6) 项目周报（3 条） ----------
INSERT INTO rdm_weekly_report (report_id, report_code, user_id, dept_id, week_start, week_end, workdays, total_hours, summary, next_plan, remark, items_json, status, process_id, create_by, create_time)
SELECT 1,'WR2026-W33-001',9,2,'2026-08-10','2026-08-14',5,40.0,'完成统一待办中心聚合接口，联调邮件通道；流程引擎性能优化进入压测阶段。','完成压测报告并上线索引优化；启动数据看板自定义开发。','客户对邮件待办的轮询频率有定制要求，已纳入需求变更。',NULL,'SUBMITTED',NULL,9,'2026-08-14 18:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_weekly_report WHERE report_code='WR2026-W33-001');
INSERT INTO rdm_weekly_report (report_id, report_code, user_id, dept_id, week_start, week_end, workdays, total_hours, summary, next_plan, remark, items_json, status, process_id, create_by, create_time)
SELECT 2,'WR2026-W34-002',82,2,'2026-08-17','2026-08-21',5,38.5,'扫码登录完成前后端联调；离线表单缓存模块进入自测。','提交测试版本；处理弱网环境下的表单冲突策略。','Android 端权限申请流程需补充适配。',NULL,'SUBMITTED',NULL,82,'2026-08-21 18:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_weekly_report WHERE report_code='WR2026-W34-002');
INSERT INTO rdm_weekly_report (report_id, report_code, user_id, dept_id, week_start, week_end, workdays, total_hours, summary, next_plan, remark, items_json, status, process_id, create_by, create_time)
SELECT 3,'WR2026-W38-003',52,2,'2026-09-14','2026-09-18',5,42.0,'知识库检索接口完成原型；智能问答接口完成模型选型对比。','切换 Milvus 方案；输出模型配额管理设计稿。','Milvus 集群资源尚未批复，可能影响进度。',NULL,'SUBMITTED',NULL,52,'2026-09-18 18:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_weekly_report WHERE report_code='WR2026-W38-003');

-- ---------- 7) 项目文档（6 条） ----------
INSERT INTO rdm_project_doc (doc_id, project_id, doc_name, file_id, category, remark, create_by, create_time)
SELECT 1,1,'协同办公平台 V3.0 技术架构设计说明书',2001,'DESIGN','含微服务拆分与数据库设计',1,'2026-06-20 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_doc WHERE doc_id=1);
INSERT INTO rdm_project_doc (doc_id, project_id, doc_name, file_id, category, remark, create_by, create_time)
SELECT 2,1,'统一待办中心接口文档 v1.0',2002,'API','对外 REST 接口说明',9,'2026-08-05 11:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_doc WHERE doc_id=2);
INSERT INTO rdm_project_doc (doc_id, project_id, doc_name, file_id, category, remark, create_by, create_time)
SELECT 3,1,'V3.0 系统集成测试报告',2003,'TEST','Sprint 12 测试结论',54,'2026-08-28 17:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_doc WHERE doc_id=3);
INSERT INTO rdm_project_doc (doc_id, project_id, doc_name, file_id, category, remark, create_by, create_time)
SELECT 4,2,'移动办公 APP 技术方案',2004,'DESIGN','含离线缓存与扫码登录设计',82,'2026-07-10 10:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_doc WHERE doc_id=4);
INSERT INTO rdm_project_doc (doc_id, project_id, doc_name, file_id, category, remark, create_by, create_time)
SELECT 5,3,'AI 能力中台技术选型报告',2005,'DESIGN','向量库与大模型选型对比',52,'2026-08-25 14:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_doc WHERE doc_id=5);
INSERT INTO rdm_project_doc (doc_id, project_id, doc_name, file_id, category, remark, create_by, create_time)
SELECT 6,3,'知识库检索接口说明',2006,'API','RAG 检索链路接口',61,'2026-09-16 15:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_doc WHERE doc_id=6);

-- ---------- 8) 项目问题/风险（4 条） ----------
INSERT INTO rdm_project_issue (issue_id, project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by, create_time)
SELECT 1,1,'RISK','邮件服务器供应商接口不稳定，影响待办同步','HIGH','OPEN',9,'2026-09-10',NULL,'客户邮件系统为自建 Exchange，接口偶发超时，需增加重试与降级策略。',9,'2026-08-06 09:40:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_issue WHERE issue_id=1);
INSERT INTO rdm_project_issue (issue_id, project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by, create_time)
SELECT 2,1,'ISSUE','流程引擎压测 P95 未达标','HIGH','CLOSED',18,'2026-08-28','2026-08-26','通过增加复合索引与流程实例归档解决，P95 由 1.8s 降至 620ms。',18,'2026-08-13 14:20:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_issue WHERE issue_id=2);
INSERT INTO rdm_project_issue (issue_id, project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by, create_time)
SELECT 3,2,'RISK','Android 端扫码权限适配机型差异','MEDIUM','OPEN',82,'2026-09-20',NULL,'部分机型相机权限弹窗被系统拦截，需做权限引导页。',82,'2026-08-19 10:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_issue WHERE issue_id=3);
INSERT INTO rdm_project_issue (issue_id, project_id, issue_type, title, level, status, owner_id, plan_resolve_date, resolved_date, description, create_by, create_time)
SELECT 4,3,'RISK','Milvus 集群资源未批复','HIGH','OPEN',52,'2026-09-30',NULL,'向量检索方案依赖 GPU 资源，运维尚未批复，可能影响 Sprint 进度。',52,'2026-09-17 09:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_issue WHERE issue_id=4);

-- ---------- 9) 项目日志（6 条） ----------
INSERT INTO rdm_project_log (log_id, project_id, action, detail, create_by, create_time)
SELECT 1,1,'CREATE','创建项目：协同办公平台 V3.0 研发',1,'2026-06-18 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_log WHERE log_id=1);
INSERT INTO rdm_project_log (log_id, project_id, action, detail, create_by, create_time)
SELECT 2,1,'ITERATION','Sprint 12 完成验收，共交付 6 条需求',1,'2026-08-31 18:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_log WHERE log_id=2);
INSERT INTO rdm_project_log (log_id, project_id, action, detail, create_by, create_time)
SELECT 3,2,'CREATE','创建项目：移动办公 APP 研发',1,'2026-07-08 09:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_log WHERE log_id=3);
INSERT INTO rdm_project_log (log_id, project_id, action, detail, create_by, create_time)
SELECT 4,2,'ITERATION','Sprint 5 启动，进入双端内测准备',82,'2026-08-17 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_log WHERE log_id=4);
INSERT INTO rdm_project_log (log_id, project_id, action, detail, create_by, create_time)
SELECT 5,3,'CREATE','创建项目：AI 能力中台建设',1,'2026-08-20 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_log WHERE log_id=5);
INSERT INTO rdm_project_log (log_id, project_id, action, detail, create_by, create_time)
SELECT 6,3,'CHANGE','需求 22 检索方案变更为 Milvus 向量检索',52,'2026-09-18 11:10:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_log WHERE log_id=6);

-- ---------- 10) 项目验收（2 条阶段验收） ----------
INSERT INTO rdm_project_acceptance (accept_id, project_id, name, category, accept_date, result, participants, remark, create_by, create_time)
SELECT 1,1,'Sprint 12 阶段验收','STAGE','2026-08-31','PASS','恒信数字科技-周敏；研发部-陈逸；产品组-高原','6 条需求全部通过验收，遗留 2 个优化项转入下个迭代。',1,'2026-08-31 17:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_acceptance WHERE accept_id=1);
INSERT INTO rdm_project_acceptance (accept_id, project_id, name, category, accept_date, result, participants, remark, create_by, create_time)
SELECT 2,2,'Sprint 5 阶段验收','STAGE',NULL,'PENDING','云启信息技术-李工；研发部-邓浩然；产品组-樊宇','计划 2026-09-15 验收，扫码登录与离线缓存为主要验收项。',82,'2026-09-10 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_acceptance WHERE accept_id=2);

-- ---------- 11) 合同起草（3 条，对应 3 份软件开发合同） ----------
INSERT INTO rdm_contract_doc (contract_id, contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role, partner_id, partner_name, partner_type, credit_code, contact_person, contact_phone, address, amount, currency, sign_date, start_date, end_date, owner_id, remark, source, tpl_id, content, status, progress, create_by, create_time, update_time)
SELECT 1,'HT2026-R-001','协同办公平台 V3.0 开发合同','SOFTWARE','OUTSOURCE','客户合同','本公司','PARTY_B',1,'恒信数字科技有限公司','CUSTOMER','91310000MA1K30001X','周敏','13800000001','上海市浦东新区张江路 100 号',2850000.00,'CNY','2026-06-25','2026-07-01','2027-06-30',80,'含一年质保，分三期付款','TEMPLATE',2,NULL,'PERFORMING',65.00,1,'2026-06-25 10:00:00','2026-06-25 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code='HT2026-R-001');
INSERT INTO rdm_contract_doc (contract_id, contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role, partner_id, partner_name, partner_type, credit_code, contact_person, contact_phone, address, amount, currency, sign_date, start_date, end_date, owner_id, remark, source, tpl_id, content, status, progress, create_by, create_time, update_time)
SELECT 2,'HT2026-R-002','移动办公 APP 开发合同','SOFTWARE','OUTSOURCE','客户合同','本公司','PARTY_B',2,'云启信息技术有限公司','CUSTOMER','91310000MA1K30002X','李工','13800000002','杭州市滨江区江南大道 200 号',1680000.00,'CNY','2026-07-15','2026-07-20','2027-07-19',80,'含一年质保，分三期付款','TEMPLATE',2,NULL,'DONE',100.00,1,'2026-07-15 09:30:00','2026-07-15 09:30:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code='HT2026-R-002');
INSERT INTO rdm_contract_doc (contract_id, contract_code, contract_name, contract_type, contract_nature, category, our_party, our_role, partner_id, partner_name, partner_type, credit_code, contact_person, contact_phone, address, amount, currency, sign_date, start_date, end_date, owner_id, remark, source, tpl_id, content, status, progress, create_by, create_time, update_time)
SELECT 3,'HT2026-R-003','AI 能力中台建设合同','SOFTWARE','OUTSOURCE','客户合同','本公司','PARTY_B',3,'智慧城市研究院','CUSTOMER','91310000MA1K30003X','王主任','13800000003','北京市海淀区学院路 30 号',2050000.00,'CNY','2026-08-28','2026-09-01','2027-08-31',80,'含一年质保，按里程碑付款','TEMPLATE',2,NULL,'EFFECT',100.00,1,'2026-08-28 15:00:00','2026-08-28 15:00:00'
WHERE NOT EXISTS (SELECT 1 FROM rdm_contract_doc WHERE contract_code='HT2026-R-003');

-- ---------- 12) AI 知识库文档（4 条） ----------
INSERT INTO aoa_ai_knowledge_doc (doc_id, title, category, content, status, indexed, chunk_count, char_count, remark, create_by, create_time, update_time)
SELECT 1,'研发部代码评审规范','TECH','对所有合并请求执行双人评审；评审重点包括接口兼容性、异常处理、日志规范与单元测试覆盖率。',1,1,2,1200,'2026 版',1,'2026-06-01 09:00:00','2026-06-01 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_doc WHERE doc_id=1);
INSERT INTO aoa_ai_knowledge_doc (doc_id, title, category, content, status, indexed, chunk_count, char_count, remark, create_by, create_time, update_time)
SELECT 2,'产品需求管理流程说明','TECH','需求来源分为客户合同、市场调研与内部提案；需求经评审后进入基线，变更需提交需求变更单并经产品负责人审批。',1,1,2,1450,'含需求变更流程',1,'2026-06-05 10:00:00','2026-06-05 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_doc WHERE doc_id=2);
INSERT INTO aoa_ai_knowledge_doc (doc_id, title, category, content, status, indexed, chunk_count, char_count, remark, create_by, create_time, update_time)
SELECT 3,'员工考勤与请假管理办法','HR','员工上下班需打卡；忘打卡可在三个工作日内提交补卡申请，经直属主管审批后生效；年假需提前三个工作日申请。',1,1,2,980,'人事部发布',1,'2026-06-10 14:00:00','2026-06-10 14:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_doc WHERE doc_id=3);
INSERT INTO aoa_ai_knowledge_doc (doc_id, title, category, content, status, indexed, chunk_count, char_count, remark, create_by, create_time, update_time)
SELECT 4,'缺陷分级与响应时效标准','TECH','缺陷按严重程度分为致命、严重、一般、轻微四级；致命缺陷需 2 小时内响应，严重缺陷 8 小时内响应。',1,1,2,760,'研发部执行标准',1,'2026-07-01 11:00:00','2026-07-01 11:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_doc WHERE doc_id=4);

-- ---------- 13) 知识库分块（8 条，每文档 2 块） ----------
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 1,1,1,'所有合并请求必须执行双人评审， reviewer 需覆盖接口兼容性与异常处理。',600,'2026-06-01 09:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=1);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 2,1,2,'代码需包含单元测试，核心模块覆盖率不低于 70%。',600,'2026-06-01 09:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=2);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 3,2,1,'需求来源包括客户合同、市场调研与内部提案三类。',720,'2026-06-05 10:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=3);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 4,2,2,'需求变更需提交变更单，由产品负责人审批后更新基线。',730,'2026-06-05 10:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=4);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 5,3,1,'员工上下班需打卡，忘打卡可提交补卡申请。',480,'2026-06-10 14:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=5);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 6,3,2,'补卡需在三个工作日内提交，经直属主管审批生效。',500,'2026-06-10 14:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=6);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 7,4,1,'缺陷分为致命、严重、一般、轻微四级。',380,'2026-07-01 11:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=7);
INSERT INTO aoa_ai_knowledge_chunk (chunk_id, doc_id, seq, content, char_count, create_time)
SELECT 8,4,2,'致命缺陷 2 小时内响应，严重缺陷 8 小时内响应。',380,'2026-07-01 11:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_ai_knowledge_chunk WHERE chunk_id=8);

-- ---------- 14) 考勤验证（4 条，挂真实考勤记录 1001-1004） ----------
INSERT INTO aoa_attendance_verify (verify_id, attends_id, user_id, attend_date, punch_type, punch_time, reason, distance_meters, accuracy, status, hr_user_id, hr_user_name, hr_time, hr_opinion, handled_at, create_time, update_time)
SELECT 1,1001,1,'2026-08-01','AM','2026-08-01 08:52:00','客户现场驻场，位置核验',3200,25,'APPROVED',9,'陈逸','2026-08-01 10:00:00','情况属实，予以通过','2026-08-01 10:00:00','2026-08-01 08:52:00','2026-08-01 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_verify WHERE verify_id=1);
INSERT INTO aoa_attendance_verify (verify_id, attends_id, user_id, attend_date, punch_type, punch_time, reason, distance_meters, accuracy, status, hr_user_id, hr_user_name, hr_time, hr_opinion, handled_at, create_time, update_time)
SELECT 2,1002,1,'2026-08-04','AM','2026-08-04 09:05:00','通勤地铁延误',1800,20,'APPROVED',9,'陈逸','2026-08-04 10:30:00','迟到 5 分钟，予以通过','2026-08-04 10:30:00','2026-08-04 09:05:00','2026-08-04 10:30:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_verify WHERE verify_id=2);
INSERT INTO aoa_attendance_verify (verify_id, attends_id, user_id, attend_date, punch_type, punch_time, reason, distance_meters, accuracy, status, hr_user_id, hr_user_name, hr_time, hr_opinion, handled_at, create_time, update_time)
SELECT 3,1003,1,'2026-08-05','PM','2026-08-05 18:40:00','加班至 18:40 打卡',500,15,'APPROVED',9,'陈逸','2026-08-06 09:00:00','加班属实','2026-08-06 09:00:00','2026-08-05 18:40:00','2026-08-06 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_verify WHERE verify_id=3);
INSERT INTO aoa_attendance_verify (verify_id, attends_id, user_id, attend_date, punch_type, punch_time, reason, distance_meters, accuracy, status, hr_user_id, hr_user_name, hr_time, hr_opinion, handled_at, create_time, update_time)
SELECT 4,1004,1,'2026-08-08','AM','2026-08-08 09:30:00','外出拜访客户',8600,40,'PENDING',NULL,NULL,NULL,NULL,NULL,'2026-08-08 09:30:00','2026-08-08 09:30:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_verify WHERE verify_id=4);

-- ---------- 15) 考勤补卡（2 条，挂真实流程实例 1001-1002） ----------
INSERT INTO aoa_attendance_patch (patch_id, process_id, user_id, attend_date, patch_type, original_am_time, original_pm_time, requested_am_time, requested_pm_time, rule_name, work_start_time, work_end_time, late_grace_minutes, early_leave_grace_minutes, reason_type, reason, witness_user_id, witness_name, evidence_file_ids, apply_status, applied_by, applied_time, create_time, update_time)
SELECT 1,1001,1,'2026-08-01','FORGET_AM',NULL,'2026-08-01 18:05:00','2026-08-01 08:50:00','2026-08-01 18:05:00','研发部弹性工作制','09:00','18:00',10,10,'OTHER','早上到公司忘记打卡',9,'陈逸',NULL,'APPROVED',1,'2026-08-02 09:00:00','2026-08-02 09:00:00','2026-08-02 11:20:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_patch WHERE patch_id=1);
INSERT INTO aoa_attendance_patch (patch_id, process_id, user_id, attend_date, patch_type, original_am_time, original_pm_time, requested_am_time, requested_pm_time, rule_name, work_start_time, work_end_time, late_grace_minutes, early_leave_grace_minutes, reason_type, reason, witness_user_id, witness_name, evidence_file_ids, apply_status, applied_by, applied_time, create_time, update_time)
SELECT 2,1002,1,'2026-08-04','FORGET_PM','2026-08-04 09:05:00',NULL,'2026-08-04 09:05:00','2026-08-04 18:10:00','研发部弹性工作制','09:00','18:00',10,10,'OTHER','下班匆忙忘记打卡',18,'陈好',NULL,'APPROVED',1,'2026-08-05 08:40:00','2026-08-05 08:40:00','2026-08-05 10:15:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_patch WHERE patch_id=2);

-- ---------- 16) 人脸考勤日志（6 条） ----------
INSERT INTO aoa_attendance_face_log (log_id, user_id, attend_date, punch_type, verified, similarity, threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip, create_time)
SELECT 1,1,'2026-08-01','AM',1,0.96,0.80,1,0.92,'LOCAL',180,'核验通过','/upload/face/20260801_01.jpg','192.168.1.101','2026-08-01 08:52:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_face_log WHERE log_id=1);
INSERT INTO aoa_attendance_face_log (log_id, user_id, attend_date, punch_type, verified, similarity, threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip, create_time)
SELECT 2,1,'2026-08-01','PM',1,0.95,0.80,1,0.90,'LOCAL',165,'核验通过','/upload/face/20260801_02.jpg','192.168.1.101','2026-08-01 18:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_face_log WHERE log_id=2);
INSERT INTO aoa_attendance_face_log (log_id, user_id, attend_date, punch_type, verified, similarity, threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip, create_time)
SELECT 3,1,'2026-08-04','AM',1,0.94,0.80,1,0.88,'LOCAL',210,'核验通过','/upload/face/20260804_01.jpg','192.168.1.101','2026-08-04 09:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_face_log WHERE log_id=3);
INSERT INTO aoa_attendance_face_log (log_id, user_id, attend_date, punch_type, verified, similarity, threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip, create_time)
SELECT 4,9,'2026-08-04','AM',1,0.93,0.80,1,0.86,'LOCAL',230,'核验通过','/upload/face/20260804_09.jpg','192.168.1.102','2026-08-04 08:48:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_face_log WHERE log_id=4);
INSERT INTO aoa_attendance_face_log (log_id, user_id, attend_date, punch_type, verified, similarity, threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip, create_time)
SELECT 5,18,'2026-08-05','AM',0,0.72,0.80,1,0.61,'LOCAL',260,'相似度未达阈值，请重新采集','/upload/face/20260805_18.jpg','192.168.1.103','2026-08-05 08:55:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_face_log WHERE log_id=5);
INSERT INTO aoa_attendance_face_log (log_id, user_id, attend_date, punch_type, verified, similarity, threshold, liveness, quality, provider, elapsed_ms, message, image_path, ip, create_time)
SELECT 6,18,'2026-08-05','AM',1,0.91,0.80,1,0.89,'LOCAL',195,'重采后核验通过','/upload/face/20260805_18b.jpg','192.168.1.103','2026-08-05 08:57:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_attendance_face_log WHERE log_id=6);

-- ---------- 17) 用户人脸（3 条） ----------
INSERT INTO aoa_user_face (id, user_id, face_image_path, face_feature, algorithm, provider, status, fail_count, last_fail_time, create_by, create_time, update_by, update_time)
SELECT 1,1,'/upload/face/enroll/u001.jpg',NULL,'FACENET','LOCAL',1,0,NULL,1,'2026-06-01 09:00:00',1,'2026-06-01 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_user_face WHERE id=1);
INSERT INTO aoa_user_face (id, user_id, face_image_path, face_feature, algorithm, provider, status, fail_count, last_fail_time, create_by, create_time, update_by, update_time)
SELECT 2,9,'/upload/face/enroll/u009.jpg',NULL,'FACENET','LOCAL',1,0,NULL,1,'2026-06-02 09:30:00',1,'2026-06-02 09:30:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_user_face WHERE id=2);
INSERT INTO aoa_user_face (id, user_id, face_image_path, face_feature, algorithm, provider, status, fail_count, last_fail_time, create_by, create_time, update_by, update_time)
SELECT 3,18,'/upload/face/enroll/u018.jpg',NULL,'FACENET','LOCAL',1,1,'2026-08-05 08:55:00',1,'2026-06-03 10:00:00',1,'2026-08-05 08:57:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_user_face WHERE id=3);

-- ---------- 18) 自动化规则日志（5 条，对应 5 条真实规则） ----------
INSERT INTO aoa_automation_rule_log (log_id, rule_id, target_key, target_desc, action_type, status, message, create_time)
SELECT 1,1,'PROCESS:1006','【报销】宋佳7月市场推广差旅费','URGE','SUCCESS','流程停留超 48 小时，已自动催办当前审批人','2026-08-03 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule_log WHERE log_id=1);
INSERT INTO aoa_automation_rule_log (log_id, rule_id, target_key, target_desc, action_type, status, message, create_time)
SELECT 2,2,'SUPPLY:A4纸','A4 复印纸库存 12 包，低于阈值 20 包','NOTIFY','SUCCESS','已通知行政部补货','2026-08-06 08:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule_log WHERE log_id=2);
INSERT INTO aoa_automation_rule_log (log_id, rule_id, target_key, target_desc, action_type, status, message, create_time)
SELECT 3,3,'MEETING:20260810-01','V3.0 需求评审会','NOTIFY','SUCCESS','会议前 15 分钟已提醒全部参会人','2026-08-10 09:45:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule_log WHERE log_id=3);
INSERT INTO aoa_automation_rule_log (log_id, rule_id, target_key, target_desc, action_type, status, message, create_time)
SELECT 4,4,'BUG:2','流程引擎压测 P95 未达标','NOTIFY','SUCCESS','缺陷超期未处理，已提醒责任人陈好','2026-08-14 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule_log WHERE log_id=4);
INSERT INTO aoa_automation_rule_log (log_id, rule_id, target_key, target_desc, action_type, status, message, create_time)
SELECT 5,5,'ITERATION:8','Sprint 2','NOTIFY','FAILED','目标推送通道不可用，提醒发送失败','2026-09-19 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_automation_rule_log WHERE log_id=5);

-- ---------- 19) 业务表单（4 条） ----------
INSERT INTO aoa_biz_form (biz_id, biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, process_id, form_data, version, remark, create_by, create_time, update_time)
SELECT 1,'RDM_PROJECT','BIZ2026-001','协同办公平台 V3.0 立项申请',2850000.00,'DONE',1,1,2,1001,NULL,1,'合同额 285 万，已签约',1,'2026-06-20 09:00:00','2026-06-20 09:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_form WHERE biz_code='BIZ2026-001');
INSERT INTO aoa_biz_form (biz_id, biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, process_id, form_data, version, remark, create_by, create_time, update_time)
SELECT 2,'RDM_PROJECT','BIZ2026-002','移动办公 APP 立项申请',1680000.00,'DONE',2,1,2,1002,NULL,1,'合同额 168 万，已签约',1,'2026-07-08 09:30:00','2026-07-08 09:30:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_form WHERE biz_code='BIZ2026-002');
INSERT INTO aoa_biz_form (biz_id, biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, process_id, form_data, version, remark, create_by, create_time, update_time)
SELECT 3,'RDM_PROJECT','BIZ2026-003','AI 能力中台立项申请',2050000.00,'RUNNING',3,1,2,1003,NULL,1,'合同额 205 万，研发进行中',1,'2026-08-20 10:00:00','2026-08-20 10:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_form WHERE biz_code='BIZ2026-003');
INSERT INTO aoa_biz_form (biz_id, biz_type, biz_code, title, amount, status, project_id, applicant_id, dept_id, process_id, form_data, version, remark, create_by, create_time, update_time)
SELECT 4,'EXPENSE','BIZ2026-004','7 月市场推广差旅费报销',3260.00,'RUNNING',NULL,60,4,1006,NULL,1,'市场部宋佳差旅报销',60,'2026-08-01 14:00:00','2026-08-01 14:00:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_form WHERE biz_code='BIZ2026-004');

-- ---------- 20) 业务流程关联（4 条） ----------
INSERT INTO aoa_biz_process_link (link_id, biz_type, biz_id, process_id, status, create_time)
SELECT 1,'RDM_PROJECT',1,1001,'DONE','2026-06-20 09:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_process_link WHERE link_id=1);
INSERT INTO aoa_biz_process_link (link_id, biz_type, biz_id, process_id, status, create_time)
SELECT 2,'RDM_PROJECT',2,1002,'DONE','2026-07-08 09:35:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_process_link WHERE link_id=2);
INSERT INTO aoa_biz_process_link (link_id, biz_type, biz_id, process_id, status, create_time)
SELECT 3,'RDM_PROJECT',3,1003,'RUNNING','2026-08-20 10:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_process_link WHERE link_id=3);
INSERT INTO aoa_biz_process_link (link_id, biz_type, biz_id, process_id, status, create_time)
SELECT 4,'EXPENSE',4,1006,'RUNNING','2026-08-01 14:05:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_biz_process_link WHERE link_id=4);

-- ---------- 21) 流程抄送（5 条） ----------
INSERT INTO aoa_process_cc (cc_id, process_id, user_id, node_code, is_read, read_time, create_time)
SELECT 1,1001,10,'approve1',1,'2026-06-20 15:00:00','2026-06-20 09:10:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_cc WHERE cc_id=1);
INSERT INTO aoa_process_cc (cc_id, process_id, user_id, node_code, is_read, read_time, create_time)
SELECT 2,1002,10,'approve1',1,'2026-07-08 16:20:00','2026-07-08 09:40:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_cc WHERE cc_id=2);
INSERT INTO aoa_process_cc (cc_id, process_id, user_id, node_code, is_read, read_time, create_time)
SELECT 3,1003,10,'approve1',0,NULL,'2026-08-20 10:10:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_cc WHERE cc_id=3);
INSERT INTO aoa_process_cc (cc_id, process_id, user_id, node_code, is_read, read_time, create_time)
SELECT 4,1006,9,'approve2',1,'2026-08-02 10:00:00','2026-08-01 14:10:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_cc WHERE cc_id=4);
INSERT INTO aoa_process_cc (cc_id, process_id, user_id, node_code, is_read, read_time, create_time)
SELECT 5,1006,63,'approve2',0,NULL,'2026-08-01 14:10:00'
WHERE NOT EXISTS (SELECT 1 FROM aoa_process_cc WHERE cc_id=5);

-- ---------- 22) 校验 ----------
SELECT '--- 补数据结果（本次 21 张）---' AS t;
SELECT 'rdm_requirement_baseline' 表, COUNT(*) 行 FROM rdm_requirement_baseline
UNION ALL SELECT 'rdm_requirement_baseline_item', COUNT(*) FROM rdm_requirement_baseline_item
UNION ALL SELECT 'rdm_requirement_change', COUNT(*) FROM rdm_requirement_change
UNION ALL SELECT 'rdm_requirement_comment', COUNT(*) FROM rdm_requirement_comment
UNION ALL SELECT 'rdm_requirement_file', COUNT(*) FROM rdm_requirement_file
UNION ALL SELECT 'rdm_weekly_report', COUNT(*) FROM rdm_weekly_report
UNION ALL SELECT 'rdm_project_doc', COUNT(*) FROM rdm_project_doc
UNION ALL SELECT 'rdm_project_issue', COUNT(*) FROM rdm_project_issue
UNION ALL SELECT 'rdm_project_log', COUNT(*) FROM rdm_project_log
UNION ALL SELECT 'rdm_project_acceptance', COUNT(*) FROM rdm_project_acceptance
UNION ALL SELECT 'rdm_contract_doc', COUNT(*) FROM rdm_contract_doc
UNION ALL SELECT 'aoa_ai_knowledge_doc', COUNT(*) FROM aoa_ai_knowledge_doc
UNION ALL SELECT 'aoa_ai_knowledge_chunk', COUNT(*) FROM aoa_ai_knowledge_chunk
UNION ALL SELECT 'aoa_attendance_verify', COUNT(*) FROM aoa_attendance_verify
UNION ALL SELECT 'aoa_attendance_patch', COUNT(*) FROM aoa_attendance_patch
UNION ALL SELECT 'aoa_attendance_face_log', COUNT(*) FROM aoa_attendance_face_log
UNION ALL SELECT 'aoa_user_face', COUNT(*) FROM aoa_user_face
UNION ALL SELECT 'aoa_automation_rule_log', COUNT(*) FROM aoa_automation_rule_log
UNION ALL SELECT 'aoa_biz_form', COUNT(*) FROM aoa_biz_form
UNION ALL SELECT 'aoa_biz_process_link', COUNT(*) FROM aoa_biz_process_link
UNION ALL SELECT 'aoa_process_cc', COUNT(*) FROM aoa_process_cc;

SELECT '--- 仍为空的表（应为 7 张纯工程表）---' AS t;
SELECT 'rdm_budget' 表, COUNT(*) 行 FROM rdm_budget
UNION ALL SELECT 'rdm_cost_ledger', COUNT(*) FROM rdm_cost_ledger
UNION ALL SELECT 'rdm_cost_subject', COUNT(*) FROM rdm_cost_subject
UNION ALL SELECT 'rdm_change', COUNT(*) FROM rdm_change
UNION ALL SELECT 'rdm_progress', COUNT(*) FROM rdm_progress
UNION ALL SELECT 'rdm_settlement', COUNT(*) FROM rdm_settlement
UNION ALL SELECT 'rdm_purchase', COUNT(*) FROM rdm_purchase;
