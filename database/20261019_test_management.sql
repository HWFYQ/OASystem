-- =====================================================================
-- 测试管理（用例库 / 测试计划 / 执行记录）+ 任务看板菜单
-- 1) 建表：rdm_test_case / rdm_test_plan / rdm_test_plan_case / rdm_test_execution
-- 2) 菜单：102 测试管理 /rdm/test、103 任务看板 /rdm/task-board（均挂在研发项目管理 73 下）
-- 3) 授权：研发中心总监14 / 研发项目经理15 / 产品需求主管16 / 质量测试工程师19
-- 4) 演示数据：11 条用例 + 2 个测试计划 + 关联与执行结果
-- =====================================================================
USE oasys;

CREATE TABLE IF NOT EXISTS rdm_test_case (
  case_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  case_code     VARCHAR(50)  DEFAULT NULL COMMENT '用例编号',
  project_id    BIGINT       NOT NULL,
  iteration_id  BIGINT       DEFAULT NULL,
  module_name   VARCHAR(80)  DEFAULT NULL COMMENT '所属模块',
  title         VARCHAR(200) NOT NULL COMMENT '用例标题',
  case_type     VARCHAR(20)  DEFAULT 'FUNC' COMMENT 'FUNC功能 API接口 PERF性能 SEC安全',
  priority      VARCHAR(10)  DEFAULT 'P1' COMMENT 'P0阻塞 P1高 P2中 P3低',
  precondition  VARCHAR(500) DEFAULT NULL COMMENT '前置条件',
  steps         TEXT         COMMENT '操作步骤（换行分隔）',
  expected      VARCHAR(1000) DEFAULT NULL COMMENT '预期结果',
  status        VARCHAR(20)  DEFAULT 'REVIEWED' COMMENT 'DRAFT草稿 REVIEWED已评审 DEPRECATED废弃',
  create_by     BIGINT       DEFAULT NULL,
  create_time   DATETIME     DEFAULT CURRENT_TIMESTAMP,
  KEY idx_case_project (project_id), KEY idx_case_module (module_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='测试用例库';

CREATE TABLE IF NOT EXISTS rdm_test_plan (
  plan_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  project_id    BIGINT       NOT NULL,
  iteration_id  BIGINT       DEFAULT NULL,
  plan_name     VARCHAR(200) NOT NULL COMMENT '测试计划名称',
  owner_id      BIGINT       DEFAULT NULL COMMENT '测试负责人',
  start_date    DATE         DEFAULT NULL,
  end_date      DATE         DEFAULT NULL,
  status        VARCHAR(20)  DEFAULT 'RUNNING' COMMENT 'PLANNING计划中 RUNNING执行中 DONE已完成',
  remark        VARCHAR(500) DEFAULT NULL,
  create_by     BIGINT       DEFAULT NULL,
  create_time   DATETIME     DEFAULT CURRENT_TIMESTAMP,
  KEY idx_plan_project (project_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='测试计划';

CREATE TABLE IF NOT EXISTS rdm_test_plan_case (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  plan_id       BIGINT NOT NULL,
  case_id       BIGINT NOT NULL,
  sort_no       INT    DEFAULT 0,
  UNIQUE KEY uk_plan_case (plan_id, case_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='测试计划与用例关联';

CREATE TABLE IF NOT EXISTS rdm_test_execution (
  exec_id       BIGINT AUTO_INCREMENT PRIMARY KEY,
  plan_id       BIGINT NOT NULL,
  case_id       BIGINT NOT NULL,
  executor_id   BIGINT DEFAULT NULL COMMENT '执行人',
  result        VARCHAR(20) NOT NULL COMMENT 'PASS通过 FAIL失败 BLOCKED阻塞 SKIP跳过',
  actual        VARCHAR(1000) DEFAULT NULL COMMENT '实际结果/失败现象',
  bug_id        BIGINT DEFAULT NULL COMMENT '失败转出的缺陷',
  executed_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  KEY idx_exec_plan (plan_id), KEY idx_exec_case (case_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用例执行记录';

-- ---------- 菜单 ----------
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show)
SELECT '测试管理', 'EditPen', '/rdm/test', 73, 19, 2, 'menu', 'true'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_url='/rdm/test');
INSERT INTO aoa_sys_menu (menu_name, menu_icon, menu_url, parent_id, sort_id, menu_grade, menu_type, is_show)
SELECT '任务看板', 'Grid', '/rdm/task-board', 73, 14, 2, 'menu', 'true'
WHERE NOT EXISTS (SELECT 1 FROM aoa_sys_menu WHERE menu_url='/rdm/task-board');
SET @m_test := (SELECT menu_id FROM aoa_sys_menu WHERE menu_url='/rdm/test' LIMIT 1);
SET @m_task := (SELECT menu_id FROM aoa_sys_menu WHERE menu_url='/rdm/task-board' LIMIT 1);

-- 授权：研发中心总监14 / 研发项目经理15 / 产品需求主管16 / 质量测试工程师19
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(CAST(menu_ids AS JSON), '$', @m_test)
WHERE role_id IN (14,15,16,19) AND menu_ids IS NOT NULL
  AND NOT JSON_CONTAINS(CAST(menu_ids AS JSON), CAST(@m_test AS CHAR));
UPDATE aoa_role_ SET menu_ids = JSON_ARRAY_APPEND(CAST(menu_ids AS JSON), '$', @m_task)
WHERE role_id IN (14,15,16,18,19) AND menu_ids IS NOT NULL
  AND NOT JSON_CONTAINS(CAST(menu_ids AS JSON), CAST(@m_task AS CHAR));

-- ---------- 演示数据 ----------
DELETE FROM rdm_test_execution; DELETE FROM rdm_test_plan_case; DELETE FROM rdm_test_plan; DELETE FROM rdm_test_case;

-- 用例库（项目1 协同办公平台V3.0 / 项目2 移动办公APP / 项目3 AI能力中台）
INSERT INTO rdm_test_case (case_code, project_id, module_name, title, case_type, priority, precondition, steps, expected, status, create_by) VALUES
('TC-001', 1, '登录认证', '验证码正确时登录成功',       'FUNC','P0','已注册账号且网络正常', '1. 打开登录页\n2. 输入正确账号密码\n3. 输入图形验证码\n4. 点击登录', '跳转到首页，右上角显示当前用户姓名', 'REVIEWED', 75),
('TC-002', 1, '登录认证', '验证码错误时拒绝登录并刷新', 'FUNC','P1','已注册账号', '1. 输入正确账号密码\n2. 输入错误验证码\n3. 点击登录', '提示验证码错误，验证码自动刷新，不跳转', 'REVIEWED', 75),
('TC-003', 1, '待办中心', '创建待办并指派处理人',       'FUNC','P1','已登录', '1. 进入待办中心\n2. 点击新建\n3. 填写标题与处理人\n4. 保存', '列表新增一条待办，处理人收到站内通知', 'REVIEWED', 75),
('TC-004', 1, '流程引擎', '发起请假审批流转到直属上级', 'FUNC','P0','用户已配置直属上级', '1. 进入流程中心\n2. 选择请假审批\n3. 填写天数与事由\n4. 提交', '流程状态变为审批中，直属上级待办出现该单', 'REVIEWED', 75),
('TC-005', 1, '在线预览', 'PDF 附件在线预览正常渲染',   'FUNC','P2','上传了 10MB 以内 PDF', '1. 打开文件管理\n2. 点击 PDF 文件预览', '内联渲染出 PDF 内容，可翻页与缩放', 'REVIEWED', 75),
('TC-006', 1, '报表导出', '万行数据导出不超时',         'PERF','P1','测试数据 5 万行', '1. 打开统计报表\n2. 设置时间范围一年\n3. 点击导出', '转入异步下载中心，30 秒内生成文件', 'REVIEWED', 75),
('TC-007', 1, '消息通道', '站内信实时推送到接收方',     'FUNC','P2','双方在线', '1. A 发送站内信给 B\n2. B 端观察未读角标', 'B 未读角标 +1，消息列表出现该条', 'REVIEWED', 75),
('TC-008', 2, '移动打卡', '定位在考勤范围内打卡成功',   'FUNC','P0','手机开启定位', '1. 打开 APP 打卡页\n2. 点击上班打卡', '提示打卡成功，记录定位与时间戳', 'REVIEWED', 76),
('TC-009', 2, '考勤统计', '月度考勤汇总与后台一致',     'FUNC','P2','存在一个月考勤数据', '1. 打开考勤月报\n2. 选择月份', '出勤天数、迟到次数与后台统计一致', 'REVIEWED', 76),
('TC-010', 3, 'AI问答',   '大模型超时返回友好提示',     'API','P1','服务已启动', '1. 调用问答接口\n2. 模拟响应超过 30s', '返回超时提示而非网关 504，可重试', 'REVIEWED', 76),
('TC-011', 3, '知识库',   '向量检索召回准确率达标',     'API','P0','知识库已灌入 500 篇文档', '1. 提交 20 条测试问题\n2. 统计 Top3 命中率', 'Top3 命中率不低于 85%', 'REVIEWED', 76);

-- 测试计划
INSERT INTO rdm_test_plan (project_id, plan_name, owner_id, start_date, end_date, status, remark, create_by) VALUES
(1, 'V3.0 上线回归测试', 75, '2026-09-08', '2026-09-14', 'RUNNING', '覆盖登录/待办/流程/预览/消息五个模块', 75),
(3, 'AI 中台验收测试',   76, '2026-09-20', '2026-09-26', 'DONE',    '含问答接口与知识库检索准确率验证', 76);
SET @plan1 := (SELECT plan_id FROM rdm_test_plan WHERE plan_name='V3.0 上线回归测试' LIMIT 1);
SET @plan2 := (SELECT plan_id FROM rdm_test_plan WHERE plan_name='AI 中台验收测试' LIMIT 1);

INSERT INTO rdm_test_plan_case (plan_id, case_id, sort_no) SELECT @plan1, case_id, 1 FROM rdm_test_case WHERE case_code IN ('TC-001','TC-002','TC-003','TC-004','TC-005','TC-007');
INSERT INTO rdm_test_plan_case (plan_id, case_id, sort_no) SELECT @plan2, case_id, 1 FROM rdm_test_case WHERE case_code IN ('TC-010','TC-011');

-- 执行结果（项目1：4 通过 1 失败 1 阻塞；项目3：全通过）
INSERT INTO rdm_test_execution (plan_id, case_id, executor_id, result, actual, executed_time) VALUES
(@plan1, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-001'), 75, 'PASS',   '登录成功并跳转首页',            '2026-09-09 10:12:00'),
(@plan1, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-002'), 75, 'PASS',   '提示验证码错误并刷新',          '2026-09-09 10:20:00'),
(@plan1, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-003'), 75, 'PASS',   '待办创建成功，通知已送达',      '2026-09-10 09:35:00'),
(@plan1, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-004'), 75, 'FAIL',   '提交后流程停在待提交，未流转到上级', '2026-09-10 15:02:00'),
(@plan1, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-005'), 75, 'BLOCKED','预览服务未部署，环境不可用',    '2026-09-11 11:40:00'),
(@plan2, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-010'), 76, 'PASS',   '返回超时提示，可重试',          '2026-09-21 14:05:00'),
(@plan2, (SELECT case_id FROM rdm_test_case WHERE case_code='TC-011'), 76, 'PASS',   'Top3 命中率 89%，达标',         '2026-09-22 16:30:00');
