-- =====================================================================
-- 按公司业务重新分配 123 条功能权限
--
-- 原则：
--   1) 经理 > 专员 > 员工。经理拿管理权（审批/删除/配置/导出），
--      专员拿读写（维护数据），员工/实习生拿只读 + 本人自服务。
--   2) 谁的业务谁维护：办公用品和会议室归行政，考勤和工资归人事，
--      资金成本结算归财务，研发归研发线，线索投标合同归商务线。
--   3) 有菜单就必须有对应的 read 权限，否则点进去是空的。
--   4) 系统管理员只管系统本身，不碰业务数据；会议按约定不给管理员。
--
-- 分配用「角色 → 权限码模式」表达，再按 LIKE 展开成 aoa_role_permission 行，
-- 比逐条写 17×123 好维护。执行前先备份到 aoa_role_permission_bak_20261021。
-- =====================================================================
USE oasys;

-- 备份，改错了能整体回滚
DROP TABLE IF EXISTS aoa_role_permission_bak_20261021;
CREATE TABLE aoa_role_permission_bak_20261021 AS SELECT * FROM aoa_role_permission;

DELETE FROM aoa_role_permission;

CREATE TEMPORARY TABLE tmp_grant (role_id BIGINT NOT NULL, pat VARCHAR(64) NOT NULL);

INSERT INTO tmp_grant (role_id, pat) VALUES
-- ------------------------------------------------------------------
-- 1 系统管理员：系统本身的全部（用户/角色/部门/档案/审计/配置/AI能力/自动化）
--    业务数据只看不动，会议按约定不参与
-- ------------------------------------------------------------------
(1, 'system:%'),           -- 含 system:ai:manage（AI能力配置）、system:attendance:setting
(1, 'automation:%'),
(1, 'attendance:record:read'),
(1, 'attendance:statistics:read'),
(1, 'attendance:statistics:export'),
(1, 'attendance:verify:read'),
(1, 'process:read:dept'),
(1, 'process:cc'),
(1, 'screen:view'),
(1, 'file:share'),
(1, 'im'),
-- 管理员菜单里有 AI 办公、人脸管理、审批链配置，给对应的权才能用起来
(1, 'ai:chat'),
(1, 'ai:knowledge:ask'),
(1, 'ai:workspace'),
(1, 'attendance:face:read'),
(1, 'process:definition'),

-- ------------------------------------------------------------------
-- 2 部门经理：管自己部门的人——审批、发任务、查部门考勤、核验定位
-- ------------------------------------------------------------------
(2, 'process:%'),
(2, 'task:create'),
(2, 'task:update:self'),
(2, 'attendance:record:read'),
(2, 'attendance:record:export'),
(2, 'attendance:statistics:read'),
(2, 'attendance:statistics:export'),
(2, 'attendance:statistics:detail:read'),
(2, 'attendance:verify:read'),
(2, 'attendance:verify:handle'),
(2, 'system:employee:read'),
(2, 'system:home:read'),
(2, 'salary:payslip:read'),
(2, 'meeting:room:read'),
(2, 'meeting:live:read'),
(2, 'meeting:assistant'),
(2, 'ai:%'),
(2, 'screen:view'),
(2, 'file:share'),
(2, 'im'),
(2, 'notice:publish'),

-- ------------------------------------------------------------------
-- 3 普通员工：自己发起、自己处理、只看自己的
-- ------------------------------------------------------------------
(3, 'process:create'),
(3, 'process:review'),
(3, 'process:cc'),
(3, 'process:withdraw'),
(3, 'task:update:self'),
(3, 'attendance:record:read'),
(3, 'attendance:statistics:detail:read'),
(3, 'meeting:room:read'),
(3, 'meeting:live:read'),
(3, 'meeting:assistant'),
(3, 'ai:chat'),
(3, 'ai:summarize'),
(3, 'ai:draft'),
(3, 'ai:knowledge:ask'),
(3, 'ai:knowledge:department'),
(3, 'ai:form:fill'),
(3, 'ai:form:precheck'),
(3, 'ai:workspace'),
(3, 'ai:vision:recognize'),
(3, 'ai:speech:transcribe'),
(3, 'screen:view'),
(3, 'file:share'),
(3, 'im'),
(3, 'system:home:read'),

-- ------------------------------------------------------------------
-- 4 人事：员工档案、考勤、工资条的执行者（定规则的是人事经理）
-- ------------------------------------------------------------------
(4, 'system:employee:read'),
(4, 'system:employee:import'),
(4, 'system:employee:review'),
(4, 'system:dept:manage'),
(4, 'system:user:read'),
(4, 'system:home:read'),
(4, 'attendance:%'),
(4, 'salary:%'),
(4, 'notice:publish'),
(4, 'process:create'),
(4, 'process:review'),
(4, 'process:cc'),
(4, 'process:read:dept'),
(4, 'meeting:room:read'),
(4, 'meeting:live:read'),
(4, 'meeting:assistant'),
(4, 'ai:chat'),
(4, 'ai:summarize'),
(4, 'ai:draft'),
(4, 'ai:knowledge:ask'),
(4, 'ai:knowledge:department'),
(4, 'ai:form:fill'),
(4, 'ai:form:precheck'),
(4, 'ai:workspace'),
(4, 'ai:vision:recognize'),
(4, 'ai:speech:transcribe'),
(4, 'screen:view'),
(4, 'file:share'),
(4, 'im'),
(4, 'task:update:self'),

-- ------------------------------------------------------------------
-- 5 实习生（兼容）：只给干活用得上的，碰不到档案/工资/考勤管理
-- ------------------------------------------------------------------
(5, 'ai:chat'),
(5, 'ai:summarize'),
(5, 'ai:draft'),
(5, 'ai:knowledge:ask'),
(5, 'ai:workspace'),
(5, 'task:update:self'),
(5, 'process:create'),
(5, 'process:cc'),
(5, 'screen:view'),
(5, 'file:share'),
(5, 'im'),
(5, 'meeting:room:read'),
(5, 'meeting:live:read'),
(5, 'meeting:assistant'),
(5, 'system:home:read'),

-- ------------------------------------------------------------------
-- 6 财务：资金/成本/结算/预算/合同 + 工资条，收付执行在她手上
-- ------------------------------------------------------------------
(6, 'rdm:fund:%'),
(6, 'rdm:cost:%'),
(6, 'rdm:settlement:%'),
(6, 'rdm:budget:%'),
(6, 'rdm:contract:%'),
(6, 'rdm:project:read'),
(6, 'rdm:setup:read'),
(6, 'rdm:change:read'),
(6, 'rdm:lead:read'),
(6, 'rdm:bid:read'),
(6, 'salary:%'),
(6, 'process:create'),
(6, 'process:review'),
(6, 'process:cc'),
(6, 'process:read:dept'),
(6, 'process:urge'),
(6, 'attendance:record:read'),
(6, 'attendance:statistics:read'),
(6, 'attendance:statistics:export'),
(6, 'system:employee:read'),
(6, 'system:home:read'),
(6, 'meeting:room:read'),
(6, 'meeting:live:read'),
(6, 'meeting:assistant'),
(6, 'ai:chat'),
(6, 'ai:summarize'),
(6, 'ai:knowledge:ask'),
(6, 'ai:workspace'),
(6, 'screen:view'),
(6, 'file:share'),
(6, 'im'),
(6, 'task:update:self'),

-- ------------------------------------------------------------------
-- 7 公司领导：全局只读 + 审批权（立项审批、签合同），不做具体维护
-- ------------------------------------------------------------------
(7, 'rdm:%:read'),
(7, 'rdm:setup:approve'),
(7, 'rdm:contract:write'),
(7, 'system:employee:read'),
(7, 'system:home:read'),
(7, 'attendance:record:read'),
(7, 'attendance:statistics:read'),
(7, 'attendance:statistics:export'),
(7, 'attendance:verify:read'),
(7, 'salary:payslip:read'),
(7, 'process:%'),
(7, 'notice:publish'),
(7, 'office:supply:read'),
(7, 'automation:rule:read'),
(7, 'ai:%'),
(7, 'screen:view'),
(7, 'file:share'),
(7, 'im'),
(7, 'task:create'),
(7, 'task:update:self'),
(7, 'meeting:room:read'),
(7, 'meeting:live:read'),
(7, 'meeting:assistant'),

-- ------------------------------------------------------------------
-- 8 行政：后勤全管——办公用品、会议室、线上会议、通知
-- ------------------------------------------------------------------
(8, 'office:%'),
(8, 'meeting:%'),
(8, 'automation:rule:read'),
(8, 'notice:publish'),
(8, 'attendance:record:read'),
(8, 'attendance:statistics:read'),
(8, 'attendance:statistics:export'),
(8, 'attendance:verify:read'),
(8, 'attendance:verify:handle'),
(8, 'system:employee:read'),
(8, 'system:home:read'),
(8, 'process:create'),
(8, 'process:review'),
(8, 'process:cc'),
(8, 'process:read:dept'),
(8, 'ai:chat'),
(8, 'ai:summarize'),
(8, 'ai:draft'),
(8, 'ai:knowledge:ask'),
(8, 'ai:form:fill'),
(8, 'ai:form:precheck'),
(8, 'ai:workspace'),
(8, 'ai:speech:transcribe'),
(8, 'screen:view'),
(8, 'file:share'),
(8, 'im'),
(8, 'task:create'),
(8, 'task:update:self'),

-- ------------------------------------------------------------------
-- 13 人事经理：人事的全部 + 定规则（考勤规则、档案删除、流程定义、自动化）
-- ------------------------------------------------------------------
(13, 'system:employee:%'),
(13, 'system:dept:manage'),
(13, 'system:user:read'),
(13, 'system:home:read'),
(13, 'system:attendance:setting'),
(13, 'attendance:%'),
(13, 'salary:%'),
(13, 'notice:publish'),
(13, 'process:%'),
(13, 'process:definition'),
(13, 'automation:rule:read'),
(13, 'automation:rule:create'),
(13, 'automation:rule:update'),
(13, 'meeting:room:read'),
(13, 'meeting:live:read'),
(13, 'meeting:assistant'),
(13, 'ai:%'),
(13, 'screen:view'),
(13, 'file:share'),
(13, 'im'),
(13, 'task:create'),
(13, 'task:update:self'),

-- ------------------------------------------------------------------
-- 14 研发中心总监：研发 39 条全权 + 审批 + 立项审批
-- ------------------------------------------------------------------
(14, 'rdm:%'),
(14, 'process:%'),
(14, 'task:create'),
(14, 'task:update:self'),
(14, 'system:employee:read'),
(14, 'system:home:read'),
(14, 'attendance:record:read'),
(14, 'attendance:statistics:read'),
(14, 'attendance:statistics:detail:read'),
(14, 'meeting:room:read'),
(14, 'meeting:live:read'),
(14, 'meeting:assistant'),
(14, 'ai:%'),
(14, 'screen:view'),
(14, 'file:share'),
(14, 'im'),

-- ------------------------------------------------------------------
-- 15 研发项目经理：研发全流程可维护，钱的部分只看（成本/预算/结算/资金 read）
-- ------------------------------------------------------------------
(15, 'rdm:project:%'),
(15, 'rdm:setup:read'),
(15, 'rdm:setup:write'),
(15, 'rdm:requirement:%'),
(15, 'rdm:iteration:%'),
(15, 'rdm:bug:%'),
(15, 'rdm:release:%'),
(15, 'rdm:change:read'),
(15, 'rdm:cost:read'),
(15, 'rdm:budget:read'),
(15, 'rdm:fund:read'),
(15, 'rdm:settlement:read'),
(15, 'rdm:contract:read'),
(15, 'rdm:bid:read'),
(15, 'rdm:lead:read'),
(15, 'process:%'),
(15, 'task:create'),
(15, 'task:update:self'),
(15, 'system:employee:read'),
(15, 'system:home:read'),
(15, 'attendance:record:read'),
(15, 'attendance:statistics:read'),
(15, 'attendance:statistics:detail:read'),
(15, 'meeting:room:read'),
(15, 'meeting:live:read'),
(15, 'meeting:assistant'),
(15, 'ai:%'),
(15, 'screen:view'),
(15, 'file:share'),
(15, 'im'),

-- ------------------------------------------------------------------
-- 16 产品需求主管：需求全生命周期（含评审/基线/模板/导入导出），
--    迭代缺陷版本只看不维护
-- ------------------------------------------------------------------
(16, 'rdm:requirement:%'),
(16, 'rdm:iteration:read'),
(16, 'rdm:bug:read'),
(16, 'rdm:project:read'),
(16, 'rdm:release:read'),
(16, 'rdm:setup:read'),
(16, 'process:create'),
(16, 'process:review'),
(16, 'process:cc'),
(16, 'task:create'),
(16, 'task:update:self'),
(16, 'system:employee:read'),
(16, 'system:home:read'),
(16, 'attendance:record:read'),
(16, 'attendance:statistics:detail:read'),
(16, 'meeting:room:read'),
(16, 'meeting:live:read'),
(16, 'meeting:assistant'),
(16, 'ai:%'),
(16, 'screen:view'),
(16, 'file:share'),
(16, 'im'),

-- ------------------------------------------------------------------
-- 17 经营开发：线索、投标、合同、立项，钱的部分只读
-- ------------------------------------------------------------------
(17, 'rdm:lead:%'),
(17, 'rdm:bid:%'),
(17, 'rdm:contract:read'),
(17, 'rdm:contract:write'),
(17, 'rdm:setup:read'),
(17, 'rdm:setup:write'),
(17, 'rdm:project:read'),
(17, 'rdm:change:read'),
(17, 'rdm:budget:read'),
(17, 'rdm:fund:read'),
(17, 'rdm:settlement:read'),
(17, 'rdm:cost:read'),
(17, 'process:create'),
(17, 'process:review'),
(17, 'process:cc'),
(17, 'process:read:dept'),
(17, 'system:home:read'),
(17, 'attendance:record:read'),
(17, 'attendance:statistics:detail:read'),
(17, 'meeting:room:read'),
(17, 'meeting:live:read'),
(17, 'ai:chat'),
(17, 'ai:summarize'),
(17, 'ai:knowledge:ask'),
(17, 'ai:workspace'),
(17, 'meeting:assistant'),
(17, 'screen:view'),
(17, 'file:share'),
(17, 'im'),
(17, 'task:update:self'),

-- ------------------------------------------------------------------
-- 18 运维工程师：自动化规则 + 系统参数 + 版本发布，线上会议关停也归他
-- ------------------------------------------------------------------
(18, 'automation:%'),
(18, 'system:setting:manage'),
(18, 'system:audit:read'),
(18, 'system:home:read'),
(18, 'rdm:release:%'),
(18, 'rdm:iteration:read'),
(18, 'rdm:project:read'),
(18, 'rdm:bug:read'),
(18, 'process:create'),
(18, 'process:cc'),
(18, 'attendance:record:read'),
(18, 'attendance:statistics:detail:read'),
(18, 'meeting:room:read'),
(18, 'meeting:live:read'),
(18, 'meeting:live:manage'),
(18, 'meeting:assistant'),
(18, 'ai:chat'),
(18, 'ai:knowledge:ask'),
(18, 'ai:workspace'),
(18, 'screen:view'),
(18, 'file:share'),
(18, 'im'),
(18, 'task:update:self'),

-- ------------------------------------------------------------------
-- 19 质量测试工程师：提测与测试结论、缺陷维护，需求只读
-- ------------------------------------------------------------------
(19, 'rdm:requirement:read'),
(19, 'rdm:requirement:test'),
(19, 'rdm:requirement:comment'),
(19, 'rdm:requirement:export'),
(19, 'rdm:bug:read'),
(19, 'rdm:bug:write'),
(19, 'rdm:iteration:read'),
(19, 'rdm:release:read'),
(19, 'rdm:project:read'),
(19, 'process:create'),
(19, 'process:cc'),
(19, 'system:home:read'),
(19, 'attendance:record:read'),
(19, 'attendance:statistics:detail:read'),
(19, 'meeting:room:read'),
(19, 'meeting:live:read'),
(19, 'meeting:assistant'),
(19, 'ai:chat'),
(19, 'ai:knowledge:ask'),
(19, 'ai:workspace'),
(19, 'screen:view'),
(19, 'file:share'),
(19, 'im'),
(19, 'task:update:self'),

-- ------------------------------------------------------------------
-- 20 商务经理：商务线全权（线索/投标/合同/结算编制）+ 审批权
-- ------------------------------------------------------------------
(20, 'rdm:lead:%'),
(20, 'rdm:bid:%'),
(20, 'rdm:contract:%'),
(20, 'rdm:setup:read'),
(20, 'rdm:setup:write'),
(20, 'rdm:project:read'),
(20, 'rdm:settlement:read'),
(20, 'rdm:settlement:write'),
(20, 'rdm:fund:read'),
(20, 'rdm:budget:read'),
(20, 'rdm:cost:read'),
(20, 'rdm:change:read'),
(20, 'process:%'),
(20, 'system:home:read'),
(20, 'attendance:record:read'),
(20, 'attendance:statistics:detail:read'),
(20, 'meeting:room:read'),
(20, 'meeting:live:read'),
(20, 'meeting:assistant'),
(20, 'ai:chat'),
(20, 'ai:summarize'),
(20, 'ai:draft'),
(20, 'ai:knowledge:ask'),
(20, 'ai:workspace'),
(20, 'screen:view'),
(20, 'file:share'),
(20, 'im'),
(20, 'task:create'),
(20, 'task:update:self'),

-- ------------------------------------------------------------------
-- 21 商务专员：商务线执行层——线索投标可维护，合同结算只看
-- ------------------------------------------------------------------
(21, 'rdm:lead:read'),
(21, 'rdm:lead:write'),
(21, 'rdm:bid:read'),
(21, 'rdm:bid:write'),
(21, 'rdm:contract:read'),
(21, 'rdm:project:read'),
(21, 'rdm:setup:read'),
(21, 'rdm:change:read'),
(21, 'rdm:cost:read'),
-- 菜单里有目标成本/资金管理/计量结算，给只读，不给维护
(21, 'rdm:budget:read'),
(21, 'rdm:fund:read'),
(21, 'rdm:settlement:read'),
(21, 'process:create'),
(21, 'process:cc'),
(21, 'process:read:dept'),
(21, 'system:home:read'),
(21, 'attendance:record:read'),
(21, 'attendance:statistics:detail:read'),
(21, 'meeting:room:read'),
(21, 'meeting:live:read'),
(21, 'meeting:assistant'),
(21, 'ai:chat'),
(21, 'ai:summarize'),
(21, 'ai:knowledge:ask'),
(21, 'ai:workspace'),
(21, 'screen:view'),
(21, 'file:share'),
(21, 'im'),
(21, 'task:update:self');

-- AI 智能体执行、AI 图像识别这两个菜单全局都有，有菜单的角色就得能用，
-- 逐个角色写容易漏，这里统一补（含管理员，他的菜单里也有这两项）
INSERT INTO tmp_grant (role_id, pat) SELECT role_id, 'ai:agent:run' FROM aoa_role_;
INSERT INTO tmp_grant (role_id, pat) SELECT role_id, 'ai:vision:recognize' FROM aoa_role_;

INSERT INTO aoa_role_permission (role_id, permission_id)
SELECT DISTINCT t.role_id, p.permission_id
FROM tmp_grant t
JOIN aoa_permission p ON p.permission_code LIKE t.pat;

DROP TEMPORARY TABLE tmp_grant;
