-- ============================================================================
-- RDM 研发项目演示数据（幂等：按 project_code 定位，重复执行不产生重复行）
-- 场景：协同办公平台 V3.0 / 移动办公 APP / AI 能力中台
-- ============================================================================

-- 0) 研发场景客户单位（对方单位），幂等：按 partner_code 定位
INSERT INTO rdm_partner (partner_id, partner_code, partner_name, partner_type, credit_code, contact, phone, address, status) VALUES
  (7, 'PT007', '云启信息技术有限公司', 'OWNER', '91330100MA2B1007X4', '沈总',   '0571-88990001', '杭州市滨江区江虹路456号云启大厦8层', 1),
  (8, 'PT008', '星联软件服务有限公司', 'OWNER', '91330100MA2B1008X5', '顾经理', '0571-88990002', '杭州市余杭区数智产业园3幢', 1),
  (9, 'PT009', '灵犀智能科技有限公司', 'OWNER', '91330100MA2B1009X6', '程总监', '0571-88990003', '杭州市西湖区云栖小镇12号', 1)
ON DUPLICATE KEY UPDATE partner_name = VALUES(partner_name), partner_type = VALUES(partner_type),
  credit_code = VALUES(credit_code), contact = VALUES(contact), phone = VALUES(phone),
  address = VALUES(address), status = 1;

-- 1) 三个项目改为研发语义（含对方单位与项目描述，替换原工程项目残留内容）
UPDATE rdm_project SET project_code = 'PRJ-2026-001', project_name = '协同办公平台 V3.0 研发',
  project_type = 'WEB', tech_stack = 'Java17 + SpringCloud + Vue3', repo_url = 'https://git.corp.com/oa/platform',
  product_owner_id = 66, current_version = 'v3.0.2', iteration_cycle = 2, status = 'ACTIVE',
  owner_partner_id = 7,
  description = '集团协同办公平台 V3.0 研发：统一待办中心、流程引擎性能优化、文档在线预览与消息通道整合'
WHERE project_id = 1;
UPDATE rdm_project SET project_code = 'PRJ-2026-002', project_name = '移动办公 APP 研发',
  project_type = 'APP', tech_stack = 'Flutter + Dart + GetX', repo_url = 'https://git.corp.com/oa/mobile',
  product_owner_id = 66, current_version = 'v1.4.0', iteration_cycle = 2, status = 'ACTIVE',
  owner_partner_id = 8,
  description = '移动办公 APP 研发：扫码登录、离线表单缓存、消息推送触达与低端机型性能优化'
WHERE project_id = 2;
UPDATE rdm_project SET project_code = 'PRJ-2026-003', project_name = 'AI 能力中台建设',
  project_type = 'AI', tech_stack = 'Python + FastAPI + LLM', repo_url = 'https://git.corp.com/ai/middleware',
  product_owner_id = 77, current_version = 'v0.9.0', iteration_cycle = 3, status = 'ACTIVE',
  owner_partner_id = 9,
  description = '企业级 AI 能力中台建设：模型网关、知识库向量检索与智能问答服务，当前内测版本 v0.9.0'
WHERE project_id = 3;

-- 2) 研发任务（清掉原工程任务）
DELETE FROM rdm_project_task WHERE project_id IN (1,2,3);
INSERT INTO rdm_project_task (project_id, parent_id, task_type, task_name, priority, status, progress, owner_id, plan_start, plan_end, sort_no, description, create_by) VALUES
  (1, NULL, 'STAGE', '需求与方案阶段', 'HIGH', 'DONE',   100, 66, '2026-08-01', '2026-08-10', 1, '需求评审与方案设计', 67),
  (1, NULL, 'STAGE', '研发实施阶段',   'HIGH', 'DOING',   55, 67, '2026-08-11', '2026-10-20', 2, '前后端开发与联调', 67),
  (1, NULL, 'STAGE', '测试发布阶段',   'MEDIUM','NOT_STARTED', 0, 76, '2026-10-21', '2026-11-10', 3, '集成测试与上线', 67),
  (2, NULL, 'STAGE', 'APP 重构',       'HIGH', 'DOING',   40, 68, '2026-09-01', '2026-11-15', 1, '移动端架构升级', 68),
  (2, NULL, 'STAGE', '上线准备',       'MEDIUM','NOT_STARTED', 0, 76, '2026-11-16', '2026-11-30', 2, '灰度与商店上架', 68),
  (3, NULL, 'STAGE', '能力底座',       'HIGH', 'DOING',   25, 66, '2026-09-10', '2026-12-10', 1, '模型网关与知识库', 66),
  (3, NULL, 'MILESTONE', '内测版发布', 'HIGH', 'NOT_STARTED', 0, 66, '2026-11-30', '2026-11-30', 2, '中台内测版里程碑', 66);

-- 3) 迭代
DELETE FROM rdm_iteration;
INSERT INTO rdm_iteration (project_id, iter_name, goal, start_date, end_date, status, progress, create_by) VALUES
  (1, 'Sprint 12', '统一待办中心与流程引擎优化上线', '2026-09-01', '2026-09-14', 'DONE',     100, 67),
  (1, 'Sprint 13', '在线预览与消息通道整合',         '2026-09-15', '2026-09-28', 'ACTIVE',    45, 67),
  (2, 'Sprint 5',  '扫码登录与离线表单',             '2026-09-08', '2026-09-21', 'ACTIVE',    50, 68),
  (3, 'Sprint 2',  '知识库检索与问答接口',           '2026-09-15', '2026-10-05', 'ACTIVE',    30, 66);

-- 4) 需求
DELETE FROM rdm_requirement;
INSERT INTO rdm_requirement (req_code, project_id, iteration_id, title, req_type, priority, source, status, owner_id, plan_finish, description, criteria, create_by) VALUES
  ('REQ-2026-001', 1, (SELECT iteration_id FROM rdm_iteration WHERE project_id=1 AND iter_name='Sprint 12'), '统一待办中心', 'FUNC', 'HIGH', 'CUSTOMER', 'DONE', 67, '2026-09-14', '聚合流程待办/任务/抄送消息到统一入口', '待办聚合准确、未读数实时', 67),
  ('REQ-2026-002', 1, (SELECT iteration_id FROM rdm_iteration WHERE project_id=1 AND iter_name='Sprint 12'), '流程引擎性能优化', 'PERF', 'HIGH', 'INTERNAL', 'DONE', 73, '2026-09-14', '审批链查询与流转性能优化', 'P95 响应时间低于 500ms', 67),
  ('REQ-2026-003', 1, (SELECT iteration_id FROM rdm_iteration WHERE project_id=1 AND iter_name='Sprint 13'), '文档在线预览', 'FUNC', 'MEDIUM', 'CUSTOMER', 'TESTING', 74, '2026-09-28', '支持 PDF/Office 在线预览', '主流格式预览无乱码', 67),
  ('REQ-2026-004', 1, (SELECT iteration_id FROM rdm_iteration WHERE project_id=1 AND iter_name='Sprint 13'), '消息推送通道整合', 'TECH', 'MEDIUM', 'INTERNAL', 'DEV', 73, '2026-09-28', '站内信/邮件/App 推送统一网关', '三通道可配置且送达可追踪', 67),
  ('REQ-2026-005', 1, NULL, '数据看板自定义', 'FUNC', 'LOW', 'CUSTOMER', 'REVIEWING', 66, '2026-10-20', '支持用户自定义看板卡片', '拖拽布局并保存个人方案', 67),
  ('REQ-2026-006', 1, NULL, '单点登录对接', 'INTERFACE', 'HIGH', 'REGULATION', 'DRAFT', 67, '2026-11-05', '对接集团统一身份认证', '支持 CAS/OAuth2 两种方式', 67),
  ('REQ-2026-007', 2, (SELECT iteration_id FROM rdm_iteration WHERE project_id=2 AND iter_name='Sprint 5'), '扫码登录', 'FUNC', 'HIGH', 'CUSTOMER', 'DEV', 68, '2026-09-21', 'PC 端扫码确认登录 App', '扫码到登录成功 3 秒内', 68),
  ('REQ-2026-008', 2, (SELECT iteration_id FROM rdm_iteration WHERE project_id=2 AND iter_name='Sprint 5'), '离线表单缓存', 'FUNC', 'MEDIUM', 'INTERNAL', 'TESTING', 74, '2026-09-21', '弱网环境表单本地缓存后提交', '断网可填写，联网自动同步', 68),
  ('REQ-2026-009', 2, NULL, '消息推送触达', 'FUNC', 'MEDIUM', 'CUSTOMER', 'APPROVED', 68, '2026-10-15', '审批消息实时推送到手机', '消息 5 秒内到达', 68),
  ('REQ-2026-010', 3, (SELECT iteration_id FROM rdm_iteration WHERE project_id=3 AND iter_name='Sprint 2'), '知识库检索接口', 'INTERFACE', 'HIGH', 'INTERNAL', 'DEV', 75, '2026-10-05', '提供向量检索与关键词混合召回', '召回准确率高于 85%', 66),
  ('REQ-2026-011', 3, (SELECT iteration_id FROM rdm_iteration WHERE project_id=3 AND iter_name='Sprint 2'), '智能问答接口', 'FUNC', 'HIGH', 'INTERNAL', 'DEV', 75, '2026-10-05', '基于知识库的问答服务', '平均首字延迟低于 2 秒', 66),
  ('REQ-2026-012', 3, NULL, '模型配额管理', 'TECH', 'MEDIUM', 'INTERNAL', 'DRAFT', 66, '2026-11-20', '按部门维度限制模型调用配额', '超额自动限流并告警', 66);

-- 5) 缺陷
DELETE FROM rdm_bug;
INSERT INTO rdm_bug (bug_code, project_id, iteration_id, title, module_name, severity, status, found_by, assignee_id, found_date, due_date, description, solution, create_by) VALUES
  ('BUG-2026-001', 1, NULL, '登录验证码偶发失效', '登录模块', 'BLOCKER', 'CLOSED', 76, 73, '2026-08-20', '2026-08-22', '验证码校验偶发失败', '修复 Redis 过期键竞态', 76),
  ('BUG-2026-002', 1, NULL, '报表导出超时', '报表模块', 'MAJOR', 'ASSIGNED', 74, 73, '2026-09-05', '2026-09-12', '大数据量导出请求超时', '改为异步导出+下载中心', 76),
  ('BUG-2026-003', 1, NULL, '看板数据不一致', '数据看板', 'MAJOR', 'VERIFIED', 76, 74, '2026-09-08', '2026-09-15', '看板统计与明细不一致', '统一统计口径与缓存刷新', 76),
  ('BUG-2026-004', 1, NULL, '文档预览中文乱码', '文档模块', 'MINOR', 'NEW', 74, NULL, '2026-09-18', '2026-09-25', '部分 PDF 中文显示为乱码', NULL, 76),
  ('BUG-2026-005', 1, NULL, '推送消息延迟', '消息中心', 'MINOR', 'NEW', 76, NULL, '2026-09-20', '2026-09-27', '站内信推送延迟约 30 秒', NULL, 76),
  ('BUG-2026-006', 2, NULL, '部分机型启动闪退', '启动模块', 'BLOCKER', 'FIXED', 76, 68, '2026-09-10', '2026-09-13', 'Android 低端机型冷启动闪退', '修复初始化顺序与内存占用', 76),
  ('BUG-2026-007', 2, NULL, '表单提交按钮错位', '表单模块', 'TRIVIAL', 'NEW', 76, NULL, '2026-09-16', '2026-09-23', '小屏机型提交按钮被遮挡', NULL, 76),
  ('BUG-2026-008', 3, NULL, '知识库检索结果缺失', '检索模块', 'MAJOR', 'ASSIGNED', 76, 75, '2026-09-22', '2026-09-30', '部分文档未被召回', '重建索引并调整分块策略', 76),
  ('BUG-2026-009', 3, NULL, '问答接口偶发超时', '问答服务', 'MAJOR', 'NEW', 76, NULL, '2026-09-24', '2026-10-02', '长上下文请求响应超时', NULL, 76);

-- 6) 版本发布
DELETE FROM rdm_release;
INSERT INTO rdm_release (project_id, version_no, title, env, status, release_date, content, publisher_id, create_by) VALUES
  (1, 'v3.0.0', '待办中心与流程引擎优化', 'PROD', 'RELEASED', '2026-09-14', '统一待办中心上线；流程引擎性能优化', 78, 67),
  (1, 'v3.0.1', '缺陷修复版本', 'PROD', 'RELEASED', '2026-09-18', '修复验证码失效、报表导出超时等问题', 78, 67),
  (1, 'v3.0.2', '在线预览与消息整合', 'TEST', 'TESTING', '2026-09-30', '文档在线预览、消息通道整合', 78, 67),
  (2, 'v1.4.0', 'App 架构升级', 'PROD', 'PLANNING', '2026-11-15', '扫码登录、离线表单、启动性能修复', 78, 68),
  (3, 'v0.9.0', '中台内测版', 'TEST', 'RELEASED', '2026-09-20', '知识库检索与问答接口内测版', 78, 66);

-- 7) 演示工時翻新（原工程工时清除，按研发场景重建）
DELETE FROM rdm_worklog;
INSERT INTO rdm_worklog (project_id, user_id, work_date, hours, content, create_by) VALUES
  (1, 67, '2026-09-15', 6.5, '统一待办中心接口联调', 67),
  (1, 73, '2026-09-16', 8.0, '流程引擎索引优化', 73),
  (1, 74, '2026-09-17', 7.5, '待办中心前端页面开发', 74),
  (1, 74, '2026-09-18', 5.0, '文档预览组件联调', 74),
  (1, 76, '2026-09-19', 4.0, '编写集成测试用例', 76),
  (1, 73, '2026-09-22', 7.0, '消息推送网关开发', 73),
  (2, 68, '2026-09-16', 8.0, '扫码登录功能开发', 68),
  (2, 74, '2026-09-18', 6.0, '离线表单缓存实现', 74),
  (3, 75, '2026-09-17', 7.5, '知识库检索接口开发', 75),
  (3, 75, '2026-09-19', 6.0, '问答服务链路调试', 75);
