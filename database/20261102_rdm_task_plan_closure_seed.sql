-- 补齐「计划与立项」「结项/废弃」两个阶段的任务（2026-11-02）
-- 口径：任务内容对应门禁检查项（目标成本、立项单、团队组建 / 结项评审、归档、复盘）；
--      计划阶段三项目状态均 PASSED，故计划任务补为 DONE 100%；结项阶段未开始，补为 NOT_STARTED 0%。
-- 可重复执行：按 project_id + task_name 判重。
USE oasys;

-- ============ 项目1 协同办公平台 V3.0（PLAN=1, CLOSURE=19，负责人 66 张宏） ============
INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 1, 'TASK', '编制目标成本与预算基线', 'HIGH', 'DONE', 100.00, 100.00, 'MANUAL', 66, 16.0,
       '2026-05-04', '2026-05-15', '2026-05-15', 0, '拆分人力、采购、外部服务成本，形成可考核的成本基线', 66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 1 AND t.task_name = '编制目标成本与预算基线');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 1, 'TASK', '提交立项申请并完成审批', 'HIGH', 'DONE', 100.00, 100.00, 'MANUAL', 66, 8.0,
       '2026-05-18', '2026-06-05', '2026-06-03', 1, '立项单经审批通过后项目状态方可转开发中', 66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 1 AND t.task_name = '提交立项申请并完成审批');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 1, NULL, 1, 'TASK', '组建项目团队并确认分工', 'MEDIUM', 'DONE', 100.00, 100.00, 'MANUAL', 66, 4.0,
       '2026-06-08', '2026-06-21', '2026-06-18', 2, '确定项目经理、总工、开发与测试角色及职责边界', 66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 1 AND t.task_name = '组建项目团队并确认分工');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 1, NULL, 19, 'TASK', '完成结项评审并闭环遗留问题', 'HIGH', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 66, 8.0,
       '2027-03-09', '2027-03-26', 90, '组织结项评审，阻塞项全部闭环后评审结论方可通过', 66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 1 AND t.task_name = '完成结项评审并闭环遗留问题');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 1, NULL, 19, 'TASK', '归档项目文档与已审批产出物', 'MEDIUM', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 66, 8.0,
       '2027-03-29', '2027-04-16', 91, '设计、测试、部署等已审批产出物统一转为归档状态留存', 66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 1 AND t.task_name = '归档项目文档与已审批产出物');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 1, NULL, 19, 'TASK', '输出项目复盘报告与改进项', 'MEDIUM', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 66, 8.0,
       '2027-04-19', '2027-04-30', 92, '沉淀工期偏差、缺陷分布与流程改进项，回填到后续项目模板', 66 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 1 AND t.task_name = '输出项目复盘报告与改进项');

-- ============ 项目2 移动办公 APP 研发（PLAN=2, CLOSURE=20，负责人 68 陈立） ============
INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 2, NULL, 2, 'TASK', '编制目标成本与预算基线', 'HIGH', 'DONE', 100.00, 100.00, 'MANUAL', 68, 16.0,
       '2026-08-03', '2026-08-14', '2026-08-13', 0, '拆分人力、采购、外部服务成本，形成可考核的成本基线', 68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 2 AND t.task_name = '编制目标成本与预算基线');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 2, NULL, 2, 'TASK', '提交立项申请并完成审批', 'HIGH', 'DONE', 100.00, 100.00, 'MANUAL', 68, 8.0,
       '2026-08-17', '2026-09-04', '2026-09-02', 1, '立项单经审批通过后项目状态方可转开发中', 68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 2 AND t.task_name = '提交立项申请并完成审批');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 2, NULL, 2, 'TASK', '组建项目团队并确认分工', 'MEDIUM', 'DONE', 100.00, 100.00, 'MANUAL', 68, 4.0,
       '2026-09-07', '2026-09-21', '2026-09-18', 2, '确定项目经理、总工、开发与测试角色及职责边界', 68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 2 AND t.task_name = '组建项目团队并确认分工');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 2, NULL, 20, 'TASK', '完成结项评审并闭环遗留问题', 'HIGH', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 68, 8.0,
       '2027-06-09', '2027-06-25', 90, '组织结项评审，阻塞项全部闭环后评审结论方可通过', 68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 2 AND t.task_name = '完成结项评审并闭环遗留问题');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 2, NULL, 20, 'TASK', '归档项目文档与已审批产出物', 'MEDIUM', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 68, 8.0,
       '2027-06-28', '2027-07-16', 91, '设计、测试、部署等已审批产出物统一转为归档状态留存', 68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 2 AND t.task_name = '归档项目文档与已审批产出物');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 2, NULL, 20, 'TASK', '输出项目复盘报告与改进项', 'MEDIUM', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 68, 8.0,
       '2027-07-19', '2027-07-31', 92, '沉淀工期偏差、缺陷分布与流程改进项，回填到后续项目模板', 68 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 2 AND t.task_name = '输出项目复盘报告与改进项');

-- ============ 项目3 AI 能力中台建设（PLAN=3, CLOSURE=21，负责人 67 李伟） ============
INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 3, NULL, 3, 'TASK', '编制目标成本与预算基线', 'HIGH', 'DONE', 100.00, 100.00, 'MANUAL', 67, 16.0,
       '2026-06-01', '2026-06-10', '2026-06-09', 0, '拆分人力、采购、外部服务成本，形成可考核的成本基线', 67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 3 AND t.task_name = '编制目标成本与预算基线');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 3, NULL, 3, 'TASK', '提交立项申请并完成审批', 'HIGH', 'DONE', 100.00, 100.00, 'MANUAL', 67, 8.0,
       '2026-06-11', '2026-06-20', '2026-06-18', 1, '立项单经审批通过后项目状态方可转开发中', 67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 3 AND t.task_name = '提交立项申请并完成审批');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, actual_end, sort_no, description, create_by)
SELECT 3, NULL, 3, 'TASK', '组建项目团队并确认分工', 'MEDIUM', 'DONE', 100.00, 100.00, 'MANUAL', 67, 4.0,
       '2026-06-21', '2026-06-30', '2026-06-28', 2, '确定项目经理、总工、开发与测试角色及职责边界', 67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 3 AND t.task_name = '组建项目团队并确认分工');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 3, NULL, 21, 'TASK', '完成结项评审并闭环遗留问题', 'HIGH', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 67, 8.0,
       '2026-11-30', '2026-12-09', 90, '组织结项评审，阻塞项全部闭环后评审结论方可通过', 67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 3 AND t.task_name = '完成结项评审并闭环遗留问题');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 3, NULL, 21, 'TASK', '归档项目文档与已审批产出物', 'MEDIUM', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 67, 8.0,
       '2026-12-10', '2026-12-20', 91, '设计、测试、部署等已审批产出物统一转为归档状态留存', 67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 3 AND t.task_name = '归档项目文档与已审批产出物');

INSERT INTO rdm_project_task (project_id, parent_id, stage_id, task_type, task_name, priority, status, progress,
       manual_progress, progress_source, owner_id, estimated_hours, plan_start, plan_end, sort_no, description, create_by)
SELECT 3, NULL, 21, 'TASK', '输出项目复盘报告与改进项', 'MEDIUM', 'NOT_STARTED', 0.00, 0.00, 'MANUAL', 67, 8.0,
       '2026-12-21', '2026-12-31', 92, '沉淀工期偏差、缺陷分布与流程改进项，回填到后续项目模板', 67 FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM rdm_project_task t WHERE t.project_id = 3 AND t.task_name = '输出项目复盘报告与改进项');
