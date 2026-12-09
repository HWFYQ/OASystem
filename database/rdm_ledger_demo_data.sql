-- ============================================================================
-- 逾期台账 / 考核台账：演示数据补充
--
-- 为什么要补：
--   台账本身是对的，但库里只有 4 条逾期、1 条改期日志，趋势图、档位分布、
--   部门排行、处置覆盖率全是空的，页面看着就是个半成品。这一批数据把四个
--   趋势序列、三档分布、跨部门排行、处置留痕、根因认定、延期审批都撑起来。
--
-- 口径说明：
--   · 所有日期都相对 CURDATE() 计算，任何时候执行都成立，不会隔天就过期；
--   · 任务层档位：<=3 天黄 / 4~14 天橙 / >14 天红；
--   · 近 7 天刻意做了起伏（3/2/2/1/2/1/1），不然折线图是一条直线；
--   · 留 3 条「未来到期」任务：扫描后会生成提前预警，否则「披露」列清一色
--     「到期才说」，双向激励（EARLY 减半 / LATE 加重）看不出效果；
--   · 根因认定混合了「计入」与「豁免」两类，用来验证月度黄档豁免不是摆设。
-- ============================================================================

USE oasys;

/* ---------------------------------------------------------------------------
   1. 逾期任务：三个项目、七个负责人、四个部门，覆盖红橙黄三档
   --------------------------------------------------------------------------- */
INSERT INTO rdm_project_task
  (project_id, task_name, task_type, status, progress, owner_id, assigner_id,
   plan_start, plan_end, create_by, description)
VALUES
  /* --- 红档 >14 天 --- */
  (1, '统一消息模板中心改造', 'TASK', 'IN_PROGRESS', 30.00, 68, 66,
   DATE_SUB(CURDATE(), INTERVAL 96 DAY), DATE_SUB(CURDATE(), INTERVAL 60 DAY), 66,
   '消息模板散落在三个服务里，先中心化再谈运营自助配置'),
  (1, '待办中心接口联调', 'TASK', 'IN_PROGRESS', 55.00, 73, 66,
   DATE_SUB(CURDATE(), INTERVAL 70 DAY), DATE_SUB(CURDATE(), INTERVAL 35 DAY), 66,
   '待办聚合接口与流程中心联调'),
  (1, '流程引擎灰度验证', 'TASK', 'IN_PROGRESS', 40.00, 74, 66,
   DATE_SUB(CURDATE(), INTERVAL 55 DAY), DATE_SUB(CURDATE(), INTERVAL 20 DAY), 66,
   '灰度 10% 流量验证引擎稳定性'),
  (1, '文档预览异常兜底', 'TASK', 'IN_PROGRESS', 25.00, 73, 66,
   DATE_SUB(CURDATE(), INTERVAL 50 DAY), DATE_SUB(CURDATE(), INTERVAL 16 DAY), 66,
   '大文件预览超时需要有降级提示，不能一直转圈'),
  (3, '检索结果排序调优', 'TASK', 'IN_PROGRESS', 45.00, 75, 66,
   DATE_SUB(CURDATE(), INTERVAL 60 DAY), DATE_SUB(CURDATE(), INTERVAL 25 DAY), 66,
   '相关性排序规则第一版效果不达标'),

  /* --- 橙档 4~14 天 --- */
  (1, '推送重试幂等校验', 'TASK', 'IN_PROGRESS', 65.00, 74, 66,
   DATE_SUB(CURDATE(), INTERVAL 30 DAY), DATE_SUB(CURDATE(), INTERVAL 7 DAY), 66,
   '重试链路缺幂等键，重复推送时有发生'),
  (2, '扫码登录风控改造', 'TASK', 'IN_PROGRESS', 45.00, 68, 67,
   DATE_SUB(CURDATE(), INTERVAL 40 DAY), DATE_SUB(CURDATE(), INTERVAL 8 DAY), 67,
   '扫码登录补充设备指纹与频控'),
  (2, 'APP 首页白屏治理', 'TASK', 'IN_PROGRESS', 35.00, 76, 67,
   DATE_SUB(CURDATE(), INTERVAL 30 DAY), DATE_SUB(CURDATE(), INTERVAL 6 DAY), 67,
   '低端机型偶发白屏，需要定位到具体渲染环节'),
  (2, '登录态续期接口', 'TASK', 'IN_PROGRESS', 60.00, 68, 67,
   DATE_SUB(CURDATE(), INTERVAL 25 DAY), DATE_SUB(CURDATE(), INTERVAL 5 DAY), 67,
   '静默续期接口与网关鉴权对齐'),
  (3, '向量召回效果评测', 'TASK', 'IN_PROGRESS', 70.00, 75, 66,
   DATE_SUB(CURDATE(), INTERVAL 25 DAY), DATE_SUB(CURDATE(), INTERVAL 5 DAY), 66,
   '召回率与人工标注集对比评测'),
  (3, '问答幻觉治理用例集', 'TASK', 'NOT_STARTED', 0.00, 66, 66,
   DATE_SUB(CURDATE(), INTERVAL 45 DAY), DATE_SUB(CURDATE(), INTERVAL 12 DAY), 66,
   '先攒够用例才能谈抑制策略'),

  /* --- 黄档 <=3 天：每人每月前 3 次豁免，这里故意堆了量 --- */
  (1, '消息回执补偿重推', 'TASK', 'IN_PROGRESS', 75.00, 74, 66,
   DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_SUB(CURDATE(), INTERVAL 1 DAY), 66, NULL),
  (1, '号码属地解析联调', 'TASK', 'IN_PROGRESS', 80.00, 68, 66,
   DATE_SUB(CURDATE(), INTERVAL 22 DAY), DATE_SUB(CURDATE(), INTERVAL 3 DAY), 66, NULL),
  (2, '埋点上报补齐', 'TASK', 'NOT_STARTED', 0.00, 77, 67,
   DATE_SUB(CURDATE(), INTERVAL 18 DAY), DATE_SUB(CURDATE(), INTERVAL 1 DAY), 67, NULL),
  (2, '兼容性机型回归', 'TASK', 'IN_PROGRESS', 50.00, 76, 67,
   DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_SUB(CURDATE(), INTERVAL 2 DAY), 67, NULL),
  (2, '灰度开关下发', 'TASK', 'IN_PROGRESS', 85.00, 68, 67,
   DATE_SUB(CURDATE(), INTERVAL 15 DAY), DATE_SUB(CURDATE(), INTERVAL 1 DAY), 67, NULL),
  (2, '渠道包构建脚本', 'TASK', 'IN_PROGRESS', 55.00, 76, 67,
   DATE_SUB(CURDATE(), INTERVAL 22 DAY), DATE_SUB(CURDATE(), INTERVAL 4 DAY), 67, NULL),
  (3, '知识库增量索引', 'TASK', 'IN_PROGRESS', 65.00, 75, 66,
   DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_SUB(CURDATE(), INTERVAL 3 DAY), 66, NULL),
  (3, '多轮对话上下文压缩', 'TASK', 'IN_PROGRESS', 40.00, 66, 66,
   DATE_SUB(CURDATE(), INTERVAL 18 DAY), DATE_SUB(CURDATE(), INTERVAL 1 DAY), 66, NULL),

  /* --- 未来到期：留着给「提前预警」，验证披露维度的双向激励 --- */
  (1, '短信通道压测', 'TASK', 'IN_PROGRESS', 50.00, 73, 66,
   DATE_SUB(CURDATE(), INTERVAL 10 DAY), DATE_ADD(CURDATE(), INTERVAL 3 DAY), 66,
   '大促前必须压一遍'),
  (2, '扫码登录安全评审', 'TASK', 'IN_PROGRESS', 20.00, 68, 67,
   DATE_SUB(CURDATE(), INTERVAL 5 DAY), DATE_ADD(CURDATE(), INTERVAL 5 DAY), 67, NULL),
  (3, '问答超时兜底策略', 'TASK', 'IN_PROGRESS', 30.00, 75, 66,
   DATE_SUB(CURDATE(), INTERVAL 8 DAY), DATE_ADD(CURDATE(), INTERVAL 6 DAY), 66, NULL);

/* 取回主键，后续处置、日志、根因都挂在具体任务上 */
SELECT task_id INTO @t_tpl    FROM rdm_project_task WHERE task_name = '统一消息模板中心改造' LIMIT 1;
SELECT task_id INTO @t_todo   FROM rdm_project_task WHERE task_name = '待办中心接口联调' LIMIT 1;
SELECT task_id INTO @t_engine FROM rdm_project_task WHERE task_name = '流程引擎灰度验证' LIMIT 1;
SELECT task_id INTO @t_search FROM rdm_project_task WHERE task_name = '检索结果排序调优' LIMIT 1;
SELECT task_id INTO @t_retry  FROM rdm_project_task WHERE task_name = '推送重试幂等校验' LIMIT 1;
SELECT task_id INTO @t_scan   FROM rdm_project_task WHERE task_name = '扫码登录风控改造' LIMIT 1;
SELECT task_id INTO @t_white  FROM rdm_project_task WHERE task_name = 'APP 首页白屏治理' LIMIT 1;
SELECT task_id INTO @t_renew  FROM rdm_project_task WHERE task_name = '登录态续期接口' LIMIT 1;
SELECT task_id INTO @t_recall FROM rdm_project_task WHERE task_name = '向量召回效果评测' LIMIT 1;
SELECT task_id INTO @t_hallu  FROM rdm_project_task WHERE task_name = '问答幻觉治理用例集' LIMIT 1;
SELECT task_id INTO @t_receipt FROM rdm_project_task WHERE task_name = '消息回执补偿重推' LIMIT 1;
SELECT task_id INTO @t_index  FROM rdm_project_task WHERE task_name = '知识库增量索引' LIMIT 1;

/* ---------------------------------------------------------------------------
   2. 处置留痕：登记时间铺在近 7 天，让「人在动」这条趋势有内容。
      混合五种方案——只催进度不是唯一出路，砍范围往往最划算。
   --------------------------------------------------------------------------- */
INSERT INTO rdm_overdue_action
  (biz_type, biz_id, project_id, level, overdue_days, action_type, plan, expect_date,
   owner_id, status, create_by, create_time)
VALUES
  ('TASK', @t_tpl, 1, '红', 60, 'CUT_SCOPE', '先把消息的三个模板类型收敛进来，运营自助配置挪到下个版本',
   DATE_ADD(CURDATE(), INTERVAL 14 DAY), 68, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 6 DAY)),
  ('TASK', @t_todo, 1, '红', 35, 'PROCESS', '从测试组借调 1 人，本周专项联调待办聚合接口',
   DATE_ADD(CURDATE(), INTERVAL 7 DAY), 73, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 5 DAY)),
  ('TASK', @t_engine, 1, '红', 20, 'PROCESS', '灰度放量回滚到 5%，定位到网关重试配置后再放量',
   DATE_ADD(CURDATE(), INTERVAL 10 DAY), 74, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 4 DAY)),
  ('TASK', @t_search, 3, '红', 25, 'PROCESS', '引入人工标注集做离线评估，两周内给出排序 v2',
   DATE_ADD(CURDATE(), INTERVAL 12 DAY), 75, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 3 DAY)),
  ('TASK', @t_hallu, 3, '橙', 12, 'SUSPEND', '等待标注平台排期的资源，暂停投入两周后再启动',
   DATE_ADD(CURDATE(), INTERVAL 20 DAY), 66, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 2 DAY)),
  ('TASK', @t_retry, 1, '橙', 7, 'PROCESS', '补充幂等键设计，同步改造重试补偿表',
   DATE_ADD(CURDATE(), INTERVAL 5 DAY), 74, 'DONE', 66, DATE_SUB(CURDATE(), INTERVAL 2 DAY)),
  ('TASK', @t_scan, 2, '橙', 8, 'WAIVE', '风控依赖设备指纹 SDK，对方延期，整体顺延一周',
   DATE_ADD(CURDATE(), INTERVAL 8 DAY), 68, 'DONE', 67, DATE_SUB(CURDATE(), INTERVAL 1 DAY)),
  ('TASK', @t_white, 2, '橙', 6, 'PROCESS', '已复现到低端机型 WebView 版本，加降级渲染分支',
   DATE_ADD(CURDATE(), INTERVAL 4 DAY), 76, 'DONE', 67, DATE_SUB(CURDATE(), INTERVAL 1 DAY)),
  ('TASK', @t_recall, 3, '橙', 5, 'PROCESS', '标注集扩充到 500 条，重跑基线',
   DATE_ADD(CURDATE(), INTERVAL 3 DAY), 75, 'DONE', 66, DATE_SUB(CURDATE(), INTERVAL 1 DAY)),
  ('TASK', @t_index, 3, '黄', 3, 'PROCESS', '增量索引任务补监控告警，避免静默失败',
   DATE_ADD(CURDATE(), INTERVAL 2 DAY), 75, 'DONE', 66, CURDATE()),
  ('TASK', @t_receipt, 1, '黄', 1, 'PROCESS', '补偿任务改为定时任务扫描，不再依赖人工触发',
   CURDATE(), 74, 'DONE', 66, CURDATE()),
  /* 项目层处置：项目是对外承诺，方案也不一样 */
  ('PROJECT', 1, 1, '红', 78, 'CUT_SCOPE', '保核心流程先上线，报表与看板挪到二期',
   DATE_ADD(CURDATE(), INTERVAL 30 DAY), 66, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 5 DAY)),
  ('PROJECT', 3, 3, '红', 60, 'PROCESS', '追加一名后端，专攻检索与问答链路',
   DATE_ADD(CURDATE(), INTERVAL 25 DAY), 66, 'OPEN', 66, DATE_SUB(CURDATE(), INTERVAL 3 DAY));

/* ---------------------------------------------------------------------------
   3. 改期留痕：改期是项目经理的常规调度动作，代价体现在次数上
   --------------------------------------------------------------------------- */
INSERT INTO rdm_biz_log
  (biz_type, biz_id, project_id, log_type, field_name, old_value, new_value, content,
   operator_id, create_time)
VALUES
  ('TASK', @t_tpl, 1, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 75 DAY), DATE_SUB(CURDATE(), INTERVAL 60 DAY),
   '中心化改造涉及三个服务，原计划估少了', 66, DATE_SUB(CURDATE(), INTERVAL 6 DAY)),
  ('TASK', @t_todo, 1, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 50 DAY), DATE_SUB(CURDATE(), INTERVAL 35 DAY),
   '联调环境排队，顺延两周', 66, DATE_SUB(CURDATE(), INTERVAL 5 DAY)),
  ('TASK', @t_engine, 1, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 30 DAY), DATE_SUB(CURDATE(), INTERVAL 20 DAY),
   '灰度发现网关重试配置冲突，回退修复后重新安排', 66, DATE_SUB(CURDATE(), INTERVAL 4 DAY)),
  ('TASK', @t_search, 3, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 40 DAY), DATE_SUB(CURDATE(), INTERVAL 25 DAY),
   '离线评估体系没搭起来，排序调优没法收口', 66, DATE_SUB(CURDATE(), INTERVAL 3 DAY)),
  ('TASK', @t_scan, 2, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 15 DAY), DATE_SUB(CURDATE(), INTERVAL 8 DAY),
   '设备指纹 SDK 交付延期一周', 67, DATE_SUB(CURDATE(), INTERVAL 2 DAY)),
  ('TASK', @t_white, 2, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 12 DAY), DATE_SUB(CURDATE(), INTERVAL 6 DAY),
   '复现环境不稳定，多花了一周', 67, DATE_SUB(CURDATE(), INTERVAL 1 DAY)),
  ('TASK', @t_recall, 3, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 10 DAY), DATE_SUB(CURDATE(), INTERVAL 5 DAY),
   '标注集不足，评测口径要重定', 66, DATE_SUB(CURDATE(), INTERVAL 1 DAY)),
  ('TASK', @t_hallu, 3, 'RESCHEDULE', 'plan_end', DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_SUB(CURDATE(), INTERVAL 12 DAY),
   '等待标注平台资源', 66, CURDATE());

/* ---------------------------------------------------------------------------
   4. 根因认定：混合「计入考核」与「豁免」，验证月度黄档豁免不是摆设
   --------------------------------------------------------------------------- */
UPDATE rdm_project_task SET root_cause = 'ESTIMATE', root_cause_note = '跨三个服务的改造量估少了',
       root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 6 DAY)
WHERE task_id = @t_tpl;
UPDATE rdm_project_task SET root_cause = 'DEPENDENCY', root_cause_note = '第三方接口联调环境排队两周',
       root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 5 DAY)
WHERE task_id = @t_todo;
UPDATE rdm_project_task SET root_cause = 'PLAN', root_cause_note = '灰度策略与网关配置冲突，排期时没识别出来',
       root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 4 DAY)
WHERE task_id = @t_engine;
UPDATE rdm_project_task SET root_cause = 'DEPENDENCY', root_cause_note = '设备指纹 SDK 交付延期',
       root_cause_by = 67, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 2 DAY)
WHERE task_id = @t_scan;
UPDATE rdm_project_task SET root_cause = 'ESTIMATE', root_cause_note = '复现成本高于预期',
       root_cause_by = 67, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 1 DAY)
WHERE task_id = @t_white;
UPDATE rdm_project_task SET root_cause = 'RESOURCE', root_cause_note = '标注人力被临时抽调去做标品演示',
       root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 1 DAY)
WHERE task_id = @t_recall;
UPDATE rdm_project_task SET root_cause = 'ESTIMATE', root_cause_note = '离线评估体系建设成本估少了',
       root_cause_by = 66, root_cause_at = DATE_SUB(CURDATE(), INTERVAL 3 DAY)
WHERE task_id = @t_search;

/* ---------------------------------------------------------------------------
   5. 历史预警：铺在不同日期，让预警趋势有起伏；含已认领与待处理两种状态
   --------------------------------------------------------------------------- */
INSERT INTO rdm_alert
  (project_id, alert_no, source, alert_key, level, title, content, status, fire_at, ack_at, ack_by)
VALUES
  (1, 'ALT-H-001', 'RISK', 'DEMO-001', 'CRITICAL', '流程引擎灰度异常率超阈值',
   '灰度 10% 流量下异常率达到 3.2%，超过 1% 红线', 'FIRING', DATE_SUB(CURDATE(), INTERVAL 6 DAY), NULL, NULL),
  (1, 'ALT-H-002', 'RISK', 'DEMO-002', 'MAJOR', '消息模板改造已逾期 60 天',
   '任务「统一消息模板中心改造」超过红档阈值', 'ACK', DATE_SUB(CURDATE(), INTERVAL 5 DAY),
   DATE_SUB(CURDATE(), INTERVAL 4 DAY), 66),
  (2, 'ALT-H-003', 'RISK', 'DEMO-003', 'MAJOR', '扫码登录依赖交付延期',
   '设备指纹 SDK 延期一周，影响 APP 重构整体进度', 'ACK', DATE_SUB(CURDATE(), INTERVAL 3 DAY),
   DATE_SUB(CURDATE(), INTERVAL 3 DAY), 67),
  (3, 'ALT-H-004', 'RISK', 'DEMO-004', 'CRITICAL', '检索排序效果未达标且已逾期',
   '相关性排序第一版离线评测未通过，调优已逾期 25 天', 'FIRING', DATE_SUB(CURDATE(), INTERVAL 2 DAY), NULL, NULL),
  (3, 'ALT-H-005', 'RISK', 'DEMO-005', 'MINOR', '问答用例集投入暂停',
   '等待标注平台资源，用例集暂停两周', 'ACK', DATE_SUB(CURDATE(), INTERVAL 1 DAY),
   DATE_SUB(CURDATE(), INTERVAL 1 DAY), 66),
  (2, 'ALT-H-006', 'RISK', 'DEMO-006', 'MAJOR', '首页白屏问题复现率低',
   '低端机型白屏复现不稳定，治理进度存在二次延期风险', 'FIRING', CURDATE(), NULL, NULL);

/* ---------------------------------------------------------------------------
   6. 延期申请：改基线必须走审批，这里把通过、驳回、待审批三种状态都摆出来
   --------------------------------------------------------------------------- */
INSERT INTO rdm_delay_request
  (project_id, old_end, new_end, delay_days, reason, impact, status,
   apply_by, apply_at, approve_by, approve_at, approve_note)
VALUES
  (1, DATE_SUB(CURDATE(), INTERVAL 20 DAY), DATE_ADD(CURDATE(), INTERVAL 25 DAY), 45,
   '流程引擎设计与iot门户集成同时开工，人力不足',
   '门户集成的上线时间同步顺延两周', 'APPROVED', 66, DATE_SUB(CURDATE(), INTERVAL 5 DAY),
   66, DATE_SUB(CURDATE(), INTERVAL 4 DAY), '同意，人力到位后不得再次申请延期'),
  (2, DATE_SUB(CURDATE(), INTERVAL 10 DAY), DATE_ADD(CURDATE(), INTERVAL 20 DAY), 30,
   '第三方设备指纹 SDK 交付延期',
   '影响 APP 整体上架计划', 'REJECTED', 67, DATE_SUB(CURDATE(), INTERVAL 3 DAY),
   66, DATE_SUB(CURDATE(), INTERVAL 2 DAY), '不接受整体顺延，先砍非核心范围保主链路'),
  (3, DATE_SUB(CURDATE(), INTERVAL 5 DAY), DATE_ADD(CURDATE(), INTERVAL 35 DAY), 40,
   '标注平台资源紧张，检索与问答调优缺少评测数据',
   '知识库能力发布窗口需要重新评估', 'PENDING', 66, CURDATE(), NULL, NULL, NULL);

/* ---------------------------------------------------------------------------
   7. 项目挂起四要素：项目 1 已是挂起状态，把四要素补上，界面上不再是空卡
   --------------------------------------------------------------------------- */
UPDATE rdm_project
SET suspend_reason = '流程引擎重构与门户集成抢同一批后端人力，双向开工导致两边都推不动。',
    resume_condition = '门户集成验收完成且后端人力回补至 6 人，或砍掉报表与看板范围后重启。',
    suspend_owner_id = 66, suspend_cost = 180000.00,
    suspend_at = IFNULL(suspend_at, DATE_SUB(CURDATE(), INTERVAL 18 DAY))
WHERE project_id = 1 AND IFNULL(status, '') = 'ACTIVE';

SELECT '演示数据补充完成' AS result,
       (SELECT COUNT(*) FROM rdm_project_task WHERE plan_end < CURDATE()
          AND status NOT IN ('DONE','SUSPENDED')) AS overdue_tasks,
       (SELECT COUNT(*) FROM rdm_overdue_action) AS actions,
       (SELECT COUNT(*) FROM rdm_biz_log WHERE log_type = 'RESCHEDULE') AS reschedules,
       (SELECT COUNT(*) FROM rdm_delay_request) AS delay_requests;
